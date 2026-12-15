"""
MaoCAT — FastAPI Backend Entry Point

Brain Server (Python FastAPI) - AI Academic Core
Handles: Auth, Player Stats, Battle Validation, Leaderboard, Shop, Gacha, AI Engines.

Run: uvicorn main:app --reload --host 0.0.0.0 --port 8000
"""
from contextlib import asynccontextmanager

# pyrefly: ignore [missing-import]
from fastapi import FastAPI
# pyrefly: ignore [missing-import]
from fastapi.middleware.cors import CORSMiddleware
from sqlalchemy import text

from app.database import engine, Base, async_session
from app.routers import auth, player, battle, leaderboard, shop, gacha, pet, admin, quest, translate
from app.services.maintenance_service import prune_battle_history


# ---------------------------------------------------------------------------
# Lifespan: create tables & ensure indexes/league normalization on startup
# ---------------------------------------------------------------------------
@asynccontextmanager
async def lifespan(app: FastAPI):
    """Create all database tables on startup, run idempotent index/league migrations, dispose on shutdown."""
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
        if conn.dialect.name == "postgresql":
            await conn.execute(
                text(
                    "ALTER TABLE battle_history "
                    "ADD COLUMN IF NOT EXISTS algorithm_mode VARCHAR(24) NOT NULL DEFAULT 'rule_based'"
                )
            )
            await conn.execute(
                text(
                    "ALTER TABLE battle_history "
                    "ADD COLUMN IF NOT EXISTS client_battle_id VARCHAR(64)"
                )
            )
            await conn.execute(
                text(
                    "ALTER TABLE users "
                    "ADD COLUMN IF NOT EXISTS is_test_account BOOLEAN NOT NULL DEFAULT FALSE"
                )
            )
            await conn.execute(
                text("ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_url VARCHAR(255)")
            )
            await conn.execute(
                text("ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_data BYTEA")
            )
            await conn.execute(
                text("ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_mime VARCHAR(32)")
            )
        else:
            cols_result = await conn.execute(text("PRAGMA table_info(battle_history)"))
            existing_cols = {row[1] for row in cols_result.fetchall()}
            if "algorithm_mode" not in existing_cols:
                await conn.execute(
                    text(
                        "ALTER TABLE battle_history "
                        "ADD COLUMN algorithm_mode VARCHAR(24) NOT NULL DEFAULT 'rule_based'"
                    )
                )
            if "client_battle_id" not in existing_cols:
                await conn.execute(
                    text(
                        "ALTER TABLE battle_history "
                        "ADD COLUMN client_battle_id VARCHAR(64)"
                    )
                )
            user_cols_res = await conn.execute(text("PRAGMA table_info(users)"))
            user_cols = {row[1] for row in user_cols_res.fetchall()}
            if "is_test_account" not in user_cols:
                await conn.execute(
                    text(
                        "ALTER TABLE users "
                        "ADD COLUMN is_test_account BOOLEAN NOT NULL DEFAULT 0"
                    )
                )
            if "avatar_url" not in user_cols:
                await conn.execute(text("ALTER TABLE users ADD COLUMN avatar_url VARCHAR(255)"))
            if "avatar_data" not in user_cols:
                await conn.execute(text("ALTER TABLE users ADD COLUMN avatar_data BLOB"))
            if "avatar_mime" not in user_cols:
                await conn.execute(text("ALTER TABLE users ADD COLUMN avatar_mime VARCHAR(32)"))
        await conn.execute(
            text(
                "CREATE UNIQUE INDEX IF NOT EXISTS uq_battle_history_user_client_id "
                "ON battle_history (user_id, client_battle_id) "
                "WHERE client_battle_id IS NOT NULL"
            )
        )
        await conn.execute(
            text(
                "CREATE INDEX IF NOT EXISTS ix_battle_history_created_at "
                "ON battle_history (created_at)"
            )
        )
        await conn.execute(
            text(
                "CREATE INDEX IF NOT EXISTS ix_battle_history_user_created "
                "ON battle_history (user_id, created_at)"
            )
        )
        await conn.execute(
            text(
                "CREATE INDEX IF NOT EXISTS ix_pets_user_active "
                "ON pets (user_id, is_active)"
            )
        )
        await conn.execute(
            text(
                "CREATE INDEX IF NOT EXISTS ix_user_stage_progress_user "
                "ON user_stage_progress (user_id)"
            )
        )
        if conn.dialect.name == "postgresql":
            await conn.execute(
                text(
                    "INSERT INTO user_stage_progress "
                    "(user_id, area_id, monster_type, stage_index, stars, highest_damage, cleared_at) "
                    "SELECT "
                    "user_id, "
                    "area_id, "
                    "LOWER(monster_type) AS monster_type, "
                    "CASE WHEN LOWER(monster_type) = 'boss' THEN 1 "
                    "ELSE GREATEST(1, LEAST(4, monster_id % 10)) END AS stage_index, "
                    "MAX(CASE "
                    "WHEN questions_answered <= 0 OR (correct_answers::float / questions_answered) >= 0.90 THEN 3 "
                    "WHEN (correct_answers::float / questions_answered) >= 0.70 THEN 2 "
                    "ELSE 1 END) AS stars, "
                    "MAX(GREATEST(0, damage_dealt)) AS highest_damage, "
                    "COALESCE(MAX(created_at), NOW()) AS cleared_at "
                    "FROM battle_history "
                    "WHERE result = 'win' AND area_id BETWEEN 1 AND 9 "
                    "AND LOWER(monster_type) IN ('normal', 'elite', 'boss') "
                    "GROUP BY user_id, area_id, LOWER(monster_type), "
                    "CASE WHEN LOWER(monster_type) = 'boss' THEN 1 ELSE GREATEST(1, LEAST(4, monster_id % 10)) END "
                    "ON CONFLICT (user_id, area_id, monster_type, stage_index) DO NOTHING"
                )
            )
            await conn.execute(
                text(
                    "INSERT INTO user_stage_progress "
                    "(user_id, area_id, monster_type, stage_index, stars, highest_damage, cleared_at) "
                    "SELECT ps.user_id, gs.area_id, 'boss', 1, 3, 0, NOW() "
                    "FROM player_stats ps "
                    "CROSS JOIN LATERAL generate_series(1, LEAST(9, GREATEST(0, ps.highest_area_cleared))) AS gs(area_id) "
                    "WHERE ps.highest_area_cleared >= 1 "
                    "ON CONFLICT (user_id, area_id, monster_type, stage_index) DO NOTHING"
                )
            )
        await conn.execute(
            text(
                "UPDATE player_stats SET league = CASE "
                "WHEN highest_area_cleared >= 7 THEN 'radiant' "
                "WHEN highest_area_cleared = 6 THEN 'gold' "
                "WHEN highest_area_cleared >= 4 THEN 'silver' "
                "ELSE 'bronze' END "
                "WHERE league NOT IN ('bronze', 'silver', 'gold', 'radiant') OR league IS NULL"
            )
        )

    # Automated data lifecycle management: prune battle logs older than 30 days
    try:
        async with async_session() as db:
            await prune_battle_history(db, retention_days=30)
    except Exception:
        # Prevent server launch failure if background pruning encounters temporary issues
        pass

    yield
    await engine.dispose()


# ---------------------------------------------------------------------------
# FastAPI App
# ---------------------------------------------------------------------------
app = FastAPI(
    title="MaoCAT API",
    description=(
        "🐱 MaoCAT Brain Server — Gamified Adaptive Chinese Learning\n\n"
        "RPG × Tamagotchi backend for combat validation, player progression, "
        "leaderboards, gacha, and AI-powered writing/speaking evaluation."
    ),
    version="0.1.0",
    lifespan=lifespan,
)

# ---------------------------------------------------------------------------
# CORS — Allow Android client connections
# ---------------------------------------------------------------------------
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],  # In production, restrict to specific origins
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# ---------------------------------------------------------------------------
# Include routers
# ---------------------------------------------------------------------------
app.include_router(auth.router)
app.include_router(player.router)
app.include_router(battle.router)
app.include_router(leaderboard.router)
app.include_router(shop.router)
app.include_router(gacha.router)
app.include_router(pet.router)
app.include_router(quest.router)
app.include_router(translate.router)
app.include_router(admin.admin_ui_router)
app.include_router(admin.router)


# ---------------------------------------------------------------------------
# Root health check
# ---------------------------------------------------------------------------
@app.get("/", tags=["Health"])
async def root():
    return {
        "status": "online",
        "app": "MaoCAT Brain Server",
        "version": "0.1.0",
        "message": "The Dragon awaits your challenge!",
    }


@app.get("/health", tags=["Health"])
async def health_check():
    return {"status": "healthy"}

"""
MaoCAT (CAT-QUEST) - Database Engine & Session Factory
Async SQLAlchemy engine supporting local Docker PostgreSQL (non-SSL) and external Aiven SSL.
"""
import ssl
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.orm import DeclarativeBase

from app.config import get_settings

settings = get_settings()


def _normalize_database_url(raw_url: str) -> str:
    """Ensure standard postgresql:// URLs use the asyncpg driver."""
    if raw_url.startswith("postgresql://"):
        return "postgresql+asyncpg://" + raw_url[len("postgresql://"):]
    return raw_url


def _build_postgres_connect_args() -> dict:
    """Build asyncpg connect_args respecting DATABASE_SSL_MODE for local vs external DB."""
    connect_args: dict = {
        "command_timeout": 15,
        "statement_cache_size": 32,
    }
    ssl_mode = (settings.DATABASE_SSL_MODE or "require").strip().lower()
    if ssl_mode in ("disable", "false", "0", "off", "none"):
        connect_args["ssl"] = False
    elif settings.ca_cert_path.is_file():
        connect_args["ssl"] = ssl.create_default_context(cafile=str(settings.ca_cert_path))
    else:
        connect_args["ssl"] = ssl.create_default_context()
    return connect_args


# ---------------------------------------------------------------------------
# Async Engine
# ---------------------------------------------------------------------------
database_url = _normalize_database_url(settings.DATABASE_URL)
is_postgres = database_url.startswith("postgresql")
connect_args = _build_postgres_connect_args() if is_postgres else {}

engine = create_async_engine(
    database_url,
    echo=False,
    pool_size=3,
    max_overflow=5,
    pool_pre_ping=True,
    pool_recycle=180,
    pool_timeout=15,
    connect_args=connect_args,
)

# ---------------------------------------------------------------------------
# Session factory
# ---------------------------------------------------------------------------
async_session = async_sessionmaker(
    engine,
    class_=AsyncSession,
    expire_on_commit=False,
)


# ---------------------------------------------------------------------------
# Base model class for all ORM models
# ---------------------------------------------------------------------------
class Base(DeclarativeBase):
    """Declarative base for all SQLAlchemy models."""
    pass


# ---------------------------------------------------------------------------
# Dependency for FastAPI route injection
# ---------------------------------------------------------------------------
async def get_db() -> AsyncSession:
    """Yield an async database session, auto-closing on exit."""
    async with async_session() as session:
        try:
            yield session
            await session.commit()
        except Exception:
            await session.rollback()
            raise
        finally:
            await session.close()

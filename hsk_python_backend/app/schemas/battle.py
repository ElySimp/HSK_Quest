"""
Battle schemas — request/response models for combat results.
"""
from pydantic import BaseModel, Field


class VocabDeltaItem(BaseModel):
    """Per-word mistake/correct delta accumulated during a single battle session."""
    hanzi: str
    hsk_level: int = 1
    pinyin: str = ""
    english: str = ""
    wrong_delta: int = 0
    correct_delta: int = 0


class QuestionAttemptItem(BaseModel):
    """Single question attempt captured during a battle for A/B research telemetry."""
    hanzi: str = Field(default="", max_length=32)
    hsk_level: int = Field(default=1, ge=1, le=9)
    question_type: str = Field(default="multiple_choice", max_length=32)
    skill_type: str = Field(default="reading", pattern=r"^(reading|writing|listening|speaking|mixed)$")
    is_correct: bool
    response_time_ms: int = Field(default=0, ge=0, le=300000)
    scheduler_reason: str | None = Field(default=None, max_length=64)


class BattleResultRequest(BaseModel):
    """Submitted by the client after a battle ends."""
    # Encoded by the client as area_id * 100 + type_index * 10 + slot
    monster_id: int = Field(..., ge=0)
    area_id: int = Field(..., ge=1, le=9)
    monster_type: str = Field(default="normal", pattern=r"^(normal|elite|boss)$")
    # "flee" = player retreated voluntarily: no rewards, no penalty
    result: str = Field(..., pattern=r"^(win|lose|flee)$")
    damage_dealt: float = Field(..., ge=0)
    damage_taken: float = Field(..., ge=0)
    questions_answered: int = Field(..., ge=0)
    correct_answers: int = Field(..., ge=0)
    skill_type: str = Field(default="reading", pattern=r"^(reading|writing|listening|speaking|mixed)$")
    hp_healed_by_pet: float = Field(default=0.0, ge=0)
    vocab_deltas: list[VocabDeltaItem] = Field(default_factory=list)
    algorithm_mode: str = Field(default="rule_based", pattern=r"^(rule_based|ml_cat)$")
    client_battle_id: str | None = Field(default=None, max_length=64)
    question_logs: list[QuestionAttemptItem] = Field(default_factory=list)


class BattleResultResponse(BaseModel):
    """Server response with validated rewards."""
    result: str
    xp_earned: int
    coins_earned: int
    damage_dealt: float
    level_up: bool = False
    new_level: int | None = None
    stat_points_available: int = 0
    survival_hp: int = 0
    # item_id of the equipment lost on defeat, if any
    lost_item: str | None = None
    pet_affection_delta: float = 0.0
    pet_affection: float | None = None
    already_processed: bool = False
    message: str = ""


class SentenceEvalRequest(BaseModel):
    """Submitted by Android client for Boss full-sentence Mandarin speaking grading."""
    transcript: str = Field(..., min_length=1, max_length=300)
    hsk_level: int = Field(default=1, ge=1, le=9)
    topic_title: str = Field(..., max_length=120)
    prompt_instruction: str = Field(default="", max_length=240)
    required_word: str = Field(..., min_length=1, max_length=32)
    topic_keywords: list[str] = Field(default_factory=list)
    sample_sentence: str = Field(default="", max_length=160)
    min_chars: int = Field(default=4, ge=2, le=20)


class SentenceEvalResponse(BaseModel):
    """Grading verdict for a Boss spoken Mandarin sentence."""
    grade: str = Field(..., pattern=r"^(exact_match|lenient_match|no_match)$")
    uses_required_word: bool
    matches_topic: bool
    is_valid_grammar: bool
    feedback: str
    corrected_sentence: str | None = None
    evaluator: str = "fallback"

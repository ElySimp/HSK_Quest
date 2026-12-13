"""
Translator router — /api/translate endpoints for bidirectional AI text and voice translation.
"""
from fastapi import APIRouter, Depends

from app.schemas.translate import (
    TextTranslateRequest,
    TranslateResponse,
    VoiceTranslateRequest,
)
from app.services.translator_service import translate_text, translate_voice
from app.utils.security import get_current_user_id

router = APIRouter(prefix="/api/translate", tags=["Translator"])


@router.post("/text", response_model=TranslateResponse)
async def translate_text_endpoint(
    request: TextTranslateRequest,
    _user_id: int = Depends(get_current_user_id),
):
    """Translate text between two chosen languages with auto-detection and Pinyin."""
    return await translate_text(request)


@router.post("/voice", response_model=TranslateResponse)
async def translate_voice_endpoint(
    request: VoiceTranslateRequest,
    _user_id: int = Depends(get_current_user_id),
):
    """Transcribe and translate a spoken audio clip between two chosen languages."""
    return await translate_voice(request)

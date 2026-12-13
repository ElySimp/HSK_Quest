package com.faldo.hsk_quest.ui.translator

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.faldo.hsk_quest.data.model.TranslateResponse
import com.faldo.hsk_quest.data.model.TranslatorLanguage
import com.faldo.hsk_quest.data.repository.TranslatorRepository
import com.faldo.hsk_quest.util.Resource
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

class TranslatorViewModel(
    private val translatorRepository: TranslatorRepository,
) : ViewModel() {

    enum class Mode {
        TEXT,
        VOICE,
    }

    data class ConversationTurn(
        val id: String = UUID.randomUUID().toString(),
        val sourceLang: TranslatorLanguage,
        val targetLang: TranslatorLanguage,
        val isFromLangA: Boolean,
        val sourceText: String,
        val sourcePinyin: String?,
        val translatedText: String,
        val translatedPinyin: String?,
    )

    data class SpeakRequest(
        val text: String,
        val language: TranslatorLanguage,
    )

    private val _langA = MutableStateFlow(TranslatorLanguage.MANDARIN)
    val langA: StateFlow<TranslatorLanguage> = _langA.asStateFlow()

    private val _langB = MutableStateFlow(TranslatorLanguage.INDONESIAN)
    val langB: StateFlow<TranslatorLanguage> = _langB.asStateFlow()

    private val _activeMode = MutableStateFlow(Mode.VOICE)
    val activeMode: StateFlow<Mode> = _activeMode.asStateFlow()

    private val _autoSpeak = MutableStateFlow(true)
    val autoSpeak: StateFlow<Boolean> = _autoSpeak.asStateFlow()

    private val _nextExpectedSide = MutableStateFlow("auto")
    val nextExpectedSide: StateFlow<String> = _nextExpectedSide.asStateFlow()

    private val _isTranslating = MutableStateFlow(false)
    val isTranslating: StateFlow<Boolean> = _isTranslating.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _activeRecordingDirection = MutableStateFlow("auto")
    val activeRecordingDirection: StateFlow<String> = _activeRecordingDirection.asStateFlow()

    private val _textResult = MutableStateFlow<TranslateResponse?>(null)
    val textResult: StateFlow<TranslateResponse?> = _textResult.asStateFlow()

    private val _turns = MutableStateFlow<List<ConversationTurn>>(emptyList())
    val turns: StateFlow<List<ConversationTurn>> = _turns.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>()
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    private val _speakEvent = MutableSharedFlow<SpeakRequest>()
    val speakEvent: SharedFlow<SpeakRequest> = _speakEvent.asSharedFlow()

    fun setMode(mode: Mode) {
        _activeMode.value = mode
    }

    fun setAutoSpeak(enabled: Boolean) {
        _autoSpeak.value = enabled
    }

    fun setLangA(language: TranslatorLanguage) {
        if (language == _langB.value) {
            _langB.value = _langA.value
        }
        _langA.value = language
        _nextExpectedSide.value = "auto"
    }

    fun setLangB(language: TranslatorLanguage) {
        if (language == _langA.value) {
            _langA.value = _langB.value
        }
        _langB.value = language
        _nextExpectedSide.value = "auto"
    }

    fun swapLanguages() {
        val oldA = _langA.value
        _langA.value = _langB.value
        _langB.value = oldA
        _nextExpectedSide.value = "auto"
    }

    fun setRecordingState(recording: Boolean, direction: String = _activeRecordingDirection.value) {
        _isRecording.value = recording
        _activeRecordingDirection.value = direction
    }

    fun emitRecordingError(msg: String) {
        _isRecording.value = false
        viewModelScope.launch { _toastMessage.emit(msg) }
    }

    fun clearTextResult() {
        _textResult.value = null
    }

    fun clearConversation() {
        _turns.value = emptyList()
        _nextExpectedSide.value = "auto"
    }

    fun translateText(input: String, direction: String = "auto") {
        val clean = input.trim()
        if (clean.isEmpty()) {
            viewModelScope.launch { _toastMessage.emit("Type a word or sentence to translate.") }
            return
        }
        if (_isTranslating.value) return
        _isTranslating.value = true

        viewModelScope.launch {
            val a = _langA.value
            val b = _langB.value
            when (val res = translatorRepository.translateText(clean, a.code, b.code, direction)) {
                is Resource.Success -> {
                    _textResult.value = res.data
                }
                is Resource.Error -> {
                    _toastMessage.emit(res.message)
                }
                Resource.Loading -> Unit
            }
            _isTranslating.value = false
        }
    }

    fun submitVoiceWav(wavBytes: ByteArray, direction: String) {
        _isRecording.value = false
        if (_isTranslating.value) return
        _isTranslating.value = true

        viewModelScope.launch {
            val a = _langA.value
            val b = _langB.value
            when (val res = translatorRepository.translateVoiceWav(wavBytes, a.code, b.code, direction)) {
                is Resource.Success -> {
                    val data = res.data
                    val det = TranslatorLanguage.fromCode(data.detectedLanguage)
                    val tgt = TranslatorLanguage.fromCode(data.targetLanguage)
                    val fromA = det.code == a.code
                    val turn = ConversationTurn(
                        sourceLang = det,
                        targetLang = tgt,
                        isFromLangA = fromA,
                        sourceText = data.sourceText,
                        sourcePinyin = data.sourcePinyin,
                        translatedText = data.translatedText,
                        translatedPinyin = data.translatedPinyin,
                    )
                    _turns.value = _turns.value + turn
                    _nextExpectedSide.value = if (fromA) "B" else "A"
                    if (_autoSpeak.value && data.translatedText.isNotBlank()) {
                        _speakEvent.emit(SpeakRequest(text = data.translatedText, language = tgt))
                    }
                }
                is Resource.Error -> {
                    _toastMessage.emit(res.message)
                }
                Resource.Loading -> Unit
            }
            _isTranslating.value = false
        }
    }

    companion object {
        fun factory(translatorRepository: TranslatorRepository): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    TranslatorViewModel(translatorRepository)
                }
            }
    }
}

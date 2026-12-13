package com.faldo.hsk_quest.data.repository

import android.util.Base64
import com.faldo.hsk_quest.data.model.TextTranslateRequest
import com.faldo.hsk_quest.data.model.TranslateResponse
import com.faldo.hsk_quest.data.model.VoiceTranslateRequest
import com.faldo.hsk_quest.data.remote.ApiErrorParser
import com.faldo.hsk_quest.data.remote.ApiService
import com.faldo.hsk_quest.util.Resource
import java.io.IOException

/**
 * Network gateway for AI bidirectional text & voice translation via FastAPI + Gemini.
 */
class TranslatorRepository(
    private val api: ApiService,
) {

    suspend fun translateText(
        text: String,
        langA: String,
        langB: String,
        direction: String = "auto",
    ): Resource<TranslateResponse> {
        return try {
            val response = api.translateText(
                TextTranslateRequest(
                    text = text.trim(),
                    langA = langA,
                    langB = langB,
                    direction = direction,
                )
            )
            val body = response.body()
            if (response.isSuccessful && body != null) {
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            Resource.Error(AuthRepository.NETWORK_ERROR)
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Translation failed")
        }
    }

    suspend fun translateVoiceWav(
        wavBytes: ByteArray,
        langA: String,
        langB: String,
        direction: String = "auto",
    ): Resource<TranslateResponse> {
        return try {
            val encoded = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
            val response = api.translateVoice(
                VoiceTranslateRequest(
                    audioBase64 = encoded,
                    mimeType = "audio/wav",
                    langA = langA,
                    langB = langB,
                    direction = direction,
                )
            )
            val body = response.body()
            if (response.isSuccessful && body != null) {
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            Resource.Error(AuthRepository.NETWORK_ERROR)
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Voice translation failed")
        }
    }
}

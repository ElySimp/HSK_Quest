package com.faldo.hsk_quest.data.remote

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Global session event bus notifying the active Activity when an HTTP 401
 * expires the current authentication token so the user is returned to Login.
 */
object SessionEventBus {
    private val handlingExpiry = AtomicBoolean(false)
    private val _sessionExpired = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val sessionExpired: SharedFlow<Unit> = _sessionExpired.asSharedFlow()

    fun emitSessionExpired() {
        if (handlingExpiry.compareAndSet(false, true)) {
            _sessionExpired.tryEmit(Unit)
        }
    }

    fun resetExpiryFlag() {
        handlingExpiry.set(false)
    }
}

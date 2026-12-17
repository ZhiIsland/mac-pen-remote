package io.nekohasekai.screensharing.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Waits for a displayed frame, including negotiation and hardware decoding. */
internal class FirstPictureWatchdog(private val scope: CoroutineScope) {
    private var job: Job? = null

    fun start(
        isBackground: () -> Boolean,
        isPending: () -> Boolean,
        requestKeyframe: () -> Unit = {},
        timedOut: () -> Unit,
    ) {
        cancel()
        job = scope.launch {
            delay(KEYFRAME_MILLIS)
            if (!isPending()) return@launch
            if (!isBackground()) requestKeyframe()
            delay(TIMEOUT_MILLIS - KEYFRAME_MILLIS)
            while (isPending() && isBackground()) delay(500)
            if (isPending()) timedOut()
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }

    companion object {
        private const val KEYFRAME_MILLIS = 4_000L
        const val TIMEOUT_MILLIS = 12_000L
    }
}

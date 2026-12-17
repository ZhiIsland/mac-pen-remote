package io.nekohasekai.screensharing.privacy

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.nekohasekai.screensharing.App
import io.nekohasekai.screensharing.model.Persisted
import kotlinx.serialization.serializer

internal object PrivacyOptions {
    private val lockPrefs = App.instance.getSharedPreferences("app-lock", 0)
    var lock by mutableStateOf(lockPrefs.getBoolean("enabled", false))
        private set

    fun changeLock(value: Boolean): Boolean {
        if (!lockPrefs.edit().putBoolean("enabled", value).commit()) return false
        lock = value
        return true
    }

    var privateScreen by Persisted("privateScreen", serializer<Boolean>(), false)
    var thumbnails by Persisted("storeThumbnails", serializer<Boolean>(), true)
    var pip by Persisted("pictureInPicture", serializer<Boolean>(), false)
    var clipboardDirection by Persisted("clipboardDirection", serializer<String>(), "both")
    var allowSensitive by Persisted("allowSensitive", serializer<Boolean>(), false)
    val syncAllowed get() = clipboardDirection != "manual"
    val sendsClipboard get() = clipboardDirection != "receive"
    val receivesClipboard get() = clipboardDirection != "send"
}

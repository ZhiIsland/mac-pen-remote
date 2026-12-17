package io.nekohasekai.screensharing.privacy

internal object ClipboardPolicy {
    private val pairingCode = Regex("""mpr1\.[A-Za-z0-9_-]{43}\.[A-Za-z0-9_-]{32}""")

    fun containsPairingCode(text: CharSequence): Boolean = pairingCode.containsMatchIn(text)

    fun allows(direction: String, sending: Boolean, manual: Boolean, sensitive: Boolean, allowSensitive: Boolean): Boolean {
        if (sensitive && !allowSensitive) return false
        return when (direction) {
            "both" -> true
            "send" -> sending
            "receive" -> !sending
            "manual" -> manual
            else -> false
        }
    }
}

package cat.rumb.app.data.debug

/** Also applied to SDK messages read from logcat, before displaying or sharing diagnostics. */
internal object DiagnosticText {
    private val url = Regex("""(?i)\b(https?://|content://)\S+""")
    private val secret = Regex(
        """(?i)\b(authorization|x-api-key|api[_-]?key|access[_-]?token|refresh[_-]?token|password|token)["']?\s*[:=]\s*[^\r\n]*""",
    )

    fun redact(message: String): String {
        if (':' !in message && '=' !in message) return message
        val withoutUrls = if ("://" in message) url.replace(message) { "${it.groupValues[1]}[…]" } else message
        return secret.replace(withoutUrls) { "${it.groupValues[1]}=[…]" }
    }
}

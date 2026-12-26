package cat.rumb.app.data.prefs

import android.content.Context
import cat.rumb.app.data.sync.SyncEndpoint
import okhttp3.HttpUrl

/** Encrypted server, credentials and session. Requests use a single immutable account snapshot. */
class EndurainPreferences internal constructor(private val secure: EncryptedSettings) {
    enum class AuthMode { API_KEY, CREDENTIALS }

    val host get() = secure.string(KEY_HOST)
    val authMode get() = AuthMode.entries.firstOrNull { it.name == secure.string(KEY_AUTH_MODE) }
        ?: AuthMode.CREDENTIALS
    val apiKey get() = secure.string(KEY_API_KEY)
    val username get() = secure.string(KEY_USERNAME)
    val password get() = secure.string(KEY_PASSWORD)

    internal data class Account(
        val endpoint: HttpUrl,
        val mode: AuthMode,
        val username: String?,
        val password: String?,
        val apiKey: String?,
    ) {
        override fun toString() = "Endurain($mode)"
    }

    val isConfigured: Boolean get() = account() != null

    internal fun account(): Account? = synchronized(secure) {
        val endpoint = SyncEndpoint.parse(host) ?: return null
        when (val mode = authMode) {
            AuthMode.API_KEY -> {
                val key = apiKey?.takeIf { it.isNotBlank() && it.all { c -> c in ' '..'~' } } ?: return null
                Account(endpoint, mode, null, null, key)
            }
            AuthMode.CREDENTIALS -> {
                val user = username?.takeIf { it.isNotBlank() } ?: return null
                val pass = password?.takeIf { it.isNotBlank() } ?: return null
                Account(endpoint, mode, user, pass, null)
            }
        }
    }

    fun save(host: String?, mode: AuthMode, username: String?, password: String?, apiKey: String?): Boolean =
        synchronized(secure) {
            val server = host?.trim()?.takeIf { it.isNotEmpty() }
            if (server != null && SyncEndpoint.parse(server) == null) return false
            secure.save {
                putString(KEY_HOST, server?.trimEnd('/'))
                putString(KEY_AUTH_MODE, mode.name)
                putString(KEY_USERNAME, username)
                putString(KEY_PASSWORD, password)
                putString(KEY_API_KEY, apiKey)
                remove(KEY_ACCESS).remove(KEY_REFRESH).remove(KEY_ACCESS_EXP).remove(KEY_REFRESH_EXP)
            }
        }

    internal fun token(account: Account, now: Long, refresh: Boolean): String? = synchronized(secure) {
        if (account != account()) return null
        val expiry = secure.long(if (refresh) KEY_REFRESH_EXP else KEY_ACCESS_EXP)
        if (expiry <= now) return null
        secure.string(if (refresh) KEY_REFRESH else KEY_ACCESS)
    }

    /** Do not let an old request write its rotated session over a newly configured account. */
    internal fun storeTokens(
        account: Account, access: String, expiresAt: Long, refresh: String?, refreshExpiresAt: Long,
    ): Boolean = synchronized(secure) {
        if (account != account()) return false
        secure.save {
            putString(KEY_ACCESS, access)
            putLong(KEY_ACCESS_EXP, expiresAt)
            if (refresh != null) {
                putString(KEY_REFRESH, refresh)
                putLong(KEY_REFRESH_EXP, refreshExpiresAt)
            }
        }
    }

    companion object {
        private const val KEY_HOST = "endurain_host"
        private const val KEY_API_KEY = "endurain_api_key"
        private const val KEY_AUTH_MODE = "endurain_auth_mode"
        private const val KEY_USERNAME = "endurain_username"
        private const val KEY_PASSWORD = "endurain_password"
        private const val KEY_ACCESS = "endurain_access_token"
        private const val KEY_REFRESH = "endurain_refresh_token"
        private const val KEY_ACCESS_EXP = "endurain_access_exp"
        private const val KEY_REFRESH_EXP = "endurain_refresh_exp"

        fun get(context: Context) = EndurainPreferences(
            EncryptedSettings.get(context, "endurain_secure", "endurain_prefs"),
        )
    }
}

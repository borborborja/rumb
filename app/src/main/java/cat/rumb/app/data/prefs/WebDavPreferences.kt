package cat.rumb.app.data.prefs

import android.content.Context
import cat.rumb.app.data.sync.SyncEndpoint
import okhttp3.HttpUrl

/** WebDAV collection and credentials are stored together and replaced in a single edit. */
class WebDavPreferences internal constructor(private val secure: EncryptedSettings) {
    val url get() = secure.string(KEY_URL)
    val user get() = secure.string(KEY_USER)
    val pass get() = secure.string(KEY_PASS)

    internal class Account(val collection: HttpUrl, val user: String, val password: String)

    internal fun account(): Account? = synchronized(secure) {
        val endpoint = SyncEndpoint.parse(url) ?: return null
        val username = user?.takeIf { it.isNotBlank() } ?: return null
        val password = pass?.takeIf { it.isNotBlank() } ?: return null
        Account(endpoint, username, password)
    }

    val isConfigured: Boolean get() = account() != null

    fun save(url: String?, user: String?, pass: String?): Boolean = synchronized(secure) {
        val server = url?.trim()?.takeIf { it.isNotEmpty() }
        if (server != null && SyncEndpoint.parse(server) == null) return false
        secure.save {
            putString(KEY_URL, server?.trimEnd('/'))
            putString(KEY_USER, user)
            putString(KEY_PASS, pass)
        }
    }

    companion object {
        private const val KEY_URL = "webdav_url"
        private const val KEY_USER = "webdav_user"
        private const val KEY_PASS = "webdav_pass"

        fun get(context: Context) = WebDavPreferences(
            EncryptedSettings.get(context, "webdav_secure", "webdav_prefs"),
        )
    }
}

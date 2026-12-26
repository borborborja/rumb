@file:Suppress("DEPRECATION") // Preserve the keysets and format of existing Endurain installations.

package cat.rumb.app.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import cat.rumb.app.data.debug.DebugLog

/**
 * One Keystore-backed store per purpose. Opening it can fail temporarily (e.g. before unlock).
 * In that case callers get no credentials and writes fail, with a fresh attempt on the next access.
 * Never redirect a write to the legacy file or replace an unreadable keyset.
 */
internal class EncryptedSettings(
    private val legacy: SharedPreferences,
    private val migrate: (String) -> Boolean,
    private val exists: () -> Boolean,
    private val open: () -> SharedPreferences,
) {
    private var ready: SharedPreferences? = null

    @Synchronized
    private fun store(create: Boolean): SharedPreferences? {
        ready?.let { return it }
        val old = legacy.all.filterKeys(migrate)
        // Avoid generating keys on startup for users who have never configured a service.
        if (!create && old.isEmpty() && !exists()) return null
        val encrypted = open()
        if (old.isNotEmpty()) {
            val writer = encrypted.edit()
            for ((key, value) in old) {
                // A restart between commits must not overwrite more recent encrypted values.
                if (encrypted.contains(key)) continue
                when (value) {
                    is String -> writer.putString(key, value)
                    is Long -> writer.putLong(key, value)
                    else -> return null
                }
            }
            if (!writer.commit()) return null
            val removal = legacy.edit()
            old.keys.forEach(removal::remove)
            if (!removal.commit()) return null
        }
        ready = encrypted
        return encrypted
    }

    private fun <T> access(create: Boolean, block: (SharedPreferences) -> T): T? = try {
        store(create)?.let(block)
    } catch (e: Exception) {
        DebugLog.w("Preferències", "Magatzem xifrat no disponible (${e.javaClass.simpleName})")
        null
    }

    fun string(key: String) = access(false) { it.getString(key, null) }
    fun long(key: String) = access(false) { it.getLong(key, 0L) } ?: 0L

    /** Related fields become visible together. Call from an IO dispatcher for persistent writes. */
    fun save(change: SharedPreferences.Editor.() -> Unit): Boolean =
        access(true) { it.edit().apply(change).commit() } == true

    companion object {
        private val stores = mutableMapOf<String, EncryptedSettings>()

        @Synchronized
        fun get(
            context: Context,
            name: String,
            legacyName: String,
            migrate: (String) -> Boolean = { true },
        ): EncryptedSettings = stores.getOrPut(name) {
            val app = context.applicationContext
            EncryptedSettings(
                legacy = app.getSharedPreferences(legacyName, Context.MODE_PRIVATE),
                migrate = migrate,
                exists = { app.getSharedPreferences(name, Context.MODE_PRIVATE).all.isNotEmpty() },
                open = {
                    val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
                    EncryptedSharedPreferences.create(
                        app, name, key,
                        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                    )
                },
            )
        }
    }
}

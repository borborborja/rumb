package cat.rumb.app.data.prefs

import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class EncryptedSettingsTest {
    private class Storage(vararg initial: Pair<String, Any>) {
        val values = initial.toMap().toMutableMap()
        var writable = true
        val prefs = mockk<SharedPreferences>()

        init {
            every { prefs.all } answers { values.toMap() }
            every { prefs.contains(any()) } answers { values.containsKey(firstArg()) }
            every { prefs.getString(any(), null) } answers { values[firstArg()] as? String }
            every { prefs.getLong(any(), 0L) } answers { values[firstArg()] as? Long ?: 0L }
            every { prefs.edit() } answers {
                val changes = mutableMapOf<String, Any?>()
                val editor = mockk<SharedPreferences.Editor>()
                every { editor.putString(any(), any()) } answers {
                    changes[firstArg()] = secondArg<String?>()
                    editor
                }
                every { editor.putLong(any(), any()) } answers {
                    changes[firstArg()] = secondArg<Long>()
                    editor
                }
                every { editor.remove(any()) } answers {
                    changes[firstArg()] = null
                    editor
                }
                every { editor.commit() } answers {
                    if (writable) changes.forEach { (k, v) ->
                        if (v == null) values.remove(k) else values[k] = v
                    }
                    writable
                }
                editor
            }
        }
    }

    private val source = Storage("key" to "legacy", "clock" to 123L, "layout" to "unchanged")
    private val target = Storage()
    private val store = EncryptedSettings(source.prefs, { it != "layout" }, { true }) { target.prefs }

    @Test
    fun migrationOnlyClearsCopiedKeysAfterDurableWrite() {
        target.writable = false
        assertThat(store.string("key")).isNull()
        assertThat(source.values).containsEntry("key", "legacy")
        target.writable = true
        assertThat(store.string("key")).isEqualTo("legacy")
        assertThat(store.long("clock")).isEqualTo(123L)
        assertThat(source.values).containsOnlyKeys("layout")
    }

    @Test
    fun migrationResumesAfterRestartWithoutOverwritingEncryptedCredentials() {
        target.values["key"] = "newer"
        assertThat(store.string("key")).isEqualTo("newer")
        assertThat(source.values).containsOnlyKeys("layout")
    }

    @Test
    fun noPlaintextFallbackAndNoKeyGenerationOnAnEmptyRead() {
        val plain = Storage()
        var attempts = 0
        val unavailable = EncryptedSettings(plain.prefs, { true }, { false }) {
            attempts++
            error("Magatzem no disponible")
        }
        assertThat(unavailable.string("pass")).isNull()
        assertThat(attempts).isZero()
        assertThat(unavailable.save { putString("pass", "secret") }).isFalse()
        assertThat(attempts).isOne()
        assertThat(plain.values).isEmpty()
    }

    @Test
    fun credentialsAndTheirServerChangeTogetherAndOldSessionsCannotReturn() {
        val prefs = EndurainPreferences(store)
        val mode = EndurainPreferences.AuthMode.CREDENTIALS
        assertThat(prefs.save("https://one.example/", mode, "alice", "pass", null)).isTrue()
        val account = checkNotNull(prefs.account())
        assertThat(account.toString()).doesNotContain("alice", "pass")
        assertThat(prefs.storeTokens(account, "session", 500L, "refresh", 900L)).isTrue()
        assertThat(prefs.token(account, 450L, false)).isEqualTo("session")
        assertThat(prefs.token(account, 500L, false)).isNull()
        assertThat(prefs.save("https://two.example", mode, "bob", "pw", null)).isTrue()
        assertThat(prefs.storeTokens(account, "stale", 500L, "old", 900L)).isFalse()
        assertThat(prefs.token(checkNotNull(prefs.account()), 450L, true)).isNull()
    }

    @Test
    fun webDavAndApiKeysRequireValidDestinations() {
        val dav = WebDavPreferences(store)
        assertThat(dav.save("https://server.example/dav", "user", "pw")).isTrue()
        assertThat(dav.account()?.collection?.encodedPath).isEqualTo("/dav/")
        assertThat(dav.save("invalid", "user", "other")).isFalse()
        assertThat(dav.pass).isEqualTo("pw")
        val endurain = EndurainPreferences(store)
        assertThat(endurain.save("https://service.example", EndurainPreferences.AuthMode.API_KEY, null, null, "key")).isTrue()
        assertThat(endurain.account()?.apiKey).isEqualTo("key")
        assertThat(endurain.save("", EndurainPreferences.AuthMode.API_KEY, null, null, null)).isTrue()
        assertThat(endurain.isConfigured).isFalse()
    }
}

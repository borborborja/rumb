package cat.rumb.app.data.endurain

import cat.rumb.app.data.prefs.EndurainPreferences
import cat.rumb.app.data.prefs.EndurainPreferences.Account
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** An interceptor must report login failures as IO exceptions to OkHttp. */
class EndurainAuthException(message: String, val code: Int? = null) : IOException(message)

/**
 * The UI and workers may use separate repositories. Serialize token rotation across both and
 * reuse a fresh token if another request already handled the same 401.
 */
internal class EndurainAuth(private val prefs: EndurainPreferences) {
    suspend fun accessToken(account: Account, rejected: String? = null): String = mutex.withLock {
        val now = System.currentTimeMillis()
        val cached = prefs.token(account, now, refresh = false)
        if (cached != null && cached != rejected) return@withLock cached
        if (account != prefs.account()) throw EndurainAuthException("La configuració ha canviat")

        val api = EndurainClient.bare(account.endpoint)
        val refresh = prefs.token(account, now, refresh = true)
        if (refresh != null) {
            val response = api.refresh(bearerRefresh = "Bearer $refresh")
            response.body()?.let { return@withLock storeTokens(account, it) }
            response.errorBody()?.close()
            if (response.code() != 401) throw EndurainAuthException("Refresc HTTP ${response.code()}", response.code())
        }
        val user = account.username ?: throw EndurainAuthException("Falten credencials")
        val password = account.password ?: throw EndurainAuthException("Falten credencials")
        val response = api.login(username = user, password = password)
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            throw EndurainAuthException("Login HTTP ${response.code()}", response.code())
        }
        storeTokens(account, response.body() ?: throw EndurainAuthException("Resposta de login buida"))
    }

    private fun storeTokens(account: Account, t: EndurainTokens): String {
        val now = System.currentTimeMillis()
        val saved = prefs.storeTokens(
            account, t.accessToken, now + t.expiresIn * 1000 - EXPIRY_MARGIN_MS,
            t.refreshToken, now + t.refreshExpiresIn * 1000 - EXPIRY_MARGIN_MS,
        )
        if (!saved) throw EndurainAuthException("No s'ha pogut desar la sessió")
        return t.accessToken
    }

    private companion object {
        val mutex = Mutex()
        const val EXPIRY_MARGIN_MS = 30_000L
    }
}

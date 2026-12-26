package cat.rumb.app.data.endurain

import cat.rumb.app.data.prefs.EndurainPreferences.Account
import cat.rumb.app.data.prefs.EndurainPreferences.AuthMode
import cat.rumb.app.data.sync.SyncEndpoint
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit

/** The endpoint and credentials are captured together, even if settings change during a call. */
internal object EndurainClient {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private fun retrofit(endpoint: HttpUrl, client: OkHttpClient): EndurainApi =
        Retrofit.Builder()
            .baseUrl(endpoint)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(EndurainApi::class.java)

    /** Login and refresh have their own headers and must not recurse through the auth interceptor. */
    fun bare(endpoint: HttpUrl): EndurainApi = retrofit(endpoint, SyncEndpoint.client(endpoint).build())

    fun create(account: Account, auth: EndurainAuth): EndurainApi {
        val client = SyncEndpoint.client(account.endpoint)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder().header("Accept", "application/json")
                when (account.mode) {
                    AuthMode.API_KEY -> request.header("X-API-Key", requireNotNull(account.apiKey))
                    AuthMode.CREDENTIALS -> {
                        val token = runBlocking { auth.accessToken(account) }
                        request.header("X-Client-Type", "mobile").header("Authorization", "Bearer $token")
                    }
                }
                chain.proceed(request.build())
            }
            .authenticator { _, response ->
                val request = response.request
                if (account.mode != AuthMode.CREDENTIALS || request.header("X-Rumb-Retry") != null ||
                    !SyncEndpoint.allows(account.endpoint, request.url)
                ) return@authenticator null
                val rejected = request.header("Authorization")?.removePrefix("Bearer ")
                val fresh = runBlocking { auth.accessToken(account, rejected) }
                request.newBuilder()
                    .header("Authorization", "Bearer $fresh")
                    .header("X-Client-Type", "mobile")
                    .header("X-Rumb-Retry", "1")
                    .build()
            }
            .build()
        return retrofit(account.endpoint, client)
    }
}

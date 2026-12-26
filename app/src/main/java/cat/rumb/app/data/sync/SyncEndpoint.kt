package cat.rumb.app.data.sync

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException

/** Authenticated sync uses an HTTPS base directory, with credentials supplied separately. */
internal object SyncEndpoint {
    fun parse(value: String?): HttpUrl? {
        val url = value?.trim()?.toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.query != null || url.fragment != null
        ) return null
        return if (url.encodedPath.endsWith('/')) url else url.newBuilder().addPathSegment("").build()
    }

    fun allows(origin: HttpUrl, target: HttpUrl): Boolean =
        target.isHttps && origin.host == target.host && origin.port == target.port &&
            target.username.isEmpty() && target.password.isEmpty()

    /** Apply on every network exchange, including follow-ups initiated by OkHttp. */
    fun client(origin: HttpUrl): OkHttpClient.Builder = OkHttpClient.Builder()
        .followSslRedirects(false)
        .addNetworkInterceptor { chain ->
            if (!allows(origin, chain.request().url)) throw IOException("Redirecció fora del servidor configurat")
            chain.proceed(chain.request())
        }
}

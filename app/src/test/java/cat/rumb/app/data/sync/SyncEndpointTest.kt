package cat.rumb.app.data.sync

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class SyncEndpointTest {
    @Test
    fun onlyHttpsDirectoriesWithoutEmbeddedCredentialsAreAccepted() {
        listOf("", "not an address", "http://example.org", "https://u:p@example.org",
            "https://example.org?x=y", "https://example.org#fragment").forEach {
            assertThat(SyncEndpoint.parse(it)).isNull()
        }
        val url = checkNotNull(SyncEndpoint.parse(" https://example.org:8443/dav/user name/ "))
        val file = url.newBuilder().addPathSegment("Afternoon #3.gpx").build()
        assertThat(file.toString()).isEqualTo("https://example.org:8443/dav/user%20name/Afternoon%20%233.gpx")
    }

    @Test
    fun redirectsRemainOnTheConfiguredOrigin() {
        val url = "https://example.org/".toHttpUrl()
        assertThat(SyncEndpoint.allows(url, "https://example.org/activities/".toHttpUrl())).isTrue()
        assertThat(SyncEndpoint.allows(url, "https://example.org:8443/".toHttpUrl())).isFalse()
        assertThat(SyncEndpoint.allows(url, "https://other.example.org/".toHttpUrl())).isFalse()
        assertThat(SyncEndpoint.allows(url, "http://example.org:443/".toHttpUrl())).isFalse()
    }
}

package cat.rumb.app.data.debug

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class DiagnosticTextTest {
    @Test
    fun redactsDiagnosticSecretsWithoutHidingOtherLines() {
        val text = "HTTP 500 https://sample.example/user?key=first\nAuthorization: Bearer second\n" +
            "x-api-key: third\n{\"access_token\":\"fourth\"}\nposition content://files/user/track.gpx\nGPS OK"
        assertThat(DiagnosticText.redact(text))
            .doesNotContain("first", "second", "third", "fourth", "track.gpx")
            .contains("HTTP 500", "GPS OK")
        assertThat(DiagnosticText.redact("punt #42 acc=4m")).isEqualTo("punt #42 acc=4m")
    }
}

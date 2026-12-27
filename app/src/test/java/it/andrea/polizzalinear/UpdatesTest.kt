package it.andrea.polizzalinear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdatesTest {
    private val base = "https://github.com/andreaferra/assicurazione-facile-/releases/download"
    private val releases = """[
        {"tag_name":"v1.9","assets":[{"browser_download_url":"$base/v1.9/a.apk"}]},
        {"tag_name":"v1.10","assets":[{"browser_download_url":"$base/v1.10/a.apk"}]},
        {"tag_name":"v3.0","assets":[{"browser_download_url":"https://example.com/a.apk"}]},
        {"tag_name":"v2.0","assets":[]}]"""

    @Test
    fun `propone la versione più nuova con un APK del repo`() =
        assertEquals(AppUpdate("1.10", "$base/v1.10/a.apk"), Updates.newest(releases, "1.3"))

    @Test
    fun `nessun aggiornamento`() {
        assertNull(Updates.newest(releases, "1.10"))
        assertNull(Updates.newest("[]", "1.3"))
    }
}

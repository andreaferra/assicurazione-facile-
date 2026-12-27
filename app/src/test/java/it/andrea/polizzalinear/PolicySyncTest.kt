package it.andrea.polizzalinear

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

/** Il ciclo completo contro un finto server Gmail/Drive. */
class PolicySyncTest {
    private val server = MockWebServer()
    private val driveKeys = mutableSetOf<String>()
    private var folders = 0
    private val archived = mutableListOf<String>()
    private val archive = object : DocumentArchive {
        override fun contains(key: String) = key in archived
        override fun add(key: String, name: String, receivedAtMillis: Long, content: ByteArray) {
            archived += key
        }
    }
    private lateinit var sync: PolicySync

    private fun encode(text: String, charset: String = "UTF-8") =
        Base64.getUrlEncoder().encodeToString(text.toByteArray(charset(charset)))

    private fun message(from: String, subject: String, parts: String, at: Long = 1767000000000) =
        """{"internalDate":"$at","payload":{"filename":"","headers":[{"name":"From","value":"$from"},
           {"name":"Subject","value":"$subject"}],"parts":[$parts]}}"""

    private val pdfPart = """{"partId":"1","filename":"polizza.pdf","mimeType":"application/pdf","body":{"attachmentId":"A"}}"""

    private val messages = mapOf(
        "vecchia" to message("Linear <info@linear.it>", "Documentazione polizza", pdfPart, 1700000000000),
        "nuova" to message(
            "Linear <no-reply@mail.linear.it>", "La tua documentazione polizza auto",
            """{"partId":"0","filename":"","mimeType":"text/html","body":{"data":"${encode("<p>Scade il 15/01/2027.</p>")}"}},
               $pdfPart,
               {"partId":"2","filename":"logo.png","mimeType":"image/png","body":{"attachmentId":"L"},
                "headers":[{"name":"Content-Disposition","value":"inline"}]}""",
        ),
        "avviso" to message(
            "clienti@linear.it", "Avviso",
            """{"partId":"0","filename":"","mimeType":"text/plain","body":{"data":"${encode("Novità", "windows-1252")}"}}""",
        ),
        "falsa" to message("""linear.it <x@truffa.example>""", "Documentazione polizza", pdfPart),
    )

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath
                val query = request.requestUrl!!.queryParameter("q").orEmpty()
                if (request.getHeader("Authorization") != "Bearer token") return MockResponse().setResponseCode(401)
                val body = when {
                    path.endsWith("/messages") && "newer_than" in query ->
                        """{"messages":[{"id":"nuova"},{"id":"avviso"},{"id":"falsa"}]}"""
                    path.endsWith("/messages") && request.requestUrl!!.queryParameter("pageToken") == null ->
                        """{"messages":[{"id":"vecchia"}],"nextPageToken":"a+b"}"""
                    path.endsWith("/messages") -> """{"messages":[{"id":"nuova"},{"id":"falsa"}]}"""
                    "/attachments/" in path -> """{"data":"AAEC"}"""
                    "/messages/" in path -> messages.getValue(path.substringAfterLast('/'))
                    path.startsWith("/upload") -> {
                        driveKeys += Regex("\"gmailKey\":\"([^\"]+)").find(request.body.readUtf8())!!.groupValues[1]
                        """{"id":"file"}"""
                    }
                    request.method == "POST" -> """{"id":"cartella"}""".also { folders++ }
                    "ruolo" in query -> if (folders == 0) """{"files":[]}""" else """{"files":[{"id":"cartella"}]}"""
                    else -> if (driveKeys.any { "value='$it'" in query }) """{"files":[{"id":"file"}]}""" else """{"files":[]}"""
                }
                return MockResponse().setBody(body)
            }
        }
        server.start()
        val url = server.url("/").toString().trimEnd('/')
        sync = PolicySync(GoogleApi("token", url, url), archive)
    }

    @After
    fun stop() = server.shutdown()

    @Test
    fun `copia gli allegati, legge le comunicazioni e scarta il mittente falso`() {
        val result = sync.run(Policy.DEFAULT, emptySet())
        assertEquals(setOf("vecchia-1", "nuova-1"), driveKeys)
        assertEquals(listOf("vecchia-1", "nuova-1"), archived)
        assertEquals(listOf("nuova", "avviso"), result.communications.map { it.id })
        assertEquals("Scade il 15/01/2027.", result.communications[0].text)
        assertEquals("Novità", result.communications[1].text)
        assertEquals(2, result.copiedFiles)
        assertEquals(1, folders)
    }

    @Test
    fun `il secondo controllo non crea doppioni`() {
        val first = sync.run(Policy.DEFAULT, emptySet())
        val second = sync.run(Policy.DEFAULT, first.seen)
        assertEquals(0, second.copiedFiles)
        assertTrue(second.communications.isEmpty())
        assertEquals(2, archived.size)
    }

    @Test
    fun `le parole di avviso filtrano ma i nuovi documenti avvisano sempre`() {
        val result = sync.run(Policy.DEFAULT.copy(alertWords = "rimborso"), emptySet())
        assertEquals(listOf("nuova"), result.communications.map { it.id })
    }

    @Test
    fun `senza mittente non legge la posta`() {
        assertThrows(IllegalArgumentException::class.java) { sync.run(Policy.DEFAULT.copy(sender = " , "), emptySet()) }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `token scaduto`() {
        val url = server.url("/").toString().trimEnd('/')
        val error = assertThrows(HttpException::class.java) { GoogleApi("altro", url, url).searchMessageIds("x") }
        assertEquals(401, error.code)
    }
}

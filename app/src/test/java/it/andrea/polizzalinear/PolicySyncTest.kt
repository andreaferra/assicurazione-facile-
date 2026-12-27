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
    private val folders = mutableListOf<String>()
    private var savedFolder: DriveFolder? = null
    private val moves = mutableListOf<String>()
    private val archived = mutableListOf<String>()
    private val archive = object : DocumentArchive {
        override fun contains(key: String) = key in archived
        override fun add(key: String, name: String, receivedAtMillis: Long, content: ByteArray) {
            archived += key
        }
        override fun keys() = archived.toSet()
        override fun folder() = savedFolder
        override fun saveFolder(folder: DriveFolder) {
            savedFolder = folder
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
                    request.getHeader("X-HTTP-Method-Override") == "PATCH" -> {
                        val url = request.requestUrl!!
                        moves += "${url.queryParameter("removeParents")}>${url.queryParameter("addParents")}"
                        """{"id":"file"}"""
                    }
                    request.method == "POST" -> {
                        val json = org.json.JSONObject(request.body.readUtf8())
                        folders += json.getJSONArray("parents").getString(0) + ">" + json.getString("name")
                        """{"id":"cartella${folders.size}"}"""
                    }
                    path.endsWith("/files/cestinata") -> """{"trashed":true,"mimeType":"application/vnd.google-apps.folder"}"""
                    path.endsWith("/files/documento0") -> """{"trashed":false,"mimeType":"application/pdf"}"""
                    "/files/" in path -> """{"trashed":false,"mimeType":"application/vnd.google-apps.folder"}"""
                    query == "name='L\\'auto' and mimeType='application/vnd.google-apps.folder' and 'root' in parents and trashed=false" ->
                        """{"files":[{"id":"esistente"}]}"""
                    else -> if (driveKeys.any { "value='$it'" in query }) """{"files":[{"id":"file","parents":["vecchia"]}]}""" else """{"files":[]}"""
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
        assertEquals(listOf("root>Assicurazione auto Linear"), folders)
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
    fun `segue il percorso su Drive e crea solo le cartelle mancanti`() {
        sync.run(Policy.DEFAULT.copy(folderName = "Il mio Drive/ L'auto //Polizze/2026"), emptySet())
        assertEquals(listOf("esistente>Polizze", "cartella1>2026"), folders)
        assertEquals(DriveFolder("L'auto/Polizze/2026", "cartella2"), savedFolder)
    }

    @Test
    fun `con un link usa quella cartella e ci sposta i documenti già copiati`() {
        sync.run(Policy.DEFAULT, emptySet())
        folders.clear()
        val linked = Policy.DEFAULT.copy(folderName = "https://drive.google.com/drive/folders/abcdefghij123?usp=sharing")
        val result = sync.run(linked, emptySet())
        assertEquals(2, result.movedFiles)
        assertEquals(listOf("vecchia>abcdefghij123", "vecchia>abcdefghij123"), moves)
        assertEquals(DriveFolder("id:abcdefghij123", "abcdefghij123"), savedFolder)
        assertTrue(folders.isEmpty())
        assertEquals(0, sync.run(linked, emptySet()).movedFiles)
    }

    @Test
    fun `un link che non è una cartella viene rifiutato`() {
        val linked = Policy.DEFAULT.copy(folderName = "https://drive.google.com/open?id=documento0")
        assertThrows(IllegalStateException::class.java) { sync.run(linked, emptySet()) }
        assertTrue(folders.isEmpty() && driveKeys.isEmpty())
    }

    @Test
    fun `riusa la cartella nota e la ricrea se cestinata`() {
        savedFolder = DriveFolder("Assicurazione auto Linear", "nota")
        sync.run(Policy.DEFAULT, emptySet())
        assertTrue(folders.isEmpty())
        driveKeys.clear()
        savedFolder = DriveFolder("Assicurazione auto Linear", "cestinata")
        sync.run(Policy.DEFAULT, emptySet())
        assertEquals(1, folders.size)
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

package it.andrea.polizzalinear

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Base64
import java.util.UUID

class HttpException(val code: Int, body: String) : IOException("HTTP $code: ${body.take(300)}")

data class Attachment(
    val messageId: String,
    val partId: String,
    val attachmentId: String?,
    val inlineData: String?,
    val fileName: String,
    val mimeType: String,
) {
    /** L'attachmentId di Gmail cambia a ogni lettura: messaggio + parte invece è stabile. */
    val key: String get() = "$messageId-$partId"
}

data class Message(
    val from: String,
    val subject: String,
    val receivedAtMillis: Long,
    val text: String,
    val attachments: List<Attachment>,
)

/** Client minimale per le API REST di Gmail (sola lettura) e Drive. */
class GoogleApi(
    private val token: String,
    private val gmailBase: String = "https://gmail.googleapis.com",
    private val driveBase: String = "https://www.googleapis.com",
) {
    // ---------- Gmail ----------

    fun searchMessageIds(query: String): List<String> {
        val ids = mutableListOf<String>()
        var pageToken: String? = null
        do {
            val page = pageToken?.let { "&pageToken=${enc(it)}" }.orEmpty()
            val json = getJson("$gmailBase/gmail/v1/users/me/messages?maxResults=100&q=${enc(query)}$page")
            val messages = json.optJSONArray("messages")
            if (messages != null) {
                for (i in 0 until messages.length()) ids += messages.getJSONObject(i).getString("id")
            }
            pageToken = json.optString("nextPageToken").ifEmpty { null }
        } while (pageToken != null)
        return ids
    }

    fun readMessage(messageId: String): Message {
        val message = getJson("$gmailBase/gmail/v1/users/me/messages/$messageId?format=full")
        val payload = message.optJSONObject("payload") ?: JSONObject()
        val attachments = mutableListOf<Attachment>()
        val plain = StringBuilder()
        val html = StringBuilder()
        collect(payload, messageId, attachments, plain, html)
        val text = when {
            plain.isNotBlank() -> plain.toString()
            html.isNotBlank() -> MailText.fromHtml(html.toString())
            else -> MailText.fromHtml(message.optString("snippet"))
        }
        return Message(
            from = header(payload, "From"),
            subject = header(payload, "Subject"),
            receivedAtMillis = message.optString("internalDate").toLongOrNull() ?: 0L,
            text = MailText.tidy(text),
            attachments = attachments,
        )
    }

    private fun collect(
        part: JSONObject,
        messageId: String,
        attachments: MutableList<Attachment>,
        plain: StringBuilder,
        html: StringBuilder,
    ) {
        val name = part.optString("filename")
        val mimeType = part.optString("mimeType")
        val body = part.optJSONObject("body")
        val attachmentId = body?.optString("attachmentId").orEmpty().ifEmpty { null }
        val data = body?.optString("data").orEmpty().ifEmpty { null }
        if (name.isBlank()) {
            if (data != null && mimeType == "text/plain") plain.append(MailText.decode(decode(data))).append('\n')
            if (data != null && mimeType == "text/html") html.append(MailText.decode(decode(data))).append('\n')
        } else if ((attachmentId != null || data != null) && !isInlineImage(part)) {
            attachments += Attachment(
                messageId = messageId,
                partId = part.optString("partId"),
                attachmentId = attachmentId,
                inlineData = data,
                fileName = name,
                mimeType = mimeType.ifEmpty { "application/octet-stream" },
            )
        }
        val parts = part.optJSONArray("parts") ?: return
        for (i in 0 until parts.length()) collect(parts.getJSONObject(i), messageId, attachments, plain, html)
    }

    private fun header(part: JSONObject, name: String): String {
        val headers = part.optJSONArray("headers") ?: return ""
        for (i in 0 until headers.length()) {
            val header = headers.getJSONObject(i)
            if (header.optString("name").equals(name, ignoreCase = true)) return header.optString("value")
        }
        return ""
    }

    /** Loghi e immagini della firma, che non sono veri allegati. */
    private fun isInlineImage(part: JSONObject): Boolean =
        part.optString("mimeType").startsWith("image/") &&
            header(part, "Content-Disposition").trim().startsWith("inline", ignoreCase = true)

    private fun decode(data: String): ByteArray = Base64.getUrlDecoder().decode(data.trimEnd('='))

    fun download(attachment: Attachment): ByteArray {
        val data = attachment.inlineData ?: getJson(
            "$gmailBase/gmail/v1/users/me/messages/${attachment.messageId}/attachments/${attachment.attachmentId}"
        ).getString("data")
        return decode(data)
    }

    // ---------- Drive ----------

    fun folderAvailable(id: String): Boolean = try {
        val folder = getJson("$driveBase/drive/v3/files/$id?fields=mimeType,trashed")
        folder.optString("mimeType") == FOLDER_TYPE && !folder.optBoolean("trashed")
    } catch (e: HttpException) {
        if (e.code != 404) throw e
        false
    }

    /** Segue il percorso partendo da "Il mio Drive" e crea le cartelle che mancano. */
    fun findOrCreatePath(path: List<String>): String = path.fold("root") { parent, name ->
        val escaped = name.replace("\\", "\\\\").replace("'", "\\'")
        findFileId("name='$escaped' and mimeType='$FOLDER_TYPE' and '$parent' in parents and trashed=false")
            ?: createFolder(parent, name)
    }

    private fun createFolder(parent: String, name: String): String {
        val metadata = JSONObject()
            .put("name", name)
            .put("mimeType", FOLDER_TYPE)
            .put("parents", JSONArray().put(parent))
        val response = request(
            "POST", "$driveBase/drive/v3/files?fields=id",
            "application/json; charset=UTF-8", metadata.toString().toByteArray(),
        )
        return JSONObject(response).getString("id")
    }

    /** Controlla anche il cestino, così un file che hai cestinato non viene ricopiato. */
    fun alreadyCopied(key: String): Boolean = findFile(copyOf(key)) != null

    /** Sposta la copia di un allegato, se esiste e non è già nella cartella giusta. */
    fun moveCopy(key: String, folderId: String): Boolean {
        val file = findFile("${copyOf(key)} and trashed=false") ?: return false
        val parents = file.optJSONArray("parents")?.let { array -> List(array.length()) { array.getString(it) } }.orEmpty()
        if (folderId in parents) return false
        val remove = if (parents.isEmpty()) "" else "&removeParents=${enc(parents.joinToString(","))}"
        request(
            "POST", "$driveBase/drive/v3/files/${file.getString("id")}?fields=id&addParents=${enc(folderId)}$remove",
            "application/json; charset=UTF-8", "{}".toByteArray(), override = "PATCH",
        )
        return true
    }

    private fun copyOf(key: String) = "appProperties has { key='gmailKey' and value='$key' }"

    private fun findFileId(query: String): String? = findFile(query)?.getString("id")

    private fun findFile(query: String): JSONObject? {
        val files = getJson("$driveBase/drive/v3/files?pageSize=1&fields=files(id,parents)&q=${enc(query)}")
            .optJSONArray("files")
        return if (files == null || files.length() == 0) null else files.getJSONObject(0)
    }

    fun upload(folderId: String, name: String, attachment: Attachment, content: ByteArray) {
        val metadata = JSONObject()
            .put("name", name)
            .put("parents", JSONArray().put(folderId))
            .put("appProperties", JSONObject().put("gmailKey", attachment.key))
        val boundary = "polizza-${UUID.randomUUID()}"
        val head = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadata\r\n" +
            "--$boundary\r\nContent-Type: ${attachment.mimeType}\r\n\r\n"
        val body = head.toByteArray() + content + "\r\n--$boundary--\r\n".toByteArray()
        request(
            "POST", "$driveBase/upload/drive/v3/files?uploadType=multipart&fields=id",
            "multipart/related; boundary=$boundary", body,
        )
    }

    // ---------- HTTP ----------

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun getJson(url: String) = JSONObject(request("GET", url))

    /** HttpURLConnection non offre PATCH ovunque: Google accetta POST con il metodo vero in un'intestazione. */
    private fun request(
        method: String,
        url: String,
        contentType: String? = null,
        body: ByteArray? = null,
        override: String? = null,
    ): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (override != null) connection.setRequestProperty("X-HTTP-Method-Override", override)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw HttpException(code, text)
            return text
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val FOLDER_TYPE = "application/vnd.google-apps.folder"
    }
}

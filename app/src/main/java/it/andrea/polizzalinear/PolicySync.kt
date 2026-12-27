package it.andrea.polizzalinear

import java.time.Instant
import java.time.ZoneId

data class PolicyResult(
    /** Mail trovate con il filtro dei documenti. */
    val documentMails: Int,
    /** Nuove comunicazioni da segnalare, con gli eventuali allegati copiati. */
    val communications: List<Communication>,
    /** Allegati copiati da mail più vecchie, non segnalate come comunicazioni. */
    val otherFiles: List<String>,
    /** Mail recenti già valutate, da non rileggere la prossima volta. */
    val seen: Set<String>,
) {
    val copiedFiles: Int get() = otherFiles.size + communications.sumOf { it.files.size }
}

/** Archivio dei documenti sul telefono. */
interface DocumentArchive {
    fun contains(key: String): Boolean
    fun add(key: String, name: String, receivedAtMillis: Long, content: ByteArray)

    /** Cartella Drive già usata per questo percorso: resta valida anche se rinominata o spostata. */
    fun folderId(path: String): String?
    fun saveFolderId(path: String, id: String)
}

/** Per una polizza: copia i nuovi allegati su Drive, poi legge le nuove comunicazioni. */
class PolicySync(private val api: GoogleApi, private val archive: DocumentArchive) {

    fun run(policy: Policy, alreadySeen: Set<String>): PolicyResult {
        require(Policy.terms(policy.sender).isNotEmpty()) { "Manca il mittente per la polizza ${policy.name}" }

        val documentIds = api.searchMessageIds(policy.documentsQuery)
        val filesByMessage = mutableMapOf<String, List<String>>()
        var folderId: String? = null
        for (id in documentIds) {
            val message = api.readMessage(id)
            if (!policy.matchesSender(message.from)) continue
            val copied = mutableListOf<String>()
            for (attachment in message.attachments) {
                val onDrive = api.alreadyCopied(attachment.key)
                val onPhone = archive.contains(attachment.key)
                if (onDrive && onPhone) continue
                val name = driveName(message, attachment)
                val content = api.download(attachment)
                if (!onDrive) {
                    val folder = folderId
                        ?: driveFolder(policy).also { folderId = it }
                    api.upload(folder, name, attachment, content)
                    copied += name
                }
                if (!onPhone) archive.add(attachment.key, name, message.receivedAtMillis, content)
            }
            if (copied.isNotEmpty()) filesByMessage[id] = copied
        }

        val recentIds = api.searchMessageIds(policy.communicationsQuery)
        val communications = mutableListOf<Communication>()
        for (id in recentIds) {
            if (id in alreadySeen) continue
            val message = api.readMessage(id)
            if (!policy.matchesSender(message.from)) continue
            val files = filesByMessage[id].orEmpty()
            if (files.isEmpty() && !policy.wantsAlert(message.subject, message.text)) continue
            filesByMessage.remove(id)
            communications += Communication(
                id = id,
                policyId = policy.id,
                subject = message.subject.ifBlank { "(senza oggetto)" },
                receivedAtMillis = message.receivedAtMillis,
                text = message.text.take(MAX_TEXT),
                files = files,
            )
        }
        return PolicyResult(documentIds.size, communications, filesByMessage.values.flatten(), recentIds.toSet())
    }

    private fun driveFolder(policy: Policy): String {
        val path = policy.drivePath.joinToString("/") + if (policy.useExistingFolders) "|esistenti" else ""
        return archive.folderId(path)?.takeIf { api.folderAvailable(it) }
            ?: api.findOrCreatePath(policy.drivePath).also { archive.saveFolderId(path, it) }
    }

    private fun driveName(message: Message, attachment: Attachment): String {
        val date = Instant.ofEpochMilli(message.receivedAtMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        return "$date ${attachment.fileName}"
    }

    private companion object {
        const val MAX_TEXT = 10_000
    }
}

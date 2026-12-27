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
    /** Documenti già su Drive spostati nella nuova cartella. */
    val movedFiles: Int = 0,
) {
    val copiedFiles: Int get() = otherFiles.size + communications.sumOf { it.files.size }
}

/** Archivio dei documenti sul telefono. */
interface DocumentArchive {
    fun contains(key: String): Boolean
    fun add(key: String, name: String, receivedAtMillis: Long, content: ByteArray)

    /** Allegati di cui esiste già una copia. */
    fun keys(): Set<String>

    /** Destinazione e id dell'ultima cartella Drive usata: l'id vale anche se la cartella viene rinominata. */
    fun folder(): DriveFolder?
    fun saveFolder(folder: DriveFolder)
}

data class DriveFolder(val destination: String, val id: String)

/** Per una polizza: copia i nuovi allegati su Drive, poi legge le nuove comunicazioni. */
class PolicySync(private val api: GoogleApi, private val archive: DocumentArchive) {

    fun run(policy: Policy, alreadySeen: Set<String>): PolicyResult {
        require(Policy.terms(policy.sender).isNotEmpty()) { "Manca il mittente per la polizza ${policy.name}" }

        val movedFiles = moveToNewFolder(policy)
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
        return PolicyResult(documentIds.size, communications, filesByMessage.values.flatten(), recentIds.toSet(), movedFiles)
    }

    /** Se la destinazione è cambiata porta lì anche i documenti già copiati. */
    private fun moveToNewFolder(policy: Policy): Int {
        val previous = archive.folder() ?: return 0
        if (previous.destination == policy.destination) return 0
        val folder = resolveFolder(policy)
        val moved = archive.keys().count { api.moveCopy(it, folder) }
        // Si salva solo alla fine: uno spostamento interrotto riprende al controllo successivo.
        archive.saveFolder(DriveFolder(policy.destination, folder))
        return moved
    }

    private fun driveFolder(policy: Policy): String =
        archive.folder()?.takeIf { it.destination == policy.destination && api.folderAvailable(it.id) }?.id
            ?: resolveFolder(policy).also { archive.saveFolder(DriveFolder(policy.destination, it)) }

    private fun resolveFolder(policy: Policy): String {
        if (!policy.isDriveLink) return api.findOrCreatePath(policy.drivePath)
        val id = policy.driveLinkId
        check(id != null && api.folderAvailable(id)) {
            "la cartella Drive del link non è accessibile con questo account. Copia di nuovo il link dalla cartella."
        }
        return id
    }

    private fun driveName(message: Message, attachment: Attachment): String {
        val date = Instant.ofEpochMilli(message.receivedAtMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        return "$date ${attachment.fileName}"
    }

    private companion object {
        const val MAX_TEXT = 10_000
    }
}

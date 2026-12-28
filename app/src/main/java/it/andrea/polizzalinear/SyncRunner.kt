package it.andrea.polizzalinear

import android.app.PendingIntent
import android.content.Context
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Serve il consenso dell'utente: pendingIntent apre la schermata di Google. */
class ConsentRequiredException(val pendingIntent: PendingIntent) : Exception("Serve l'autorizzazione Google")

/** Salva i documenti sul telefono e legge i dati dai PDF. */
private class PhoneArchive(context: Context, private val store: Store, private val policyId: String) : DocumentArchive {
    private val files = LocalFiles(context, policyId)

    override fun contains(key: String) = store.hasDocument(policyId, key)

    override fun add(key: String, name: String, receivedAtMillis: Long, content: ByteArray) {
        files.saveDocument(name, content)
        val text = if (name.endsWith(".pdf", ignoreCase = true)) files.pdfText(content) else null
        store.addDocument(policyId, key, receivedAtMillis, PolicyReader.read(text.orEmpty()))
    }

    override fun keys() = store.documentKeys(policyId)

    override fun folder() = store.folder(policyId)

    override fun saveFolder(folder: DriveFolder) = store.saveFolder(policyId, folder)
}

object SyncRunner {
    // Evita doppioni se il controllo manuale e quello automatico partono insieme.
    private val mutex = Mutex()

    /** L'accesso a tutto il Drive si chiede solo se una polizza usa cartelle già esistenti. */
    private fun scopes(context: Context): List<Scope> {
        val drive = if (Store(context).policies.any { it.needsFullDrive }) "drive" else "drive.file"
        return listOf("gmail.readonly", drive).map { Scope("https://www.googleapis.com/auth/$it") }
    }

    /** Controlla tutte le polizze, manda gli avvisi e restituisce il riepilogo. */
    suspend fun run(context: Context): String = mutex.withLock {
        val appContext = context.applicationContext
        val store = Store(appContext)
        withContext(Dispatchers.IO) { reread(appContext, store) }
        val summary = mutableListOf<String>()
        for (policy in store.policies) {
            val archive = PhoneArchive(appContext, store, policy.id)
            val dataBefore = store.readData(policy.id)
            val result = withFreshToken(appContext) { token ->
                PolicySync(GoogleApi(token), archive).run(policy, store.seenMessages(policy.id))
            }
            store.saveResult(policy.id, result)
            Alerts.send(appContext, policy, result)
            summary += describe(policy, result)
            val renewed = policy.renewedWith(store.documentData(policy.id))
            if (renewed != null) {
                store.savePolicy(renewed)
                Alerts.renewed(appContext, renewed)
                summary += "Copertura aggiornata fino al ${renewed.endDate}."
            }
            val current = renewed ?: policy
            val data = store.readData(policy.id)
            if (data != dataBefore && data.newFor(current).isNotEmpty()) {
                Alerts.dataToConfirm(appContext, current)
                summary += "Dati letti dai PDF: apri la polizza per controllarli."
            }
        }
        summary.joinToString("\n").ifEmpty { "Nessuna polizza inserita." }
    }

    /** Dopo un aggiornamento dell'app rilegge i PDF già sul telefono. Vero se qualcosa è cambiato. */
    suspend fun rereadIfNeeded(context: Context): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) { reread(context.applicationContext, Store(context)) }
    }

    private fun reread(context: Context, store: Store): Boolean {
        val outdated = store.policies.filter { store.readerVersion(it.id) < PolicyReader.VERSION }
        for (policy in outdated) {
            val files = LocalFiles(context, policy.id)
            val before = store.readData(policy.id).values
            store.replaceDocumentData(policy.id, files.documents()
                .filter { it.extension.equals("pdf", ignoreCase = true) }
                .map { file ->
                    // I file si chiamano "2026-12-26 nome.pdf", con la data della mail.
                    val received = runCatching { LocalDate.parse(file.name.take(10)).toEpochDay() * 86_400_000L }.getOrDefault(0L)
                    received to PolicyReader.read(files.pdfText(file.readBytes()).orEmpty())
                })
            // Corregge solo i valori che la scheda aveva preso tali e quali dalla vecchia lettura.
            val after = store.readData(policy.id).values
            val shown = PolicyData(before).newFor(policy).keys
            val corrected = policy.with(after.filterKeys { it in before && it !in shown })
            val updated = corrected.renewedWith(store.documentData(policy.id)) ?: corrected
            if (updated != policy) store.savePolicy(updated)
        }
        return outdated.isNotEmpty()
    }

    private suspend fun <T> withFreshToken(context: Context, block: (String) -> T): T {
        val token = accessToken(context)
        return withContext(Dispatchers.IO) {
            try {
                block(token)
            } catch (e: HttpException) {
                if (e.code != 401) throw e
                // Token in cache scaduto: lo elimina e riprova una volta.
                GoogleAuthUtil.clearToken(context, token)
                block(accessToken(context))
            }
        }
    }

    private suspend fun accessToken(context: Context): String {
        val request = AuthorizationRequest.builder().setRequestedScopes(scopes(context)).build()
        val result = Identity.getAuthorizationClient(context).authorize(request).await()
        if (result.hasResolution()) {
            result.pendingIntent?.let { throw ConsentRequiredException(it) }
        }
        return result.accessToken ?: error("Google non ha restituito un token di accesso")
    }

    private fun describe(policy: Policy, result: PolicyResult): String {
        val parts = mutableListOf(
            when (result.copiedFiles) {
                0 -> "nessun nuovo documento"
                1 -> "1 nuovo documento"
                else -> "${result.copiedFiles} nuovi documenti"
            },
            when (result.communications.size) {
                0 -> "nessuna nuova comunicazione"
                1 -> "1 nuova comunicazione"
                else -> "${result.communications.size} nuove comunicazioni"
            },
        )
        if (result.movedFiles > 0) parts += "${result.movedFiles} documenti spostati nella nuova cartella"
        if (result.documentMails == 0) parts += "nessuna mail corrisponde al filtro documenti"
        return "${policy.name}: ${parts.joinToString(", ")}."
    }
}

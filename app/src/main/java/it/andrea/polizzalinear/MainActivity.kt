package it.andrea.polizzalinear

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate

/** Le polizze con i dati importanti, i documenti e le comunicazioni. */
class MainActivity : LockedActivity() {

    private lateinit var store: Store
    private lateinit var syncButton: Button
    private lateinit var updateButton: Button
    private lateinit var lockBox: CheckBox
    private lateinit var status: TextView
    private lateinit var policyList: LinearLayout
    private lateinit var details: LinearLayout

    private val consent = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == RESULT_OK) sync(afterConsent = true)
        else showOutcome("Autorizzazione annullata o rifiutata da Google. Se riappare, controlla il client OAuth su Google Cloud.")
    }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        buildLayout()
        lifecycleScope.launch { if (SyncRunner.rereadIfNeeded(this@MainActivity)) refreshLists() }
        if (store.autoSync) SyncWorker.setEnabled(this, true)
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= 33 && !Alerts.canNotify(this)) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        if (syncButton.isEnabled) status.text = store.lastOutcome
        refreshLists()
    }

    private fun buildLayout() = with(screen("Le mie polizze", back = false)) {
        policyList = column()

        panel("Mail e documenti") {
            status = note("").apply { setTextIsSelectable(true) }
            syncButton = button("Controlla ora", ButtonStyle.PRIMARY) { sync() }
            add(CheckBox(context).apply {
                text = "Controlla automaticamente ogni ${SyncWorker.HOURS} ore"
                textSize = 15f
                isChecked = store.autoSync
                setOnCheckedChangeListener { _, enabled ->
                    store.autoSync = enabled
                    SyncWorker.setEnabled(context, enabled)
                }
            }, bottomDp = 0)
        }

        details = column()

        panel("Widget di emergenza") {
            label("Un tocco dalla schermata Home per aprire 112 Where ARE U, che invia anche la posizione, o chiamare il 112.")
            if (!Emergency.isWhereAreUInstalled(context)) {
                button("Installa 112 Where ARE U") { Emergency.openWhereAreU(context) }
            }
            button("Aggiungi il widget", bottomDp = 0) {
                if (!EmergencyWidget.pin(context)) toast("Tieni premuta la schermata Home, scegli Widget e cerca Polizza Linear")
            }
        }

        panel("Protezione") {
            lockBox = add(CheckBox(context).apply {
                text = "Chiedi impronta o PIN all'apertura"
                textSize = 15f
                isChecked = store.lockEnabled
                setOnClickListener { changeLock(isChecked) }
            }, bottomDp = 4)
            note("Con il blocco attivo anche le notifiche nascondono i dettagli.", bottomDp = 0)
        }

        button("Aggiungi polizza") { startActivity(Intent(context, PolicyActivity::class.java)) }
        updateButton = button("Cerca aggiornamenti", ButtonStyle.PLAIN, bottomDp = 0) { checkUpdates() }
        note("Versione ${installedVersion()}", bottomDp = 0).gravity = Gravity.CENTER_HORIZONTAL
    }

    /** Attivare o togliere il blocco richiede sempre l'identificazione. */
    private fun changeLock(enabled: Boolean) {
        lockBox.isChecked = store.lockEnabled
        if (!AppLock.deviceSecure(this)) {
            if (enabled) toast("Imposta prima un blocco schermo nelle impostazioni del telefono") else saveLock(false)
            return
        }
        authenticate { success -> if (success) saveLock(enabled) }
    }

    private fun saveLock(enabled: Boolean) {
        AppLock.unlock()
        store.lockEnabled = enabled
        lockBox.isChecked = enabled
    }

    private fun installedVersion(): String = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()

    private fun checkUpdates() {
        updateButton.isEnabled = false
        lifecycleScope.launch {
            try {
                val update = withContext(Dispatchers.IO) { Updates.find(installedVersion()) }
                if (update == null) toast("Hai già l'ultima versione") else proposeUpdate(update)
            } catch (e: IOException) {
                toast("Controllo non riuscito: ${e.message}")
            } finally {
                updateButton.isEnabled = true
            }
        }
    }

    private fun proposeUpdate(update: AppUpdate) {
        AlertDialog.Builder(this)
            .setTitle("Versione ${update.version} disponibile")
            .setMessage("Si scarica dal browser. Poi apri il file e conferma: i dati nell'app restano.")
            .setPositiveButton("Scarica") { _, _ ->
                startOrExplain(Intent(Intent.ACTION_VIEW, Uri.parse(update.apkUrl)), "Nessun browser disponibile")
            }
            .setNegativeButton("Non ora", null)
            .show()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun refreshLists() {
        val policies = store.policies
        policyList.removeAllViews()
        policies.forEach { policyList.showPolicy(it) }

        details.removeAllViews()
        for (policy in policies) {
            details.showDocuments(policy, if (policies.size > 1) "Documenti ${policy.name}" else "Documenti")
        }
        details.showCommunications(policies)
    }

    private fun LinearLayout.showPolicy(policy: Policy) {
        val edit = { open(PolicyActivity::class.java, policy) }
        panel(color = Palette.brand, onClick = edit) {
            label(listOf(policy.name, policy.company).filter { it.isNotBlank() }.joinToString(" · "),
                size = 14f, color = Palette.onBrandMuted, bottomDp = 2)
            if (policy.vehicle.isNotBlank()) label(policy.vehicle, size = 24f, bold = true, color = Color.WHITE)
            if (policy.plate.isNotBlank()) plate(policy.plate)
            policy.expiry(LocalDate.now())?.let { expiry ->
                when {
                    expiry.expired -> chip(expiry.text, Palette.dangerSoft, Palette.danger)
                    expiry.soon -> chip(expiry.text, Palette.amber, Palette.ink)
                    else -> chip(expiry.text, Palette.brandSoft, Palette.brand)
                }
            }
            data("Numero polizza", policy.number, onBrand = true)
            pair({ data("Scadenza", policy.endDate, onBrand = true) }, {
                data("Premio", policy.premium.let { if (it.isBlank() || '€' in it) it else "$it €" }, onBrand = true)
            })
            if (policy.holder.isNotBlank()) data("Intestatario", policy.holder, onBrand = true)
            label("Vedi e modifica i dati", size = 14f, bold = true, color = Palette.onBrandMuted, bottomDp = 0)
        }

        if (store.readData(policy.id).newFor(policy).isNotEmpty()) {
            panel("Dati letti dai PDF", Palette.amberSoft, onClick = edit) {
                label("Controllali e inseriscili nella scheda con un tocco.", bottomDp = 0)
            }
        } else if (policy.missingData.isNotEmpty()) {
            panel("Completa la scheda", Palette.amberSoft, onClick = edit) {
                label("Mancano: ${policy.missingData.joinToString(", ")}. Servono per aprire un sinistro.", bottomDp = 0)
            }
        }

        button("Ho avuto un incidente", ButtonStyle.DANGER, R.drawable.ic_attenzione) {
            open(ClaimActivity::class.java, policy)
        }
        if (policy.phone.isNotBlank()) {
            button("Soccorso stradale ${policy.phone}", icon = R.drawable.ic_telefono) { dial(policy.phone) }
        }
    }

    private fun LinearLayout.showDocuments(policy: Policy, title: String) {
        val documents = LocalFiles(context, policy.id).documents()
        if (documents.isEmpty()) return
        sectionTitle(title)
        val rest = column()
        fun show(files: List<File>) {
            rest.removeAllViews()
            files.forEach { rest.documentCard(policy.id, it) }
        }
        show(documents.take(SHORT_LIST))
        if (documents.size > SHORT_LIST) {
            lateinit var more: Button
            more = button("Mostra tutti (${documents.size})", ButtonStyle.PLAIN) {
                show(documents)
                more.visibility = View.GONE
            }
        }
        store.folder(policy.id)?.let { folder ->
            button("Apri la cartella su Drive", icon = R.drawable.ic_cartella) {
                val link = Uri.parse("https://drive.google.com/drive/folders/${folder.id}")
                startOrExplain(Intent(Intent.ACTION_VIEW, link), "Nessuna app può aprire Drive")
            }
        }
    }

    private fun LinearLayout.showCommunications(policies: List<Policy>) {
        sectionTitle("Comunicazioni")
        val messages = store.communications
        if (messages.isEmpty()) {
            note("Qui trovi le mail della compagnia, con scadenze e importi in evidenza.")
            return
        }
        val list = column()
        fun show(items: List<Communication>) {
            list.removeAllViews()
            for (message in items) {
                val policyName = policies.find { it.id == message.policyId }?.name?.takeIf { policies.size > 1 }
                list.panel(bottomDp = 8, onClick = {
                    startActivity(Intent(context, MessageActivity::class.java).putExtra(MessageActivity.EXTRA_ID, message.id))
                }) {
                    note(listOfNotNull(formatDate(message.receivedAtMillis), policyName).joinToString(" · "), bottomDp = 2)
                    label(message.subject, size = 17f, bold = true, bottomDp = 4)
                    MailText.highlights(message.text).firstOrNull()?.let { label(emphasized(it), size = 15f, bottomDp = 4) }
                    if (message.files.isNotEmpty()) {
                        val count = if (message.files.size == 1) "1 documento" else "${message.files.size} documenti"
                        chip("$count su Drive", Palette.brandSoft, Palette.brand, bottomDp = 0)
                    }
                }
            }
        }
        show(messages.take(SHORT_LIST))
        if (messages.size > SHORT_LIST) {
            lateinit var more: Button
            more = button("Mostra tutte (${messages.size})", ButtonStyle.PLAIN) {
                show(messages)
                more.visibility = View.GONE
            }
        }
    }

    private fun open(screen: Class<*>, policy: Policy) =
        startActivity(Intent(this, screen).putExtra(PolicyActivity.EXTRA_ID, policy.id))

    private fun sync(afterConsent: Boolean = false) {
        syncButton.isEnabled = false
        syncButton.alpha = 0.5f
        status.text = "Controllo in corso…"
        lifecycleScope.launch {
            try {
                showOutcome(SyncRunner.run(this@MainActivity))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ConsentRequiredException) {
                if (afterConsent) {
                    showOutcome("Servono entrambi i permessi (Gmail e Drive): riprova e selezionali tutti e due.")
                } else {
                    consent.launch(IntentSenderRequest.Builder(e.pendingIntent.intentSender).build())
                }
            } catch (e: Exception) {
                showOutcome("Errore: ${e.message}")
            }
        }
    }

    private fun showOutcome(text: String) {
        store.lastOutcome = text
        status.text = text
        syncButton.isEnabled = true
        syncButton.alpha = 1f
        refreshLists()
    }

    private companion object {
        const val SHORT_LIST = 3
    }
}

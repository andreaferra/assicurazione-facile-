package it.andrea.polizzalinear

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** Elenco di polizze e comunicazioni. */
class MainActivity : ComponentActivity() {

    private lateinit var store: Store
    private lateinit var syncButton: Button
    private lateinit var updateButton: Button
    private lateinit var status: TextView
    private lateinit var policyList: LinearLayout
    private lateinit var messageList: LinearLayout

    private val consent = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == RESULT_OK) sync(afterConsent = true)
        else showOutcome("Autorizzazione annullata o rifiutata da Google. Controlla la configurazione OAuth nel README.")
    }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        buildLayout()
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

    private fun buildLayout() = with(scrollingColumn()) {
        label("Le mie polizze", size = 24f, bold = true)
        policyList = add(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }, bottomDp = 0)
        button("Aggiungi polizza") { startActivity(Intent(context, PolicyActivity::class.java)) }

        syncButton = button("Controlla ora") { sync() }
        add(CheckBox(context).apply {
            text = "Controlla automaticamente ogni ${SyncWorker.HOURS} ore"
            isChecked = store.autoSync
            setOnCheckedChangeListener { _, enabled ->
                store.autoSync = enabled
                SyncWorker.setEnabled(context, enabled)
            }
        })
        status = label("", size = 14f).apply { setTextIsSelectable(true) }

        label("Comunicazioni", size = 24f, bold = true)
        messageList = add(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL })

        label("Versione ${installedVersion()}", size = 14f, bottomDp = 0)
        updateButton = button("Cerca aggiornamenti") { checkUpdates() }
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
        for (policy in policies) {
            val details = listOf(
                policy.company,
                policy.number.withLabel("N. "),
                policy.plate.withLabel("Targa "),
                policy.endDate.withLabel("Scade il "),
            ).filter { it.isNotEmpty() }.joinToString("\n")
            policyList.card(policy.name, details.ifEmpty { "Tocca per completare i dati" }) {
                startActivity(Intent(this, PolicyActivity::class.java).putExtra(PolicyActivity.EXTRA_ID, policy.id))
            }
            policyList.button("Sinistro ${policy.name}") {
                startActivity(Intent(this, ClaimActivity::class.java).putExtra(PolicyActivity.EXTRA_ID, policy.id))
            }
        }

        val messages = store.communications
        messageList.removeAllViews()
        if (messages.isEmpty()) messageList.label("Nessuna comunicazione letta finora.")
        for (message in messages) {
            val policyName = policies.find { it.id == message.policyId }?.name
            val files = if (message.files.isEmpty()) null else "${message.files.size} allegati su Drive"
            val details = listOfNotNull(formatDate(message.receivedAtMillis), policyName, files).joinToString(" · ")
            messageList.card(message.subject, details) {
                startActivity(Intent(this, MessageActivity::class.java).putExtra(MessageActivity.EXTRA_ID, message.id))
            }
        }
    }

    private fun String.withLabel(prefix: String) = if (isEmpty()) "" else prefix + this

    private fun sync(afterConsent: Boolean = false) {
        syncButton.isEnabled = false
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
        refreshLists()
    }
}

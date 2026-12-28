package it.andrea.polizzalinear

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.widget.doAfterTextChanged
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Tutto quello che serve in caso di incidente: numeri, dati, documenti, foto e denuncia. */
class ClaimActivity : LockedActivity() {

    private lateinit var store: Store
    private lateinit var policy: Policy
    private lateinit var files: LocalFiles
    private lateinit var photoList: LinearLayout
    private lateinit var missing: TextView
    private val fields = mutableMapOf<ClaimField, EditText>()

    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { showPhotos() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        val id = intent.getStringExtra(PolicyActivity.EXTRA_ID)
        val found = store.policies.find { it.id == id }
        if (found == null) {
            finish()
            return
        }
        policy = found
        files = LocalFiles(this, policy.id)
        buildLayout()
        showPhotos()
        updateMissing()
    }

    override fun onPause() {
        if (fields.isNotEmpty()) store.saveClaim(policy.id, currentClaim())
        super.onPause()
    }

    private fun buildLayout() = with(screen("Sinistro")) {
        button("Emergenza: chiama il 112", ButtonStyle.DANGER, R.drawable.ic_telefono) { dial("112") }
        button("Chiama con Where ARE U\nInvia anche la posizione", ButtonStyle.DANGER, R.drawable.ic_posizione) {
            Emergency.openWhereAreU(context)
        }
        panel("Chiama la compagnia") {
            callButton("Soccorso stradale", policy.phone)
            callButton("Denuncia sinistri", policy.claimsPhone)
            callButton("Soccorso dall'estero", policy.abroadPhone)
        }

        panel("Cosa fare", Palette.amberSoft) {
            STEPS.forEachIndexed { index, step -> label("${index + 1}.  $step", bottomDp = 8) }
        }

        panel("I tuoi dati") {
            if (policy.plate.isNotBlank()) plate(policy.plate)
            val rows = listOf(
                "Numero polizza" to policy.number, "Compagnia" to policy.company, "Veicolo" to policy.vehicle,
                "Scadenza" to policy.endDate, "Intestatario" to policy.holder, "Codice fiscale" to policy.taxCode,
                "Indirizzo" to policy.address, "Telefono" to policy.holderPhone, "Patente" to policy.licence,
            ).filter { it.second.isNotBlank() }
            rows.forEach { (name, value) -> data(name, value, copy = true) }
            note("Tocca un dato per copiarlo.")
            button("Copia tutto") {
                val text = (listOf("Targa" to policy.plate) + rows).joinToString("\n") { "${it.first}: ${it.second}" }
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Polizza", text))
            }
        }

        sectionTitle("Documenti")
        val documents = files.documents()
        if (documents.isEmpty()) note("Nessun documento ancora scaricato: tocca \"Controlla ora\" nella schermata iniziale.")
        documents.forEach { documentCard(policy.id, it) }

        sectionTitle("Scheda dell'incidente")
        note("Si salva da sola. I campi con * servono per la denuncia.")
        val claim = store.claim(policy.id)
        for ((section, sectionFields) in ClaimField.entries.groupBy { it.section }) {
            panel(section) {
                if (ClaimField.DATE in sectionFields) button("Usa data e ora di adesso") { useNow() }
                for (field in sectionFields) {
                    val name = field.label + if (field.needed) " *" else ""
                    val input = field(name, claim[field], field.hint, inputType(field))
                    input.doAfterTextChanged { updateMissing() }
                    fields[field] = input
                }
            }
        }

        panel("Foto") {
            note("Veicoli prima di spostarli, danni, targhe e modulo CAI firmato.")
            photoList = column()
            button("Scatta foto") { takePhoto() }
        }

        panel("Denuncia") {
            missing = label("")
            button("Prepara email di denuncia", ButtonStyle.PRIMARY, R.drawable.ic_mail) { prepareEmail() }
            note("L'email si apre nella tua app di posta: la controlli e la invii tu.", bottomDp = 0)
        }
        button("Inizia un nuovo sinistro", ButtonStyle.PLAIN) { confirmReset() }
    }

    private fun LinearLayout.callButton(name: String, number: String) {
        if (number.isNotBlank()) button("$name\n$number", icon = R.drawable.ic_telefono) { dial(number) }
    }

    private fun inputType(field: ClaimField): Int = when (field) {
        ClaimField.DATE -> InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_DATE
        ClaimField.TIME -> InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME
        ClaimField.OTHER_PHONE, ClaimField.DRIVER_PHONE -> InputType.TYPE_CLASS_PHONE
        ClaimField.OTHER_PLATE -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }

    private fun useNow() {
        val now = LocalDateTime.now()
        fields[ClaimField.DATE]?.setText(now.format(dateFormat))
        fields[ClaimField.TIME]?.setText(now.format(DateTimeFormatter.ofPattern("HH:mm")))
    }

    private fun currentClaim() =
        Claim(fields.mapValues { it.value.text.toString().trim() }.filterValues { it.isNotEmpty() })

    private fun updateMissing() {
        val items = currentClaim().missing(policy)
        missing.text = if (items.isEmpty()) "Dati principali completi." else "Mancano: ${items.joinToString(", ")}."
    }

    private fun takePhoto() {
        try {
            camera.launch(files.uri(files.newPhoto()))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Nessuna app fotocamera disponibile", Toast.LENGTH_LONG).show()
        }
    }

    private fun showPhotos() {
        photoList.removeAllViews()
        files.photos().forEachIndexed { index, photo ->
            photoList.button("Foto ${index + 1}") { LocalFiles.open(this, policy.id, photo) }
        }
    }

    private fun prepareEmail() {
        val photos = ArrayList(files.photos().map { files.uri(it) })
        val email = if (photos.isEmpty()) {
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE)
                .setType("image/jpeg")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, photos)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (policy.claimsEmail.isNotBlank()) email.putExtra(Intent.EXTRA_EMAIL, arrayOf(policy.claimsEmail))
        val references = listOf(policy.plate, policy.number).filter { it.isNotBlank() }.joinToString(" - ")
        email.putExtra(Intent.EXTRA_SUBJECT, "Denuncia sinistro $references".trim())
        email.putExtra(Intent.EXTRA_TEXT, currentClaim().summary(policy))
        startOrExplain(
            if (photos.isEmpty()) email else Intent.createChooser(email, "Invia la denuncia con"),
            "Nessuna app di posta disponibile",
        )
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle("Iniziare un nuovo sinistro?")
            .setMessage("I dati e le foto del sinistro attuale vengono cancellati dall'app. La polizza resta.")
            .setPositiveButton("Cancella e inizia") { _, _ ->
                fields.values.forEach { it.setText("") }
                files.deletePhotos()
                store.saveClaim(policy.id, Claim())
                showPhotos()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private companion object {
        val STEPS = listOf(
            "Metti in sicurezza le persone. Se ci sono feriti chiama il 112.",
            "Fotografa la scena prima di spostare i veicoli.",
            "Compila il modulo CAI con l'altro conducente, firmatelo e fotografalo.",
            "Annota nome e telefono dei testimoni.",
            "Se l'auto non può ripartire chiama prima il soccorso della compagnia.",
            "Denuncia il sinistro subito, al massimo entro 3 giorni.",
            "Per furto o rapina fai anche denuncia alle autorità e tienine una copia.",
        )
    }
}

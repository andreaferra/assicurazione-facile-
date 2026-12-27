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
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.widget.doAfterTextChanged
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Tutto quello che serve in caso di incidente: numeri, dati, documenti, foto e denuncia. */
class ClaimActivity : ComponentActivity() {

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

    private fun buildLayout() = with(scrollingColumn()) {
        label("Sinistro · ${policy.name}", size = 24f, bold = true)

        button("Emergenza: chiama il 112") { dial("112") }
        callButton("Soccorso stradale", policy.phone)
        callButton("Soccorso dall'estero", policy.abroadPhone)
        callButton("Denuncia sinistri", policy.claimsPhone)

        label("Cosa fare", size = 18f, bold = true, bottomDp = 4)
        label(STEPS)

        label("Dati da dare", size = 18f, bold = true, bottomDp = 4)
        val data = listOf(
            "Compagnia" to policy.company, "Polizza" to policy.number, "Targa" to policy.plate,
            "Veicolo" to policy.vehicle, "Decorrenza" to policy.startDate, "Scadenza" to policy.endDate,
            "Intestatario" to policy.holder, "Codice fiscale" to policy.taxCode, "Indirizzo" to policy.address,
            "Telefono" to policy.holderPhone, "Patente" to policy.licence,
        ).filter { it.second.isNotBlank() }.joinToString("\n") { "${it.first}: ${it.second}" }
        label(data).setTextIsSelectable(true)
        button("Copia i dati") {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Polizza", data))
        }

        label("Documenti", size = 18f, bold = true, bottomDp = 4)
        val documents = files.documents()
        if (documents.isEmpty()) label("Nessun documento ancora scaricato: tocca \"Controlla ora\" nella schermata iniziale.")
        documents.forEach { file -> button(file.name) { LocalFiles.open(context, policy.id, file) } }

        val claim = store.claim(policy.id)
        var section = ""
        for (field in ClaimField.entries) {
            if (field.section != section) {
                section = field.section
                label(section, size = 18f, bold = true)
                if (field == ClaimField.DATE) button("Usa data e ora di adesso") { useNow() }
            }
            val input = field(field.label + if (field.needed) " *" else "", claim[field], field.hint, inputType(field))
            input.doAfterTextChanged { updateMissing() }
            fields[field] = input
        }

        label("Foto", size = 18f, bold = true, bottomDp = 4)
        label("Veicoli prima di spostarli, danni, targhe e modulo CAI firmato.", size = 14f)
        photoList = add(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }, bottomDp = 0)
        button("Scatta foto") { takePhoto() }

        label("Denuncia", size = 18f, bold = true, bottomDp = 4)
        missing = label("", size = 14f)
        button("Prepara email di denuncia") { prepareEmail() }
        label("L'email si apre nella tua app di posta: la controlli e la invii tu.", size = 14f)
        button("Inizia un nuovo sinistro") { confirmReset() }
    }

    private fun LinearLayout.callButton(name: String, number: String) {
        if (number.isNotBlank()) button("$name: $number") { dial(number) }
    }

    private fun dial(number: String) =
        startOrExplain(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)), "Chiama il numero $number")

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
        const val STEPS = "1. Metti in sicurezza le persone. Se ci sono feriti chiama il 112.\n" +
            "2. Fotografa la scena prima di spostare i veicoli.\n" +
            "3. Compila il modulo CAI con l'altro conducente, firmatelo e fotografalo.\n" +
            "4. Annota nome e telefono dei testimoni.\n" +
            "5. Se l'auto non può ripartire chiama prima il soccorso della compagnia.\n" +
            "6. Denuncia il sinistro subito, al massimo entro 3 giorni.\n" +
            "7. Per furto o rapina fai anche denuncia alle autorità e tienine una copia."
    }
}

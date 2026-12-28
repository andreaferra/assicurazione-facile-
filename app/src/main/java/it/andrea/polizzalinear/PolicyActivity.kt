package it.andrea.polizzalinear

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.UUID

/** Scheda della polizza: dati, filtri di ricerca e avvisi. */
class PolicyActivity : LockedActivity() {

    private lateinit var store: Store
    private lateinit var policyId: String

    private lateinit var name: EditText
    private lateinit var company: EditText
    private lateinit var number: EditText
    private lateinit var plate: EditText
    private lateinit var vehicle: EditText
    private lateinit var holder: EditText
    private lateinit var startDate: EditText
    private lateinit var endDate: EditText
    private lateinit var premium: EditText
    private lateinit var phone: EditText
    private lateinit var notes: EditText
    private lateinit var sender: EditText
    private lateinit var subject: EditText
    private lateinit var onlyWithIdentifiers: CheckBox
    private lateinit var alertWords: EditText
    private lateinit var folderName: EditText
    private lateinit var preview: TextView
    private lateinit var taxCode: EditText
    private lateinit var address: EditText
    private lateinit var holderPhone: EditText
    private lateinit var licence: EditText
    private lateinit var claimsPhone: EditText
    private lateinit var claimsEmail: EditText
    private lateinit var abroadPhone: EditText
    private lateinit var useExistingFolders: CheckBox
    private lateinit var pathPreview: TextView
    private var isNew = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        val requestedId = intent.getStringExtra(EXTRA_ID)
        val existing = store.policies.find { it.id == requestedId }
        val policy = existing ?: Policy(id = savedInstanceState?.getString(EXTRA_ID) ?: UUID.randomUUID().toString())
        policyId = policy.id
        isNew = existing == null
        buildForm(policy)
        updatePreview()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_ID, policyId)
    }

    private fun buildForm(policy: Policy) {
        val capitals = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        val words = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        val date = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_DATE
        val multiline = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES

        with(screen(if (isNew) "Nuova polizza" else "Dati della polizza") { button("Salva", ButtonStyle.PRIMARY, bottomDp = 0) { save() } }) {
            showReadData(policy)

            panel("Polizza") {
                name = field("Nome", policy.name, "es. Auto di famiglia")
                company = field("Compagnia", policy.company, type = words)
                number = field("Numero polizza", policy.number, type = capitals)
                pair(
                    { startDate = field("Decorrenza", policy.startDate, "gg/mm/aaaa", date) },
                    { endDate = field("Scadenza", policy.endDate, "gg/mm/aaaa", date) },
                )
                premium = field("Premio (€)", policy.premium, type = InputType.TYPE_CLASS_TEXT)
            }
            panel("Veicolo") {
                plate = field("Targa", policy.plate, "AB123CD", capitals)
                vehicle = field("Veicolo", policy.vehicle, "Marca e modello", words)
            }
            panel("Intestatario") {
                holder = field("Intestatario", policy.holder, "Nome e cognome", words)
                taxCode = field("Codice fiscale", policy.taxCode, type = capitals)
                address = field("Indirizzo", policy.address, type = words)
                holderPhone = field("Telefono intestatario", policy.holderPhone, type = InputType.TYPE_CLASS_PHONE)
                licence = field("Patente (numero e scadenza)", policy.licence, type = capitals)
            }
            panel("Contatti per il sinistro") {
                phone = field("Soccorso stradale", policy.phone, type = InputType.TYPE_CLASS_PHONE)
                abroadPhone = field("Soccorso dall'estero", policy.abroadPhone, type = InputType.TYPE_CLASS_PHONE)
                claimsPhone = field("Denuncia sinistri", policy.claimsPhone, type = InputType.TYPE_CLASS_PHONE)
                claimsEmail = field("Email sinistri", policy.claimsEmail,
                    type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            }
            panel("Cartella su Drive") {
                note("Incolla il link della cartella oppure scrivi un percorso.")
                folderName = field("Link o percorso", policy.folderName, "Documenti/Assicurazioni/Auto")
                useExistingFolders = add(CheckBox(context).apply {
                    text = "Usa le cartelle che ho già su Drive"
                    isChecked = policy.useExistingFolders
                    setOnCheckedChangeListener { _, _ -> updatePreview() }
                })
                pathPreview = note("", bottomDp = 0)
            }
            panel("Ricerca nelle mail") {
                note("Per indicare più valori separali con una virgola.")
                sender = field("Mittente (dominio o indirizzo)", policy.sender, "linear.it",
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
                subject = field("L'oggetto contiene", policy.subject, "vuoto = qualsiasi oggetto")
                onlyWithIdentifiers = add(CheckBox(context).apply {
                    text = "Solo mail che citano numero polizza o targa"
                    isChecked = policy.onlyWithIdentifiers
                    setOnCheckedChangeListener { _, _ -> updatePreview() }
                })
                preview = note("").apply { setTextIsSelectable(true) }
                alertWords = field("Avvisami solo se la mail contiene", policy.alertWords, "vuoto = ogni comunicazione")
            }
            panel("Note") { notes = field("Note", policy.notes, type = multiline) }
            if (!isNew) button("Elimina polizza", ButtonStyle.PLAIN) { confirmDelete() }
        }
        listOf(sender, subject, number, plate, name, company, folderName).forEach { it.doAfterTextChanged { updatePreview() } }
    }

    /** Valori trovati nei PDF: entrano nei campi solo su richiesta e si salvano con "Salva". */
    private fun LinearLayout.showReadData(policy: Policy) {
        val data = store.readData(policy.id).newFor(policy)
        if (data.isEmpty()) return
        panel("Letti dai PDF, da controllare", Palette.amberSoft) {
            data.forEach { (name, value) -> data(name, value) }
            button("Inserisci nei campi", ButtonStyle.PRIMARY) {
                val targets = mapOf(
                    PolicyData.NUMBER to number, PolicyData.PLATE to plate, PolicyData.VEHICLE to vehicle,
                    PolicyData.HOLDER to holder, PolicyData.TAX_CODE to taxCode, PolicyData.START to startDate,
                    PolicyData.END to endDate, PolicyData.PREMIUM to premium,
                PolicyData.ADDRESS to address,
                )
                data.forEach { (key, value) -> targets[key]?.setText(value) }
                Toast.makeText(context, "Controlla i campi e tocca Salva", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun currentPolicy() = Policy(
        id = policyId,
        name = name.value(),
        company = company.value(),
        number = number.value(),
        plate = plate.value().uppercase().replace(" ", ""),
        vehicle = vehicle.value(),
        holder = holder.value(),
        startDate = startDate.value(),
        endDate = endDate.value(),
        premium = premium.value(),
        phone = phone.value(),
        notes = notes.value(),
        sender = sender.value(),
        subject = subject.value(),
        onlyWithIdentifiers = onlyWithIdentifiers.isChecked,
        alertWords = alertWords.value(),
        folderName = folderName.value(),
        taxCode = taxCode.value().uppercase(),
        address = address.value(),
        holderPhone = holderPhone.value(),
        licence = licence.value(),
        claimsPhone = claimsPhone.value(),
        claimsEmail = claimsEmail.value(),
        abroadPhone = abroadPhone.value(),
        useExistingFolders = useExistingFolders.isChecked,
    )

    private fun EditText.value() = text.toString().trim()

    private fun updatePreview() {
        val policy = currentPolicy()
        preview.text = "Ricerca Gmail per i documenti:\n${policy.documentsQuery}"
        useExistingFolders.visibility = if (policy.isDriveLink) View.GONE else View.VISIBLE
        val fullAccess = "Al prossimo controllo Google chiederà l'accesso a tutto il tuo Drive: serve per usare una cartella " +
            "che non ha creato l'app."
        pathPreview.text = when {
            policy.isDriveLink && policy.driveLinkId == null ->
                "Questo link non porta a una cartella. Su Drive apri la cartella e copia il suo link."
            policy.isDriveLink -> "I documenti vanno nella cartella del link, anche quelli già copiati.\n\n$fullAccess"
            else -> "I documenti vanno in:\nIl mio Drive/${policy.drivePath.joinToString("/")}\n" +
                "Se cambi cartella, si spostano anche quelli già copiati.\n\n" +
                if (policy.useExistingFolders) fullAccess
                else "L'app vede solo le cartelle create da lei: se ne hai già una con lo stesso nome, ne crea un'altra."
        }
    }

    private fun save() {
        val policy = currentPolicy()
        val problem = when {
            policy.name.isEmpty() -> name to "Inserisci un nome"
            !isDate(policy.startDate) -> startDate to "Usa il formato gg/mm/aaaa"
            !isDate(policy.endDate) -> endDate to "Usa il formato gg/mm/aaaa"
            // Senza mittente l'app leggerebbe tutta la posta.
            Policy.terms(policy.sender).isEmpty() -> sender to "Il mittente è obbligatorio"
            policy.onlyWithIdentifiers && Policy.terms("${policy.number},${policy.plate}").isEmpty() ->
                number to "Inserisci numero polizza o targa, oppure togli la spunta dal filtro"
            policy.isDriveLink && policy.driveLinkId == null -> folderName to "Serve il link di una cartella"
            else -> null
        }
        if (problem != null) {
            problem.first.error = problem.second
            problem.first.requestFocus()
            return
        }
        val duplicate = store.policies.find { it.id != policy.id && it.isSamePolicyAs(policy) }
        if (duplicate == null) saveAndClose(policy) else askAboutDuplicate(policy, duplicate)
    }

    private fun saveAndClose(policy: Policy) {
        store.savePolicy(if (isNew) policy.withKnownContacts() else policy)
        finish()
    }

    private fun askAboutDuplicate(policy: Policy, duplicate: Policy) {
        AlertDialog.Builder(this)
            .setTitle("Hai già questa polizza")
            .setMessage("La scheda \"${duplicate.name}\" ha lo stesso numero, ${duplicate.number}.")
            .setPositiveButton("Apri quella scheda") { _, _ ->
                startActivity(Intent(this, PolicyActivity::class.java).putExtra(EXTRA_ID, duplicate.id))
                finish()
            }
            .setNeutralButton("Salva comunque") { _, _ -> saveAndClose(policy) }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun isDate(value: String): Boolean = value.isEmpty() || try {
        LocalDate.parse(value, dateFormat)
        true
    } catch (e: DateTimeParseException) {
        false
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setTitle("Eliminare la polizza?")
            .setMessage("Si cancellano dall'app dati, documenti, comunicazioni e sinistro. Mail e file su Drive restano.")
            .setPositiveButton("Elimina") { _, _ ->
                store.deletePolicy(policyId)
                LocalFiles(this, policyId).deleteAll()
                finish()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    companion object {
        const val EXTRA_ID = "policyId"
    }
}

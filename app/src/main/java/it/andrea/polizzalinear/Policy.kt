package it.andrea.polizzalinear

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/** Dati della polizza e filtri usati per cercarne le mail. */
data class Policy(
    val id: String,
    val name: String = "",
    val company: String = "",
    val number: String = "",
    val plate: String = "",
    val vehicle: String = "",
    val holder: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val premium: String = "",
    val phone: String = "",
    val notes: String = "",
    val sender: String = "",
    val subject: String = "",
    val onlyWithIdentifiers: Boolean = false,
    val alertWords: String = "",
    val folderName: String = "",
    val taxCode: String = "",
    val address: String = "",
    val holderPhone: String = "",
    val licence: String = "",
    val claimsPhone: String = "",
    val claimsEmail: String = "",
    val abroadPhone: String = "",
    val useExistingFolders: Boolean = false,
) {
    /** Documenti da copiare su Drive. */
    val documentsQuery: String
        get() = listOf(
            anyOf(sender, "from:"),
            anyOf(subject, "subject:"),
            if (onlyWithIdentifiers) anyOf("$number,$plate", "") else "",
            "has:attachment",
        ).filter { it.isNotEmpty() }.joinToString(" ")

    /** Tutte le mail recenti del mittente, qualunque sia l'oggetto. */
    val communicationsQuery: String
        get() = "${anyOf(sender, "from:")} newer_than:30d"

    /** Id della cartella, se al posto del percorso c'è il link copiato da Drive. */
    val driveLinkId: String?
        get() = if (!isDriveLink) null else Regex("(?:/folders/|[?&]id=)([A-Za-z0-9_-]{10,})").find(folderName)?.groupValues?.get(1)

    val isDriveLink: Boolean
        get() = "://" in folderName || folderName.contains("drive.google.com", ignoreCase = true)

    /** Una cartella non creata dall'app si raggiunge solo con l'accesso a tutto il Drive. */
    val needsFullDrive: Boolean
        get() = useExistingFolders || isDriveLink

    /** Cambia quando l'utente sceglie un'altra destinazione. */
    val destination: String
        get() = driveLinkId?.let { "id:$it" }
            ?: (drivePath.joinToString("/") + if (useExistingFolders) "|esistenti" else "")

    fun expiry(today: LocalDate): Expiry? = try {
        Expiry(ChronoUnit.DAYS.between(today, LocalDate.parse(endDate, DateTimeFormatter.ofPattern("dd/MM/yyyy"))))
    } catch (e: DateTimeParseException) {
        null
    }

    /** Stesso numero di polizza, senza badare a spazi e maiuscole. */
    fun isSamePolicyAs(other: Policy): Boolean {
        fun normalized(value: String) = value.filter { it.isLetterOrDigit() }.uppercase()
        return normalized(number).isNotEmpty() && normalized(number) == normalized(other.number)
    }

    /** Dati indispensabili ancora da compilare. */
    val missingData: List<String>
        get() = listOf("numero polizza" to number, "targa" to plate, "scadenza" to endDate, "intestatario" to holder)
            .filter { it.second.isBlank() }.map { it.first }

    /** Cartelle su Drive, dalla più esterna: "Documenti/Auto" diventa [Documenti, Auto]. */
    val drivePath: List<String>
        get() = folderName.split('/').map { it.trim() }.filter { it.isNotEmpty() }
            .let { if (it.firstOrNull().equals("Il mio Drive", ignoreCase = true)) it.drop(1) else it }
            .ifEmpty { listOf("Polizza ${name.ifBlank { company }}".trim()) }

    /** Il filtro from: di Gmail è largo: qui si verifica l'indirizzo vero del mittente. */
    fun matchesSender(fromHeader: String): Boolean {
        val address = fromHeader.substringAfterLast('<').substringBefore('>').trim().lowercase()
        val domain = address.substringAfterLast('@')
        return terms(sender).any { raw ->
            val term = raw.lowercase().removePrefix("@")
            when {
                '@' in term -> address == term
                '.' in term -> domain == term || domain.endsWith(".$term")
                else -> term in fromHeader.lowercase()
            }
        }
    }

    fun wantsAlert(subject: String, text: String): Boolean {
        val words = terms(alertWords)
        return words.isEmpty() || words.any { subject.contains(it, true) || text.contains(it, true) }
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("company", company).put("number", number)
        .put("plate", plate).put("vehicle", vehicle).put("holder", holder)
        .put("startDate", startDate).put("endDate", endDate).put("premium", premium)
        .put("phone", phone).put("notes", notes).put("sender", sender).put("subject", subject)
        .put("onlyWithIdentifiers", onlyWithIdentifiers).put("alertWords", alertWords)
        .put("folderName", folderName).put("taxCode", taxCode).put("address", address)
        .put("holderPhone", holderPhone).put("licence", licence).put("claimsPhone", claimsPhone)
        .put("claimsEmail", claimsEmail).put("abroadPhone", abroadPhone)
        .put("useExistingFolders", useExistingFolders)

    /** Per Linear riempie i contatti vuoti (set informativo auto 06/2026, linear.it). */
    fun withKnownContacts(): Policy = if (!company.contains("linear", ignoreCase = true)) this else copy(
        phone = phone.ifBlank { "800475999" },
        abroadPhone = abroadPhone.ifBlank { "+390116523246" },
        claimsPhone = claimsPhone.ifBlank { "+390517193456" },
        claimsEmail = claimsEmail.ifBlank { "sinistri@linear.it" },
    )

    companion object {
        const val DEFAULT_ID = "linear"

        val DEFAULT = Policy(
            id = DEFAULT_ID,
            name = "Auto",
            company = "Linear",
            sender = "linear.it",
            subject = "documentazione polizza",
            folderName = "Assicurazione auto Linear",
        ).withKnownContacts()

        fun fromJson(json: JSONObject) = Policy(
            id = json.getString("id"),
            name = json.optString("name"),
            company = json.optString("company"),
            number = json.optString("number"),
            plate = json.optString("plate"),
            vehicle = json.optString("vehicle"),
            holder = json.optString("holder"),
            startDate = json.optString("startDate"),
            endDate = json.optString("endDate"),
            premium = json.optString("premium"),
            phone = json.optString("phone"),
            notes = json.optString("notes"),
            sender = json.optString("sender"),
            subject = json.optString("subject"),
            onlyWithIdentifiers = json.optBoolean("onlyWithIdentifiers"),
            alertWords = json.optString("alertWords"),
            folderName = json.optString("folderName"),
            taxCode = json.optString("taxCode"),
            address = json.optString("address"),
            holderPhone = json.optString("holderPhone"),
            licence = json.optString("licence"),
            claimsPhone = json.optString("claimsPhone"),
            claimsEmail = json.optString("claimsEmail"),
            abroadPhone = json.optString("abroadPhone"),
            useExistingFolders = json.optBoolean("useExistingFolders"),
        ).let { if (json.has("claimsPhone")) it else it.withKnownContacts() }

        /** I campi accettano più valori separati da virgola. */
        fun terms(field: String): List<String> =
            field.split(',').map { it.replace(Regex("[\"{}()]"), "").trim() }.filter { it.isNotEmpty() }

        /** In Gmail le parentesi graffe significano OR. */
        private fun anyOf(field: String, prefix: String): String {
            val parts = terms(field).map {
                // Domini e indirizzi vanno senza virgolette, come nella ricerca di Gmail.
                if (prefix == "from:" && ' ' !in it) "$prefix$it" else "$prefix\"$it\""
            }
            return if (parts.size > 1) parts.joinToString(" ", "{", "}") else parts.firstOrNull().orEmpty()
        }
    }
}

data class Expiry(val days: Long) {
    val expired: Boolean get() = days < 0
    val soon: Boolean get() = days in 0..30
    val text: String
        get() = when {
            days < -1 -> "Scaduta da ${-days} giorni"
            days == -1L -> "Scaduta ieri"
            days == 0L -> "Scade oggi"
            days == 1L -> "Scade domani"
            else -> "Scade tra $days giorni"
        }
}

/** Mail della compagnia letta dall'app. */
data class Communication(
    val id: String,
    val policyId: String,
    val subject: String,
    val receivedAtMillis: Long,
    val text: String,
    val files: List<String>,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("policyId", policyId).put("subject", subject)
        .put("receivedAt", receivedAtMillis.toString()).put("text", text)
        .put("files", JSONArray().also { array -> files.forEach { array.put(it) } })

    companion object {
        fun fromJson(json: JSONObject): Communication {
            val files = json.optJSONArray("files")
            return Communication(
                id = json.getString("id"),
                policyId = json.getString("policyId"),
                subject = json.optString("subject"),
                receivedAtMillis = json.optString("receivedAt").toLongOrNull() ?: 0L,
                text = json.optString("text"),
                files = if (files == null) emptyList() else List(files.length()) { files.getString(it) },
            )
        }
    }
}

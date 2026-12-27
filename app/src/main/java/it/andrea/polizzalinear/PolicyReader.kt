package it.andrea.polizzalinear

import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Dati trovati nei PDF. Sono proposte: li conferma l'utente nella scheda della polizza. */
data class PolicyData(val values: Map<String, String>) {
    operator fun plus(newer: PolicyData) = PolicyData(values + newer.values)

    /** Solo i valori diversi da quelli già nella scheda. */
    fun newFor(policy: Policy): Map<String, String> {
        val current = mapOf(
            NUMBER to policy.number, PLATE to policy.plate, VEHICLE to policy.vehicle, HOLDER to policy.holder,
            TAX_CODE to policy.taxCode, START to policy.startDate, END to policy.endDate, PREMIUM to policy.premium,
        )
        return values.filter { (key, value) -> !value.equals(current[key].orEmpty(), ignoreCase = true) }
    }

    fun toJson() = JSONObject().also { json -> values.forEach { (key, value) -> json.put(key, value) } }

    companion object {
        const val NUMBER = "Numero polizza"
        const val PLATE = "Targa"
        const val VEHICLE = "Veicolo"
        const val HOLDER = "Intestatario"
        const val TAX_CODE = "Codice fiscale"
        const val START = "Decorrenza"
        const val END = "Scadenza"
        const val PREMIUM = "Premio"
        private val KEYS = listOf(NUMBER, PLATE, VEHICLE, HOLDER, TAX_CODE, START, END, PREMIUM)

        fun fromJson(json: JSONObject) =
            PolicyData(KEYS.associateWith { json.optString(it) }.filterValues { it.isNotEmpty() })
    }
}

/** Cerca i dati nel testo della polizza. Se un valore è ambiguo lo lascia vuoto. */
object PolicyReader {
    private const val DATE = "(\\d{1,2}[/.-]\\d{1,2}[/.-]\\d{4})"
    private const val TIME = "(?:\\d{1,2}[:.,]\\d{2}[^\\d]{0,15})?"
    private val anyCase = RegexOption.IGNORE_CASE

    private val numberPatterns = listOf(
        Regex("numero\\s+(?:di\\s+)?(?:polizza|contratto)\\s*:?\\s*([A-Z0-9][A-Z0-9/.-]{4,24})", anyCase),
        Regex("(?:polizza|contratto)\\s+(?:numero|nr|n)\\s*[.°º]?\\s*:?\\s*([A-Z0-9][A-Z0-9/.-]{4,24})", anyCase),
    )
    private val labelledPlate = Regex("targa\\s*:?\\s*([A-Z]{2}\\s?\\d{3}\\s?[A-Z]{2})\\b", anyCase)
    private val taxCode = Regex("\\b[A-Z]{6}\\d{2}[A-Z]\\d{2}[A-Z]\\d{3}[A-Z]\\b")
    private val bothDates = Regex("decorrenza\\W+scadenza[^\\d]{0,40}$TIME$DATE[^\\d]{0,20}$TIME$DATE", anyCase)
    private val startDate = Regex("(?:decorrenza|effetto)[^\\d]{0,40}$TIME$DATE", anyCase)
    private val endDate = Regex("scadenza[^\\d]{0,40}$TIME$DATE", anyCase)
    private val holder = Regex(
        "(?:Contraente|CONTRAENTE)[ \\t]*:?[ \\t]*\\n?[ \\t]*" +
            "((?:[A-ZÀ-Ý][A-Za-zÀ-ÿ']+[ \\t]+){1,4}[A-ZÀ-Ý][A-Za-zÀ-ÿ']+)",
    )
    private val notAName = Regex("codice|fiscale|assicurat|proprietari|cognome|nome\\b|dati|indirizzo|polizza|targa", anyCase)
    private val premium = Regex(
        "premio\\s+(?:annuo|totale|lordo|complessivo|finale)[^\\d\\n]{0,40}(\\d{1,3}(?:\\.\\d{3})*,\\d{2}|\\d+,\\d{2})",
        anyCase,
    )
    private val vehicle = Regex("(?:marca\\s*(?:e|/)\\s*modello|veicolo|modello)[ \\t]*:[ \\t]*([^\\n]{3,50})", anyCase)

    fun read(text: String): PolicyData {
        val found = mutableMapOf<String, String>()
        fun put(key: String, value: String?) {
            if (!value.isNullOrBlank()) found[key] = value.trim()
        }

        put(PolicyData.NUMBER, single(numberPatterns.flatMap { it.findAll(text) }
            .map { it.groupValues[1].trimEnd('.', '-', '/') }
            .filter { value -> value.count { it.isDigit() } >= 4 && !Regex(DATE).matches(value) }))
        put(PolicyData.PLATE, single(labelledPlate.findAll(text)
            .map { it.groupValues[1].uppercase().replace(Regex("\\s"), "") }.toList()))
        put(PolicyData.TAX_CODE, single(taxCode.findAll(text).map { it.value }.toList()))
        put(PolicyData.HOLDER, single(holder.findAll(text)
            .map { match ->
                // Sulla stessa riga può seguire un'altra etichetta, per esempio "Codice fiscale".
                val name = match.groupValues[1]
                name.take(notAName.find(name)?.range?.first ?: name.length).trim().replace(Regex("\\s+"), " ")
            }
            .filter { ' ' in it }.toList()))
        put(PolicyData.PREMIUM, single(premium.findAll(text).map { it.groupValues[1] }.toList()))
        put(PolicyData.VEHICLE, single(vehicle.findAll(text)
            .map { it.groupValues[1].substringBefore("  ").replace(Regex("\\s*targa.*", anyCase), "").trim() }.toList()))

        val table = bothDates.find(text)
        val start = date(table?.groupValues?.get(1) ?: single(startDate.findAll(text).map { it.groupValues[1] }.toList()))
        val end = date(table?.groupValues?.get(2) ?: single(endDate.findAll(text).map { it.groupValues[1] }.toList()))
        if (start == null || end == null || start < end) {
            put(PolicyData.START, start?.format(output))
            put(PolicyData.END, end?.format(output))
        }
        return PolicyData(found)
    }

    /** Un valore ripetuto va bene, due valori diversi sono ambigui. */
    private fun single(values: List<String>): String? = values.distinctBy { it.lowercase() }.singleOrNull()

    private val output = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    private fun date(value: String?): LocalDate? {
        val (day, month, year) = value?.split('/', '.', '-')?.map { it.toInt() } ?: return null
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }
}

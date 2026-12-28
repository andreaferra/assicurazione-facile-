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
            ADDRESS to policy.address,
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
        const val ADDRESS = "Indirizzo"
        private val KEYS = listOf(NUMBER, PLATE, VEHICLE, HOLDER, TAX_CODE, START, END, PREMIUM, ADDRESS)

        fun fromJson(json: JSONObject) =
            PolicyData(KEYS.associateWith { json.optString(it) }.filterValues { it.isNotEmpty() })
    }
}

/** Riporta nella scheda i valori letti. */
fun Policy.with(values: Map<String, String>): Policy = copy(
    number = values[PolicyData.NUMBER] ?: number,
    plate = values[PolicyData.PLATE] ?: plate,
    vehicle = values[PolicyData.VEHICLE] ?: vehicle,
    holder = values[PolicyData.HOLDER] ?: holder,
    taxCode = values[PolicyData.TAX_CODE] ?: taxCode,
    startDate = values[PolicyData.START] ?: startDate,
    endDate = values[PolicyData.END] ?: endDate,
    premium = values[PolicyData.PREMIUM] ?: premium,
    address = values[PolicyData.ADDRESS] ?: address,
)

/**
 * Aggiorna la copertura quando arriva un certificato più recente della stessa polizza,
 * riconosciuta dal numero già confermato nella scheda. Null se non c'è niente di nuovo.
 */
fun Policy.renewedWith(documents: List<PolicyData>): Policy? {
    val latest = documents
        .filter { number.isNotBlank() && it.values[PolicyData.NUMBER].equals(number, ignoreCase = true) }
        .mapNotNull { data -> PolicyReader.date(data.values[PolicyData.END])?.let { it to data } }
        .maxByOrNull { it.first } ?: return null
    val current = PolicyReader.date(endDate)
    if (current != null && latest.first <= current || current == null && endDate.isNotBlank()) return null
    return with(latest.second.values.filterKeys { it in setOf(PolicyData.START, PolicyData.END, PolicyData.PREMIUM) })
}

/** Cerca i dati nel testo della polizza. Se un valore è ambiguo lo lascia vuoto. */
object PolicyReader {
    /** Da aumentare quando la lettura migliora: i PDF già scaricati vengono riletti. */
    const val VERSION = 2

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
    // Certificato Linear: "DALLE ORE 24:00 DEL 31/12/2026 ... ALLE ORE 24:00 DEL 31/01/2027".
    private val coverageStart = Regex("\\bdalle\\s+ore\\s+\\d{1,2}[:.,]\\d{2}\\s+del\\s+(?:giorno\\s+)?$DATE", anyCase)
    private val coverageEnd = Regex("\\balle\\s+ore\\s+\\d{1,2}[:.,]\\d{2}\\s+del\\s+(?:giorno\\s+)?$DATE", anyCase)
    private val holder = Regex(
        "(?:Contraente|CONTRAENTE)[ \\t]*:?[ \\t]*\\n?[ \\t]*" +
            "((?:[A-ZÀ-Ý][A-Za-zÀ-ÿ']+[ \\t]+){1,4}[A-ZÀ-Ý][A-Za-zÀ-ÿ']+)",
    )
    private val notAName = Regex("codice|fiscale|assicurat|proprietari|cognome|nome\\b|dati|indirizzo|polizza|targa|\\bdata\\b|pagament|inizio|periodo|validit|\\bvia\\b", anyCase)
    private val premium = Regex(
        "premio\\s+(?:annuo|totale|lordo|complessivo|finale)[^\\d\\n]{0,40}(\\d{1,3}(?:\\.\\d{3})*,\\d{2}|\\d+,\\d{2})",
        anyCase,
    )
    // Certificato Linear: imponibile, tasse, SSN e in fondo il totale.
    private val paidPremium = Regex("premio\\s+pagato((?:[ \\t]*€?[ \\t]*\\d{1,3}(?:\\.\\d{3})*,\\d{2})+)", anyCase)
    private val amount = Regex("\\d{1,3}(?:\\.\\d{3})*,\\d{2}")
    private val modelLine = Regex("^(?:MODELLO|Modello)[ \\t]+([A-Z0-9][^\\n]{2,80})", RegexOption.MULTILINE)
    private val address = Regex(
        "^((?:VIA|VIALE|PIAZZA|PIAZZALE|CORSO|LARGO|VICOLO|STRADA|LOCALIT[AÀ]'?|FRAZIONE)[ \\t][^\\n]{3,80})\\n" +
            "(\\d{5}[ \\t]+[A-ZÀ-Ý' ]+?[ \\t][A-Z]{2})\\b",
        RegexOption.MULTILINE,
    )
    private val nextColumn = Regex("[ \\t]*\\b(?:dalle ore|alle ore|periodo per|inizio valid|data pagam|targa)\\b.*", anyCase)
    private val vehicle = Regex("(?:marca\\s*(?:e|/)\\s*modello|modello)[ \\t]*:[ \\t]*([^\\n]{3,50})", anyCase)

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
                sameStyle(name.take(notAName.find(name)?.range?.first ?: name.length).trim().split(Regex("\\s+")))
            }
            .filter { ' ' in it }.toList()))
        put(PolicyData.PREMIUM, single(paidPremium.findAll(text).map { amount.findAll(it.value).last().value }.toList())
            ?: single(premium.findAll(text).map { it.groupValues[1] }.toList()))
        put(PolicyData.ADDRESS, single(address.findAll(text)
            .map { "${it.groupValues[1].replace(nextColumn, "").trim()}, ${it.groupValues[2]}" }.toList()))
        put(PolicyData.VEHICLE, single(modelLine.findAll(text)
            .map { withoutRepeats(it.groupValues[1].replace(nextColumn, "").trim()) }.toList())
            ?: single(vehicle.findAll(text)
            .map { it.groupValues[1].substringBefore("  ").replace(Regex("\\s*targa.*", anyCase), "").trim() }.toList()))

        val table = bothDates.find(text)
        val paidEnd = coverageEnd.findAll(text).toList().takeIf { ends -> single(ends.map { it.groupValues[1] }) != null }?.first()
        val paidStart = paidEnd?.let { end -> coverageStart.findAll(text).lastOrNull { it.range.first < end.range.first } }
        val start = date(paidStart?.groupValues?.get(1) ?: table?.groupValues?.get(1) ?: single(startDate.findAll(text).map { it.groupValues[1] }.toList()))
        val end = date(paidEnd?.groupValues?.get(1) ?: table?.groupValues?.get(2) ?: single(endDate.findAll(text).map { it.groupValues[1] }.toList()))
        if (start == null || end == null || start < end) {
            put(PolicyData.START, start?.format(output))
            put(PolicyData.END, end?.format(output))
        }
        return PolicyData(found)
    }

    /** Dopo "Ferrari Andrea" una parola tutta maiuscola è già un'altra voce, e viceversa. */
    private fun sameStyle(words: List<String>): String {
        val capitals = words.first().let { it == it.uppercase() }
        return words.takeWhile { (it == it.uppercase()) == capitals }.joinToString(" ")
    }

    /** "PANDA PANDA 1.0" diventa "PANDA 1.0". */
    private fun withoutRepeats(value: String): String {
        val words = value.split(Regex("\\s+"))
        return words.filterIndexed { index, word -> index == 0 || !word.equals(words[index - 1], ignoreCase = true) }.joinToString(" ")
    }

    /** Un valore ripetuto va bene, due valori diversi sono ambigui. */
    private fun single(values: List<String>): String? = values.distinctBy { it.lowercase() }.singleOrNull()

    private val output = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    fun date(value: String?): LocalDate? {
        val (day, month, year) = value?.split('/', '.', '-')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 } ?: return null
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }
}

package it.andrea.polizzalinear

import org.json.JSONObject

enum class ClaimField(val section: String, val label: String, val hint: String = "", val needed: Boolean = false) {
    DATE("Incidente", "Data", "gg/mm/aaaa", true),
    TIME("Incidente", "Ora", "hh:mm", true),
    PLACE("Incidente", "Luogo", "via, numero, comune", true),
    DYNAMICS("Incidente", "Cosa è successo", "", true),
    MY_DAMAGE("Incidente", "Danni al tuo veicolo", "", true),
    INJURED("Incidente", "Feriti", "nessuno, oppure nomi e lesioni", true),
    POLICE("Incidente", "Forze dell'ordine intervenute", "nessuna, oppure corpo e comando", true),
    WITNESSES("Incidente", "Testimoni", "nome e telefono"),
    INSPECTION("Incidente", "Dove e quando si può vedere l'auto", "luogo, giorni e ore per la perizia", true),

    DRIVER("Conducente, se diverso dall'intestatario", "Nome e cognome"),
    DRIVER_LICENCE("Conducente, se diverso dall'intestatario", "Numero e scadenza patente"),
    DRIVER_PHONE("Conducente, se diverso dall'intestatario", "Telefono"),

    OTHER_PLATE("Altro veicolo", "Targa"),
    OTHER_VEHICLE("Altro veicolo", "Marca e modello"),
    OTHER_COMPANY("Altro veicolo", "Compagnia assicurativa"),
    OTHER_NUMBER("Altro veicolo", "Numero polizza"),
    OTHER_NAME("Altro veicolo", "Proprietario e conducente"),
    OTHER_PHONE("Altro veicolo", "Telefono"),
    OTHER_DAMAGE("Altro veicolo", "Danni visibili"),
}

/** Bozza di denuncia: resta nell'app finché non se ne inizia una nuova. */
data class Claim(val values: Map<ClaimField, String> = emptyMap()) {

    operator fun get(field: ClaimField): String = values[field].orEmpty()

    fun missing(policy: Policy): List<String> {
        val policyData = listOf(
            "Numero polizza" to policy.number,
            "Targa" to policy.plate,
            "Intestatario" to policy.holder,
            "Codice fiscale" to policy.taxCode,
            "Telefono intestatario" to policy.holderPhone,
        ).filter { it.second.isBlank() }.map { "${it.first} (scheda polizza)" }
        return policyData + ClaimField.entries.filter { it.needed && this[it].isBlank() }.map { it.label }
    }

    fun summary(policy: Policy): String = buildString {
        fun section(title: String, rows: List<Pair<String, String>>) {
            val filled = rows.filter { it.second.isNotBlank() }
            if (filled.isEmpty()) return
            append(title.uppercase()).append('\n')
            filled.forEach { append(it.first).append(": ").append(it.second).append('\n') }
            append('\n')
        }
        append("Buongiorno,\ncomunico il seguente sinistro.\n\n")
        section("La mia polizza", listOf(
            "Compagnia" to policy.company,
            "Numero polizza" to policy.number,
            "Targa" to policy.plate,
            "Veicolo" to policy.vehicle,
            "Intestatario" to policy.holder,
            "Codice fiscale" to policy.taxCode,
            "Indirizzo" to policy.address,
            "Telefono" to policy.holderPhone,
            "Patente" to policy.licence,
        ))
        ClaimField.entries.groupBy { it.section }.forEach { (title, fields) ->
            section(title, fields.map { it.label to this@Claim[it] })
        }
        append("Resto a disposizione per altre informazioni.\n").append(policy.holder)
    }.trim()

    fun toJson() = JSONObject().also { json -> values.forEach { (field, value) -> json.put(field.name, value) } }

    companion object {
        fun fromJson(json: JSONObject) =
            Claim(ClaimField.entries.associateWith { json.optString(it.name) }.filterValues { it.isNotEmpty() })
    }
}

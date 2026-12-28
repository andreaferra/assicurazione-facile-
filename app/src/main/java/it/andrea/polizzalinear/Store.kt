package it.andrea.polizzalinear

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Archivio locale: dati privati dell'app, esclusi dal backup. */
class Store(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("impostazioni", Context.MODE_PRIVATE)

    var policies: List<Policy>
        get() = readList("polizze", Policy::fromJson) ?: listOf(Policy.DEFAULT)
        private set(value) = writeList("polizze", value.map { it.toJson() })

    /** Dalla più recente. */
    var communications: List<Communication>
        get() = readList("comunicazioni", Communication::fromJson).orEmpty()
        private set(value) = writeList("comunicazioni", value.map { it.toJson() })

    var autoSync: Boolean
        get() = prefs.getBoolean("auto", false)
        set(value) = prefs.edit().putBoolean("auto", value).apply()

    /** Chiede impronta o PIN all'apertura. */
    var lockEnabled: Boolean
        get() = prefs.getBoolean("blocco", false)
        set(value) = prefs.edit().putBoolean("blocco", value).apply()

    var lastOutcome: String
        get() = prefs.getString("esito", null) ?: "Nessun controllo eseguito."
        set(value) = prefs.edit().putString("esito", value).apply()

    fun savePolicy(policy: Policy) = synchronized(lock) {
        val current = policies
        val old = current.find { it.id == policy.id }
        // Con filtri diversi le mail già scartate vanno rivalutate.
        if (old != null && (old.sender != policy.sender || old.alertWords != policy.alertWords)) {
            prefs.edit().remove("viste-${policy.id}").apply()
        }
        policies = if (old == null) current + policy else current.map { if (it.id == policy.id) policy else it }
    }

    fun deletePolicy(id: String) = synchronized(lock) {
        policies = policies.filter { it.id != id }
        communications = communications.filter { it.policyId != id }
        prefs.edit().remove("viste-$id").remove("scaricati-$id").remove("letti-$id").remove("sinistro-$id")
            .remove("cartella-$id").remove("lettore-$id").apply()
    }

    fun seenMessages(policyId: String): Set<String> {
        val archived = communications.filter { it.policyId == policyId }.map { it.id }
        return prefs.getStringSet("viste-$policyId", null).orEmpty() + archived
    }

    fun saveResult(policyId: String, result: PolicyResult) = synchronized(lock) {
        if (policies.none { it.id == policyId }) return@synchronized
        communications = (result.communications + communications)
            .sortedByDescending { it.receivedAtMillis }
            .take(MAX_COMMUNICATIONS)
        prefs.edit().putStringSet("viste-$policyId", result.seen).apply()
    }

    /** Dati letti dai PDF, in attesa che l'utente li confermi. */
    fun readData(policyId: String): PolicyData = readEntries(policyId)
        .sortedBy { it.optString("ricevuto").toLongOrNull() ?: 0L }
        .fold(PolicyData(emptyMap())) { all, entry -> all + PolicyData.fromJson(entry) }

    fun hasDocument(policyId: String, key: String): Boolean =
        key in prefs.getStringSet("scaricati-$policyId", null).orEmpty()

    fun addDocument(policyId: String, key: String, receivedAtMillis: Long, data: PolicyData) = synchronized(lock) {
        if (data.values.isNotEmpty()) {
            val entry = data.toJson().put("ricevuto", receivedAtMillis.toString())
            writeList("letti-$policyId", readEntries(policyId) + entry)
        }
        val keys = prefs.getStringSet("scaricati-$policyId", null).orEmpty() + key
        prefs.edit().putStringSet("scaricati-$policyId", keys).apply()
    }

    fun documentData(policyId: String): List<PolicyData> = readEntries(policyId).map { PolicyData.fromJson(it) }

    fun readerVersion(policyId: String): Int = prefs.getInt("lettore-$policyId", 1)

    /** Sostituisce i dati letti con una versione precedente del lettore. */
    fun replaceDocumentData(policyId: String, data: List<Pair<Long, PolicyData>>) = synchronized(lock) {
        writeList("letti-$policyId", data.filter { it.second.values.isNotEmpty() }
            .map { (received, values) -> values.toJson().put("ricevuto", received.toString()) })
        prefs.edit().putInt("lettore-$policyId", PolicyReader.VERSION).apply()
    }

    private fun readEntries(policyId: String): List<JSONObject> = readList("letti-$policyId") { it }.orEmpty()

    fun documentKeys(policyId: String): Set<String> = prefs.getStringSet("scaricati-$policyId", null).orEmpty()

    fun folder(policyId: String): DriveFolder? = prefs.getString("cartella-$policyId", null)?.let { JSONObject(it) }
        ?.let { DriveFolder(it.optString("percorso"), it.optString("id")) }

    fun saveFolder(policyId: String, folder: DriveFolder) = prefs.edit().putString(
        "cartella-$policyId", JSONObject().put("percorso", folder.destination).put("id", folder.id).toString(),
    ).apply()

    fun claim(policyId: String): Claim =
        prefs.getString("sinistro-$policyId", null)?.let { Claim.fromJson(JSONObject(it)) } ?: Claim()

    fun saveClaim(policyId: String, claim: Claim) =
        prefs.edit().putString("sinistro-$policyId", claim.toJson().toString()).apply()

    private fun <T> readList(key: String, parse: (JSONObject) -> T): List<T>? {
        val array = JSONArray(prefs.getString(key, null) ?: return null)
        return List(array.length()) { parse(array.getJSONObject(it)) }
    }

    private fun writeList(key: String, items: List<JSONObject>) {
        val array = JSONArray()
        items.forEach { array.put(it) }
        prefs.edit().putString(key, array.toString()).apply()
    }

    private companion object {
        const val MAX_COMMUNICATIONS = 100
        val lock = Any()
    }
}

package it.andrea.polizzalinear

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** Posizione trovata, con l'indirizzo se la rete permette di ricavarlo. */
data class Position(val latitude: Double, val longitude: Double, val accuracyMeters: Int, val address: String? = null) {
    val coordinates: String get() = String.format(Locale.US, "%.5f, %.5f", latitude, longitude)
    val accuracy: String get() = "Precisione: circa $accuracyMeters m"

    /** Per il campo Luogo della denuncia. */
    val place: String get() = if (address == null) coordinates else "$address ($coordinates)"

    fun message(): String {
        val link = String.format(Locale.US, "https://maps.google.com/?q=%.5f,%.5f", latitude, longitude)
        return listOfNotNull("Sono qui:", address, link, accuracy).joinToString("\n")
    }
}

/** Cerca la posizione una sola volta, solo su richiesta: mai in background. */
class PositionFinder(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var signal: CancellationSignal? = null

    fun allowed(): Boolean = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    fun enabled(): Boolean = LocationManagerCompat.isLocationEnabled(manager)

    /** [onFound] può arrivare più volte, con posizioni sempre più precise; [onEnd] una sola. */
    @SuppressLint("MissingPermission")
    fun find(onFound: (Position) -> Unit, onEnd: (found: Boolean) -> Unit) {
        cancel()
        val current = CancellationSignal().also { signal = it }
        val providers = manager.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }
        var waiting = providers.size
        var best: Location? = null
        fun end() {
            if (signal !== current) return
            cancel()
            onEnd(best != null)
        }
        if (providers.isEmpty()) return end()
        handler.postDelayed({ end() }, TIMEOUT_MILLIS)
        for (provider in providers) {
            try {
                LocationManagerCompat.getCurrentLocation(manager, provider, current, ContextCompat.getMainExecutor(context)) { fix ->
                    if (signal !== current) return@getCurrentLocation
                    val previous = best
                    if (fix != null && (previous == null || fix.accuracy < previous.accuracy)) {
                        best = fix
                        onFound(Position(fix.latitude, fix.longitude, fix.accuracy.toInt().coerceAtLeast(1)))
                    }
                    if (--waiting == 0) end()
                }
            } catch (e: SecurityException) {
                // Con il solo permesso approssimativo il GPS non è disponibile: restano gli altri.
                if (--waiting == 0) end()
            }
        }
    }

    fun cancel() {
        handler.removeCallbacksAndMessages(null)
        val current = signal
        signal = null
        current?.cancel()
    }

    /** Indirizzo più vicino, chiesto al servizio di Android. Null senza rete. */
    suspend fun withAddress(position: Position): Position = withContext(Dispatchers.IO) {
        val address = runCatching {
            @Suppress("DEPRECATION")
            Geocoder(context, Locale.ITALY).getFromLocation(position.latitude, position.longitude, 1)
                ?.firstOrNull()?.getAddressLine(0)
        }.getOrNull()
        position.copy(address = address?.ifBlank { null })
    }

    private companion object {
        const val TIMEOUT_MILLIS = 30_000L
    }
}

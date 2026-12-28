package it.andrea.polizzalinear

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/** Stato del blocco, comune a tutte le schermate. Alla chiusura del processo l'app torna bloccata. */
object AppLock {
    private const val GRACE_MILLIS = 60_000L
    private var unlocked = false
    private var visibleScreens = 0
    private var hiddenSince = 0L

    /** Senza un blocco schermo sul telefono non c'è modo di sbloccare: l'app resta accessibile. */
    fun required(context: Context): Boolean = !unlocked && Store(context).lockEnabled && deviceSecure(context)

    fun deviceSecure(context: Context): Boolean = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    fun unlock() {
        unlocked = true
    }

    fun lock() {
        unlocked = false
    }

    fun screenShown() {
        if (visibleScreens++ == 0 && SystemClock.elapsedRealtime() - hiddenSince > GRACE_MILLIS) lock()
    }

    fun screenHidden() {
        if (--visibleScreens == 0) hiddenSince = SystemClock.elapsedRealtime()
    }
}

/** Schermata che, se il blocco è attivo, mostra il contenuto solo dopo impronta, volto o PIN del telefono. */
abstract class LockedActivity : ComponentActivity() {
    private var cover: View? = null
    private var onResult: ((Boolean) -> Unit)? = null

    private val credential = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        finishPrompt(it.resultCode == RESULT_OK)
    }

    override fun onStart() {
        super.onStart()
        AppLock.screenShown()
    }

    override fun onStop() {
        AppLock.screenHidden()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        updateRecentsPreview()
        if (!AppLock.required(this)) {
            showContent(true)
        } else {
            showContent(false)
            if (onResult == null) unlock()
        }
    }

    private fun unlock() = authenticate { success ->
        if (success) AppLock.unlock()
        showContent(!AppLock.required(this))
    }

    /** Chiede impronta, volto o PIN. Un annullamento conta come rifiuto. */
    protected fun authenticate(result: (Boolean) -> Unit) {
        if (onResult != null) return
        onResult = result
        if (Build.VERSION.SDK_INT >= 30) {
            BiometricPrompt.Builder(this)
                .setTitle("Sblocca le tue polizze")
                .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                .build()
                .authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = finishPrompt(true)
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = finishPrompt(false)
                })
        } else {
            @Suppress("DEPRECATION")
            val intent = getSystemService(KeyguardManager::class.java)
                .createConfirmDeviceCredentialIntent("Sblocca le tue polizze", null)
            if (intent == null) finishPrompt(false) else credential.launch(intent)
        }
    }

    private fun finishPrompt(success: Boolean) {
        val result = onResult ?: return
        onResult = null
        result(success)
    }

    private fun showContent(visible: Boolean) {
        val content = findViewById<ViewGroup>(android.R.id.content).getChildAt(0) ?: return
        content.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        if (!visible && cover == null) {
            cover = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                setBackgroundColor(Palette.ground)
                setPadding(dp(32), dp(32), dp(32), dp(32))
                label("App bloccata", size = 24f, bold = true).gravity = Gravity.CENTER_HORIZONTAL
                note("Usa l'impronta o il PIN del telefono.").gravity = Gravity.CENTER_HORIZONTAL
                button("Sblocca", ButtonStyle.PRIMARY) { unlock() }
            }.also { addContentView(it, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
        }
        cover?.visibility = if (visible) View.GONE else View.VISIBLE
    }

    /** Con il blocco attivo nasconde i dati anche nell'elenco delle app recenti. */
    private fun updateRecentsPreview() {
        val hide = Store(this).lockEnabled
        if (Build.VERSION.SDK_INT >= 33) {
            setRecentsScreenshotEnabled(!hide)
        } else if (hide) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

package it.andrea.polizzalinear

import android.os.Bundle
import androidx.activity.ComponentActivity

/** Testo di una comunicazione; si apre anche toccando la notifica. */
class MessageActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = Store(this)
        val id = intent.getStringExtra(EXTRA_ID)
        val message = store.communications.find { it.id == id }
        with(screen("Comunicazione")) {
            if (message == null) {
                label("Comunicazione non più disponibile nell'app.")
                return
            }
            val policy = store.policies.find { it.id == message.policyId }
            note(listOfNotNull(policy?.name, formatDate(message.receivedAtMillis)).joinToString(" · "), bottomDp = 2)
            label(message.subject, size = 22f, bold = true)

            val highlights = MailText.highlights(message.text)
            if (highlights.isNotEmpty()) {
                panel("In evidenza", Palette.amberSoft) {
                    highlights.forEach { label(emphasized(it), size = 17f, bottomDp = 8) }
                }
            }
            if (message.files.isNotEmpty()) {
                panel("Copiati su Drive") { message.files.forEach { label(it, bottomDp = 4) } }
            }
            panel("Testo della mail") {
                label(emphasized(message.text.ifBlank { "(nessun testo)" }), bottomDp = 0).setTextIsSelectable(true)
            }
        }
    }

    companion object {
        const val EXTRA_ID = "messageId"
    }
}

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
        with(scrollingColumn()) {
            if (message == null) {
                label("Comunicazione non più disponibile nell'app.")
                return
            }
            val policy = store.policies.find { it.id == message.policyId }
            label(message.subject, size = 22f, bold = true)
            label(listOfNotNull(policy?.name, formatDate(message.receivedAtMillis)).joinToString(" · "), size = 14f)

            val highlights = MailText.highlights(message.text)
            if (highlights.isNotEmpty()) {
                label("In evidenza", size = 18f, bold = true, bottomDp = 4)
                label(highlights.joinToString("\n") { "• $it" })
            }
            if (message.files.isNotEmpty()) {
                label("Copiati su Drive", size = 18f, bold = true, bottomDp = 4)
                label(message.files.joinToString("\n") { "• $it" })
            }
            label("Testo della mail", size = 18f, bold = true, bottomDp = 4)
            label(message.text.ifBlank { "(nessun testo)" }).setTextIsSelectable(true)
        }
    }

    companion object {
        const val EXTRA_ID = "messageId"
    }
}

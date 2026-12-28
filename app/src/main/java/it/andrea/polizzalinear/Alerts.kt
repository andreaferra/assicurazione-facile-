package it.andrea.polizzalinear

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

object Alerts {
    private const val CHANNEL = "polizza"
    private const val MAX_SINGLE = 3

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

    fun send(context: Context, policy: Policy, result: PolicyResult) {
        val title = policy.name.ifBlank { policy.company }
        val items = result.communications
        if (items.size > MAX_SINGLE) {
            // Al primo controllo possono essere tante: un solo avviso riassuntivo.
            show(
                context, "riepilogo-${policy.id}", "$title: ${items.size} comunicazioni",
                items.joinToString("\n") { "• ${it.subject}" }, Intent(context, MainActivity::class.java),
            )
        } else {
            for (item in items) {
                val files = item.files.map { "Copiato su Drive: $it" }
                val body = MailText.highlights(item.text).ifEmpty { listOf(item.text.take(200)) }
                val open = Intent(context, MessageActivity::class.java).putExtra(MessageActivity.EXTRA_ID, item.id)
                show(context, item.id, "$title: ${item.subject}", (files + body).joinToString("\n"), open)
            }
        }
        if (result.otherFiles.isNotEmpty()) {
            show(
                context, "documenti-${policy.id}", "$title: ${result.otherFiles.size} documenti copiati su Drive",
                result.otherFiles.joinToString("\n"), Intent(context, MainActivity::class.java),
            )
        }
    }

    fun dataToConfirm(context: Context, policy: Policy) = show(
        context, "dati-${policy.id}", "${policy.name}: dati letti dalla polizza",
        "Tocca per controllarli e salvarli.",
        Intent(context, PolicyActivity::class.java).putExtra(PolicyActivity.EXTRA_ID, policy.id),
    )

    fun renewed(context: Context, policy: Policy) = show(
        context, "rinnovo-${policy.id}", "${policy.name}: copertura fino al ${policy.endDate}",
        "Letta dall'ultimo certificato ricevuto.", Intent(context, MainActivity::class.java),
    )

    fun consentNeeded(context: Context) = show(
        context, "consenso", "Serve l'autorizzazione Google", "Apri l'app e tocca \"Controlla ora\".",
        Intent(context, MainActivity::class.java),
    )

    private fun show(context: Context, tag: String, title: String, text: String, open: Intent) {
        if (!canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Comunicazioni e documenti", NotificationManager.IMPORTANCE_HIGH)
        )
        val pending = PendingIntent.getActivity(
            context, tag.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Con il blocco attivo i dettagli si leggono solo dentro l'app.
        val hidden = Store(context).lockEnabled
        val shownTitle = if (hidden) "Novità nell'app delle polizze" else title
        val shownText = if (hidden) "Tocca per sbloccare e leggere." else text
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle(shownTitle)
            .setContentText(shownText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(shownText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        manager.notify(tag, 1, notification)
    }
}

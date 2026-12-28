package it.andrea.polizzalinear

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.RemoteViews
import android.widget.Toast

/** Chiamate di emergenza: 112 Where ARE U è l'app ufficiale di AREU, che manda anche la posizione. */
object Emergency {
    const val WHERE_ARE_U = "it.Beta80Group.whereareu"

    fun isWhereAreUInstalled(context: Context): Boolean =
        context.packageManager.getLaunchIntentForPackage(WHERE_ARE_U) != null

    /** L'app ufficiale se c'è, altrimenti la sua pagina sul Play Store. */
    fun whereAreU(context: Context): Intent = context.packageManager.getLaunchIntentForPackage(WHERE_ARE_U)
        ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$WHERE_ARE_U"))

    fun call112(): Intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", "112", null))

    fun openWhereAreU(context: Context) {
        if (!isWhereAreUInstalled(context)) {
            Toast.makeText(context, "Installa 112 Where ARE U. Per un'emergenza chiama subito il 112.", Toast.LENGTH_LONG).show()
        }
        try {
            context.startActivity(whereAreU(context))
        } catch (e: ActivityNotFoundException) {
            context.startOrExplain(call112(), "Chiama il 112")
        }
    }
}

/**
 * Passaggio invisibile per il widget: decide al momento del tocco se Where ARE U è installata.
 * Non mostra dati, quindi funziona anche con l'app bloccata.
 */
class EmergencyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Emergency.openWhereAreU(this)
        finish()
    }
}

/** Widget per la schermata Home: Where ARE U e, accanto, il 112 diretto. */
class EmergencyWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, views(context)) }
    }

    companion object {
        fun views(context: Context) = RemoteViews(context.packageName, R.layout.widget_emergenza).apply {
            val open = Intent(context, EmergencyActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            setOnClickPendingIntent(R.id.where_are_u, PendingIntent.getActivity(context, 1, open, PendingIntent.FLAG_IMMUTABLE))
            setOnClickPendingIntent(
                R.id.chiama_112, PendingIntent.getActivity(context, 2, Emergency.call112(), PendingIntent.FLAG_IMMUTABLE),
            )
        }

        /** Falso se la schermata Home non permette di aggiungere widget da un'app. */
        fun pin(context: Context): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            return manager.isRequestPinAppWidgetSupported &&
                manager.requestPinAppWidget(ComponentName(context, EmergencyWidget::class.java), null, null)
        }
    }
}

package it.andrea.polizzalinear

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.UUID

/** Copie private dei documenti e foto del sinistro, consultabili anche senza rete. */
class LocalFiles(context: Context, private val policyId: String) {
    private val appContext = context.applicationContext
    private val documentsDir = File(appContext.filesDir, "polizze/$policyId")
    private val photosDir = File(appContext.filesDir, "sinistri/$policyId")

    fun documents(): List<File> = documentsDir.listFiles().orEmpty().sortedByDescending { it.name }

    fun photos(): List<File> = photosDir.listFiles().orEmpty().filter { it.length() > 0 }.sortedBy { it.lastModified() }

    fun newPhoto(): File {
        photosDir.mkdirs()
        return File(photosDir, "foto-${UUID.randomUUID()}.jpg")
    }

    fun deletePhotos() {
        photosDir.deleteRecursively()
    }

    fun deleteAll() {
        documentsDir.deleteRecursively()
        photosDir.deleteRecursively()
    }

    fun uri(file: File): Uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.files", file)

    fun saveDocument(name: String, content: ByteArray) {
        documentsDir.mkdirs()
        val safeName = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").takeLast(120)
        var file = File(documentsDir, safeName)
        var copy = 2
        while (file.exists()) {
            // Dopo un controllo interrotto lo stesso file può ripresentarsi.
            if (file.readBytes().contentEquals(content)) return
            file = File(documentsDir, "${copy++} $safeName")
        }
        file.writeBytes(content)
    }

    /** Null se il PDF è protetto, danneggiato o senza testo (per esempio una scansione). */
    fun pdfText(content: ByteArray): String? = try {
        PDFBoxResourceLoader.init(appContext)
        PDDocument.load(content).use { document ->
            PDFTextStripper().apply {
                sortByPosition = true
                endPage = MAX_PAGES
            }.getText(document).ifBlank { null }
        }
    } catch (e: Exception) {
        Log.w("PolizzaLinear", "PDF non leggibile", e)
        null
    }

    companion object {
        private const val MAX_PAGES = 30

        fun open(context: Context, policyId: String, file: File) {
            val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
            val view = Intent(Intent.ACTION_VIEW)
                .setDataAndType(LocalFiles(context, policyId).uri(file), type)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startOrExplain(view, "Nessuna app può aprire questo file")
        }
    }
}

fun Context.startOrExplain(intent: Intent, problem: String) {
    try {
        startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, problem, Toast.LENGTH_LONG).show()
    }
}

fun Context.dial(number: String) =
    startOrExplain(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)), "Chiama il numero $number")

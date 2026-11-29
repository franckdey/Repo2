package fr.fdscan.export

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import fr.fdscan.BuildConfig
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object Actions {

    fun mime(f: File): String = when (f.extension.lowercase()) {
        "pdf" -> "application/pdf"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "jpg", "jpeg" -> "image/jpeg"
        "txt" -> "text/plain"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension) ?: "application/octet-stream"
    }

    fun uri(context: Context, f: File): Uri = FileProvider.getUriForFile(context, BuildConfig.APPLICATION_ID + ".files", f)

    /** Copies files into the folder chosen with the system picker. Returns the folder's display name. */
    fun saveToFolder(context: Context, tree: Uri, files: List<File>): String {
        val dir = DocumentFile.fromTreeUri(context, tree) ?: error("Dossier inaccessible")
        if (!dir.canWrite()) error("Impossible d'écrire dans le dossier « ${dir.name} »")
        for (f in files) {
            val name = uniqueName(dir, f.nameWithoutExtension, f.extension)
            val target = dir.createFile(mime(f), name) ?: error("Création de « $name » impossible")
            context.contentResolver.openOutputStream(target.uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
                ?: error("Écriture de « $name » impossible")
        }
        return dir.name ?: "Dossier choisi"
    }

    private fun uniqueName(dir: DocumentFile, base: String, ext: String): String {
        var n = "$base.$ext"; var i = 2
        while (dir.findFile(n) != null) { n = "$base ($i).$ext"; i++ }
        return n
    }

    private fun attach(context: Context, intent: Intent, files: List<File>) {
        val uris = files.map { uri(context, it) }
        if (uris.size == 1) {
            intent.putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.type = if (files.map(::mime).distinct().size == 1) mime(files[0]) else "*/*"
        intent.clipData = ClipData.newUri(context.contentResolver, files[0].name, uris[0]).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Opens the user's mail app with recipients, subject, message and attachments filled in. */
    fun emailIntent(context: Context, files: List<File>, to: String, subject: String, body: String): Intent {
        val intent = Intent(if (files.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND)
        attach(context, intent, files)
        val recipients = to.split(',', ';', ' ').map { it.trim() }.filter { it.contains('@') }.toTypedArray()
        if (recipients.isNotEmpty()) intent.putExtra(Intent.EXTRA_EMAIL, recipients)
        intent.putExtra(Intent.EXTRA_SUBJECT, subject)
        intent.putExtra(Intent.EXTRA_TEXT, body)
        // Only e-mail apps answer a mailto: selector.
        intent.selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        return Intent.createChooser(intent, "Envoyer par e-mail")
    }

    fun shareIntent(context: Context, files: List<File>, title: String): Intent {
        val intent = Intent(if (files.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND)
        attach(context, intent, files)
        intent.putExtra(Intent.EXTRA_SUBJECT, title)
        return Intent.createChooser(intent, "Partager « $title »")
    }

    fun openIntent(context: Context, f: File): Intent =
        Intent(Intent.ACTION_VIEW).setDataAndType(uri(context, f), mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    /** Sends the PDF to the Android print system (any printer: Wi-Fi, Mopria, HP, Canon, Epson…). */
    fun print(activity: Activity, pdf: File, jobName: String) {
        val pm = activity.getSystemService(Context.PRINT_SERVICE) as PrintManager
        val attrs = PrintAttributes.Builder()
            .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .build()
        pm.print(jobName, PdfPrintAdapter(pdf, jobName), attrs)
    }

    private class PdfPrintAdapter(val pdf: File, val name: String) : PrintDocumentAdapter() {
        override fun onLayout(
            oldAttributes: PrintAttributes?, newAttributes: PrintAttributes, cancellationSignal: CancellationSignal,
            callback: LayoutResultCallback, extras: Bundle?,
        ) {
            if (cancellationSignal.isCanceled) { callback.onLayoutCancelled(); return }
            val info = PrintDocumentInfo.Builder("$name.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .build()
            callback.onLayoutFinished(info, oldAttributes != newAttributes)
        }

        override fun onWrite(
            pages: Array<out PageRange>, destination: ParcelFileDescriptor, cancellationSignal: CancellationSignal,
            callback: WriteResultCallback,
        ) {
            try {
                FileInputStream(pdf).use { input ->
                    FileOutputStream(destination.fileDescriptor).use { out -> input.copyTo(out) }
                }
                if (cancellationSignal.isCanceled) callback.onWriteCancelled()
                else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback.onWriteFailed(e.message)
            }
        }
    }
}

package com.truescanner.app.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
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
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import com.truescanner.app.R
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

fun Context.shareFiles(files: List<File>, mime: String) {
    val uris = files.map { FileProvider.getUriForFile(this, "$packageName.files", it) }
    val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    i.type = mime
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The share sheet can only show a preview when the files are in the clip as well.
    i.clipData = ClipData.newUri(contentResolver, files[0].name, uris[0]).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } }
    startActivity(Intent.createChooser(i, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(this, com.truescanner.app.MainActivity::class.java))))
}

fun Context.shareText(text: String) = startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))

fun Context.copyText(text: String) =
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))

fun Context.copyInto(file: File, target: Uri) =
    (contentResolver.openOutputStream(target) ?: throw IOException("Cannot open the chosen place")).use { o -> file.inputStream().use { it.copyTo(o) } }

fun Context.copyIntoFolder(files: List<File>, tree: Uri, mime: String) {
    val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    for (f in files) copyInto(f, DocumentsContract.createDocument(contentResolver, parent, mime, f.name) ?: throw IOException("Cannot create ${f.name}"))
}

fun Activity.printPdf(file: File, name: String, pages: Int) {
    getSystemService(PrintManager::class.java).print(name, object : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, result: LayoutResultCallback, extras: Bundle?) =
            result.onLayoutFinished(PrintDocumentInfo.Builder("$name.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build(), old != new)

        override fun onWrite(ranges: Array<out PageRange>?, out: ParcelFileDescriptor, cancel: CancellationSignal?, result: WriteResultCallback) {
            try {
                FileOutputStream(out.fileDescriptor).use { o -> file.inputStream().use { it.copyTo(o) } }
                result.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: IOException) { result.onWriteFailed(e.message) }
        }
    }, PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
}

package com.truescanner.app

import android.app.Application
import android.util.Log
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.truescanner.app.data.Db
import com.truescanner.app.data.DocRepository
import com.truescanner.app.data.Files
import com.truescanner.app.export.Exporter
import com.truescanner.app.ocr.OcrEngine
import com.truescanner.app.ocr.PageReader
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.opencv.android.OpenCVLoader

class App : Application() {
    /** Work that must finish even if the screen that asked for it is gone. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default +
        CoroutineExceptionHandler { _, e -> Log.e("TrueScanner", "background work failed", e) })
    val files by lazy { Files(this) }
    val settings by lazy { Settings(this) }
    val repo by lazy { DocRepository(this, Db.open(this), files) }
    val ocr by lazy { OcrEngine(this) }
    val reader by lazy { PageReader(scope, repo, ocr, settings) }
    val exporter by lazy { Exporter(this, repo, ocr) }

    override fun onCreate() {
        super.onCreate()
        check(OpenCVLoader.initLocal()) { "OpenCV did not load" }
        PDFBoxResourceLoader.init(this)
        repo.onPagesChanged = { reader.wake() }
        scope.launch { repo.sweep(); reader.wake() }
    }
}

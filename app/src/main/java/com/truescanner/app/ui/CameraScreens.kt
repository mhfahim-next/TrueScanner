package com.truescanner.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.truescanner.app.R
import com.truescanner.app.scan.Codes
import com.truescanner.app.scan.EdgeDetector
import com.truescanner.app.scan.PageImage
import com.truescanner.app.scan.Quad
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private suspend fun LifecycleCameraController.shoot(out: File) = suspendCancellableCoroutine { c ->
    takePicture(ImageCapture.OutputFileOptions.Builder(out).build(), Runnable::run, object : ImageCapture.OnImageSavedCallback {
        override fun onImageSaved(r: ImageCapture.OutputFileResults) = c.resume(Unit)
        override fun onError(e: ImageCaptureException) = c.resumeWithException(e)
    })
}

/** Shows [content] once the camera may be used; until then explains why, with the gallery as a way round. */
@Composable
private fun CameraGate(onClose: () -> Unit, onGallery: (() -> Unit)?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; refused = !it }
    if (allowed) { content(); return }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
        IconButton(onClose) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
        Column(Modifier.weight(1f).fillMaxWidth().padding(16.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(48.dp))
            Text(stringResource(R.string.camera_needed), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(stringResource(if (refused) R.string.camera_refused else R.string.camera_why), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button({
                // After a second refusal Android no longer shows its question, so only the settings page helps.
                if (refused) context.startActivity(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                else ask.launch(Manifest.permission.CAMERA)
            }) { Text(stringResource(if (refused) R.string.open_settings else R.string.allow_camera)) }
            if (onGallery != null) OutlinedButton(onGallery) { Text(stringResource(R.string.from_gallery)) }
        }
    }
}

@Composable
private fun rememberCamera(uses: Int, analyse: (android.graphics.Bitmap) -> Unit): LifecycleCameraController {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(analyse)
    val worker = remember { Executors.newSingleThreadExecutor() }
    val camera = remember {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            // One shape for all three streams, so an outline found in one lines up with the others.
            val shape = AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
            previewResolutionSelector = ResolutionSelector.Builder().setAspectRatioStrategy(shape).build()
            imageCaptureResolutionSelector = ResolutionSelector.Builder().setAspectRatioStrategy(shape).build()
            imageAnalysisResolutionSelector = ResolutionSelector.Builder().setAspectRatioStrategy(shape)
                .setResolutionStrategy(ResolutionStrategy(android.util.Size(1024, 768), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()
            imageAnalysisOutputImageFormat = ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888
            imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
            setEnabledUseCases(uses)
            setImageAnalysisAnalyzer(worker) { proxy ->
                proxy.use {
                    val raw = it.toBitmap()
                    val deg = it.imageInfo.rotationDegrees
                    val upright = if (deg == 0) raw else android.graphics.Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height,
                        android.graphics.Matrix().apply { postRotate(deg.toFloat()) }, true)
                    latest(upright)
                    if (upright !== raw) upright.recycle()
                    raw.recycle()
                }
            }
        }
    }
    DisposableEffect(owner) {
        camera.bindToLifecycle(owner)
        onDispose { camera.unbind(); camera.clearImageAnalysisAnalyzer(); worker.shutdown() }
    }
    return camera
}

@Composable
private fun Viewfinder(camera: LifecycleCameraController, modifier: Modifier) = AndroidView({ c ->
    PreviewView(c).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FIT_CENTER
        controller = camera
    }
}, modifier)

@Composable
fun CameraScreen(scan: ScanViewModel, onClose: () -> Unit, onNext: () -> Unit) = DarkRoom {
    val ui = LocalUi.current; val context = LocalContext.current
    val settings = app().settings
    val card = scan.mode == ScanMode.ID_CARD
    var asking by remember { mutableStateOf(false) }
    val leave = { if (scan.drafts.isEmpty()) { scan.discard(); onClose() } else asking = true }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        if (uris.isNotEmpty()) ui.run(context.getString(R.string.importing), R.string.failed_import) {
            val failed = scan.addAll(uris.take(if (card) 2 - scan.drafts.size else 50)) { ui.progress = it }
            if (failed > 0) ui.say(context.resources.getQuantityString(R.plurals.skipped, failed, failed))
            if (!card || scan.drafts.size == 2) onNext()
        }
    }
    val openGallery = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    BackHandler(onBack = leave)

    CameraGate(leave, openGallery) {
        val auto by settings.autoCapture.collectAsStateWithLifecycle()
        var outline by remember { mutableStateOf<Quad?>(null) }
        var steady by remember { mutableIntStateOf(0) }
        var armed by remember { mutableStateOf(true) }
        var shooting by remember { mutableStateOf(false) }
        var torch by remember { mutableStateOf(false) }
        val view = LocalView.current
        lateinit var camera: LifecycleCameraController

        fun shoot() {
            if (shooting || (card && scan.drafts.size >= 2)) return
            shooting = true
            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            ui.run(failure = R.string.failed_photo) {
                val raw = File(context.cacheDir, "shot-${System.nanoTime()}.jpg")
                try {
                    camera.shoot(raw)
                    scan.add(Uri.fromFile(raw))
                    if (card && scan.drafts.size == 2) onNext()
                } finally { raw.delete(); shooting = false }
            }
        }

        camera = rememberCamera(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS) { bmp ->
            val m = PageImage.fromBitmap(bmp)
            val q = runCatching { EdgeDetector.detect(m) }.getOrNull()
            m.release()
            view.post {
                val before = outline
                val move = if (q != null && before != null) q.distanceTo(before) else 1f
                steady = if (move < .02f) steady + 1 else 0
                // The same page must not be taken twice: wait for the view to change before arming again.
                if (move > .15f) armed = true
                outline = q
                if (auto && armed && steady >= 8 && !shooting) { armed = false; steady = 0; shoot() }
            }
        }

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                IconButton(leave) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
                FilterChip(auto, { settings.set(settings.autoCapture, !auto) }, { Text(stringResource(R.string.auto_capture)) })
                IconButton({ torch = !torch; camera.enableTorch(torch) }) {
                    Icon(if (torch) Icons.Filled.FlashOn else Icons.Filled.FlashOff, stringResource(if (torch) R.string.light_off else R.string.light_on))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Box(Modifier.aspectRatio(3f / 4f)) {
                    Viewfinder(camera, Modifier.fillMaxSize())
                    val glow by animateFloatAsState(if (outline != null) 1f else 0f, label = "outline")
                    val ink = MaterialTheme.colorScheme.primary
                    Canvas(Modifier.fillMaxSize()) {
                        val q = outline ?: return@Canvas
                        val p = Path().apply {
                            q.points.forEachIndexed { i, c -> if (i == 0) moveTo(c.x * size.width, c.y * size.height) else lineTo(c.x * size.width, c.y * size.height) }
                            close()
                        }
                        drawPath(p, ink.copy(alpha = .18f * glow)); drawPath(p, ink.copy(alpha = glow), style = Stroke(3.dp.toPx()))
                    }
                }
                val hint = when {
                    card && scan.drafts.isEmpty() -> stringResource(R.string.id_front)
                    card -> stringResource(R.string.id_back)
                    outline == null -> stringResource(R.string.hint_find)
                    auto -> stringResource(if (armed) R.string.hint_hold else R.string.hint_taken)
                    else -> null
                }
                if (hint != null) Text(hint, Modifier.align(Alignment.BottomCenter).padding(16.dp).background(Color.Black.copy(alpha = .6f), RoundedCornerShape(16.dp)).padding(16.dp, 8.dp), color = Color.White)
            }
            Row(Modifier.fillMaxWidth().padding(24.dp, 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Box(Modifier.size(88.dp, 72.dp), Alignment.CenterStart) {
                    IconButton(openGallery, Modifier.size(56.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)) {
                        Icon(Icons.Outlined.PhotoLibrary, stringResource(R.string.from_gallery))
                    }
                }
                val take = stringResource(R.string.take_photo)
                Box(Modifier.size(80.dp).border(4.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary)
                    .clickable(!shooting) { shoot() }.semantics { contentDescription = take }, Alignment.Center) {
                    if (shooting) CircularProgressIndicator(Modifier.size(32.dp), Color.White)
                }
                Box(Modifier.size(88.dp, 72.dp), Alignment.CenterEnd) {
                    val last = scan.drafts.lastOrNull()
                    if (last != null) Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable(!shooting, onClick = onNext)) {
                        AsyncImage(last.file, stringResource(R.string.next), Modifier.padding(8.dp).size(56.dp).clip(RoundedCornerShape(8.dp)).border(2.dp, Color.White, RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                        Badge(Modifier.align(Alignment.TopEnd), containerColor = MaterialTheme.colorScheme.primary) { Text("${scan.drafts.size}") }
                    }
                }
            }
        }
    }
    if (asking) ConfirmDialog(stringResource(R.string.discard_title), stringResource(R.string.discard_body), stringResource(R.string.discard), true, { asking = false }) { scan.discard(); onClose() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodeScreen(onClose: () -> Unit) = DarkRoom {
    CameraGate(onClose, null) {
        val context = LocalContext.current; val view = LocalView.current
        var found by remember { mutableStateOf<String?>(null) }
        // A code just closed stays closed while the phone still points at it, or its sheet could never be left.
        var closed by remember { mutableStateOf<String?>(null) }
        var lastSeen by remember { mutableLongStateOf(0L) }
        val camera = rememberCamera(CameraController.IMAGE_ANALYSIS) { bmp ->
            if (found != null) return@rememberCamera
            val text = Codes.read(bmp)
            val now = android.os.SystemClock.elapsedRealtime()
            view.post {
                if (text == null) { if (now - lastSeen > 1500) closed = null; return@post }
                lastSeen = now
                if (found == null && text != closed) { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); found = text }
            }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
                Text(stringResource(R.string.tool_code), style = MaterialTheme.typography.titleLarge)
            }
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Viewfinder(camera, Modifier.fillMaxWidth().aspectRatio(3f / 4f))
                Box(Modifier.size(240.dp).border(3.dp, Color.White, RoundedCornerShape(24.dp)))
            }
            Text(stringResource(R.string.code_hint), Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center)
        }
        found?.let { text ->
            ModalBottomSheet({ closed = text; lastSeen = android.os.SystemClock.elapsedRealtime(); found = null }) {
                Column(Modifier.padding(24.dp, 0.dp, 24.dp, 24.dp), Arrangement.spacedBy(16.dp)) {
                    // Shown in full before anything opens: a printed code can hide any address.
                    SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (Regex("https?://\\S+", RegexOption.IGNORE_CASE).matches(text))
                            Button({ runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(text))) } }) { Text(stringResource(R.string.open_link)) }
                        OutlinedButton({ context.copyText(text) }) { Text(stringResource(R.string.copy)) }
                        TextButton({ context.shareText(text) }) { Text(stringResource(R.string.share)) }
                    }
                }
            }
        }
    }
}

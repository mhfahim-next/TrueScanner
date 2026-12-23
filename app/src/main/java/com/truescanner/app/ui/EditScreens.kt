package com.truescanner.app.ui

import android.app.LocaleManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.LocaleList
import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.truescanner.app.R
import com.truescanner.app.data.Page
import com.truescanner.app.scan.PageImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.roundToInt

/** The page being edited, small enough for the screen. */
@Composable
private fun loadPage(pageId: Long): Pair<Page, Bitmap>? {
    val repo = app().repo
    return produceState<Pair<Page, Bitmap>?>(null, pageId) {
        value = withContext(Dispatchers.IO) {
            val p = repo.pageNow(pageId) ?: return@withContext null
            val m = PageImage.read(repo.files.page(p.processed))
            val s = PageImage.fit(m, 1800).also { m.release() }
            p to PageImage.toBitmap(s).also { s.release() }
        }
    }.value
}

private fun fitted(w: Int, h: Int, vw: Float, vh: Float, margin: Float): Rect {
    val s = minOf((vw - 2 * margin) / w, (vh - 2 * margin) / h)
    return Rect(Offset((vw - w * s) / 2, (vh - h * s) / 2), Size(w * s, h * s))
}

private val inks = listOf(Color(0xFF14213D), Color(0xFF1D3A8F), Color(0xFFBF3B27))

@Composable
fun SignScreen(pageId: Long, onDone: () -> Unit) = DarkRoom {
    val a = app(); val ui = LocalUi.current; val context = LocalContext.current
    val loaded = loadPage(pageId)
    var signature by remember { mutableStateOf(a.files.signature.takeIf(File::exists)?.let { BitmapFactory.decodeFile(it.path) }) }
    if (signature == null) { SignPad(onDone) { signature = it }; return@DarkRoom }
    val mark = signature!!
    // Centre and width of the signature as fractions of the page, so the screen size does not matter.
    var at by remember { mutableStateOf(Offset(.7f, .82f)) }
    var width by remember { mutableFloatStateOf(.32f) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onDone)
            Text(stringResource(R.string.tool_sign), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
            TextButton({ signature = null }) { Text(stringResource(R.string.sign_new)) }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds(), Alignment.Center) {
            if (loaded == null) { CircularProgressIndicator(); return@BoxWithConstraints }
            val bmp = loaded.second
            val f = fitted(bmp.width, bmp.height, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), 32f)
            val ink = MaterialTheme.colorScheme.primary
            val page = remember(bmp) { bmp.asImageBitmap() }; val sig = remember(mark) { mark.asImageBitmap() }
            Canvas(Modifier.fillMaxSize().testTag("sign").pointerInput(f) {
                detectTransformGestures { _, pan, zoom, _ ->
                    at = Offset((at.x + pan.x / f.width).coerceIn(0f, 1f), (at.y + pan.y / f.height).coerceIn(0f, 1f))
                    width = (width * zoom).coerceIn(.08f, 1f)
                }
            }) {
                drawImage(page, dstOffset = IntOffset(f.left.roundToInt(), f.top.roundToInt()), dstSize = IntSize(f.width.roundToInt(), f.height.roundToInt()))
                val w = width * f.width; val h = w * mark.height / mark.width
                val o = Offset(f.left + at.x * f.width - w / 2, f.top + at.y * f.height - h / 2)
                drawImage(sig, dstOffset = IntOffset(o.x.roundToInt(), o.y.roundToInt()), dstSize = IntSize(w.roundToInt(), h.roundToInt()))
                drawRect(ink, o - Offset(8f, 8f), Size(w + 16f, h + 16f), style = Stroke(1.5.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Text(stringResource(R.string.sign_size), style = MaterialTheme.typography.bodyMedium)
            Slider(width, { width = it }, Modifier.weight(1f), valueRange = .08f..1f)
            Button({
                val p = loaded?.first ?: return@Button
                ui.run(context.getString(R.string.saving), R.string.failed_save) {
                    a.repo.edit(p) { m -> stamp(m, mark, at, width) }
                    onDone()
                }
            }, enabled = loaded != null) { Icon(Icons.Filled.Check, null, Modifier.padding(end = 8.dp)); Text(stringResource(R.string.save)) }
        }
    }
}

private fun stamp(page: Mat, mark: Bitmap, at: Offset, width: Float): Mat {
    val bmp = PageImage.toBitmap(page)
    val w = width * bmp.width; val h = w * mark.height / mark.width
    val l = at.x * bmp.width - w / 2; val t = at.y * bmp.height - h / 2
    android.graphics.Canvas(bmp).drawBitmap(mark, null, android.graphics.RectF(l, t, l + w, t + h), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
    return PageImage.fromBitmap(bmp).also { bmp.recycle() }
}

@Composable
private fun SignPad(onBack: () -> Unit, onDone: (Bitmap) -> Unit) {
    val a = app(); val ui = LocalUi.current
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var live by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var ink by remember { mutableStateOf(inks[1]) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Text(stringResource(R.string.sign_draw), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
            IconButton({ strokes.removeAt(strokes.size - 1) }, enabled = strokes.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo)) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), Alignment.Center) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(1.6f).clip(RoundedCornerShape(16.dp)).background(Color.White).testTag("pad").pointerInput(Unit) {
                awaitEachGesture {
                    val d = awaitFirstDown(); d.consume(); live = listOf(d.position)
                    do { val e = awaitPointerEvent(); e.changes.first().let { live = live + it.position; it.consume() } } while (e.changes.any { it.pressed })
                    strokes += live; live = emptyList()
                }
            }) {
                val y = size.height * .75f
                drawLine(Color(0xFFCBD0DD), Offset(32f, y), Offset(size.width - 32f, y), 2f)
                for (s in strokes + listOf(live)) if (s.isNotEmpty()) drawPath(smooth(s), ink, style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        val width = with(androidx.compose.ui.platform.LocalDensity.current) { 3.5.dp.toPx() }
        Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val names = listOf(R.string.ink_black, R.string.ink_blue, R.string.ink_red)
            inks.forEachIndexed { i, c -> FilterChip(ink == c, { ink = c }, { Text(stringResource(names[i])) }) }
            Box(Modifier.weight(1f))
            Button({
                val made = draw(strokes, ink, width)
                ui.run { withContext(Dispatchers.IO) { a.files.signature.outputStream().use { made.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
                onDone(made)
            }, enabled = strokes.isNotEmpty()) { Text(stringResource(R.string.next)) }
        }
    }
}

private fun smooth(p: List<Offset>) = Path().apply {
    moveTo(p[0].x, p[0].y)
    // A tap leaves a dot, as a pen would.
    if (p.size < 3) lineTo(p.last().x + .1f, p.last().y)
    else for (i in 1 until p.size - 1) quadraticTo(p[i].x, p[i].y, (p[i].x + p[i + 1].x) / 2, (p[i].y + p[i + 1].y) / 2)
}

/** The strokes alone on a clear background, cut to size and enlarged so they stay crisp on a 300 dpi page. */
private fun draw(strokes: List<List<Offset>>, ink: Color, width: Float): Bitmap {
    val all = strokes.flatten()
    val l = all.minOf { it.x } - width; val t = all.minOf { it.y } - width
    val w = all.maxOf { it.x } + width - l; val h = all.maxOf { it.y } + width - t
    val s = (1200f / w).coerceIn(1f, 3f)
    val b = Bitmap.createBitmap((w * s).roundToInt().coerceAtLeast(1), (h * s).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; strokeWidth = width; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
        color = android.graphics.Color.argb(255, (ink.red * 255).toInt(), (ink.green * 255).toInt(), (ink.blue * 255).toInt())
    }
    android.graphics.Canvas(b).apply { scale(s, s); translate(-l, -t); strokes.forEach { drawPath(smooth(it).asAndroidPath(), paint) } }
    return b
}

@Composable
fun EraseScreen(pageId: Long, onDone: () -> Unit) = DarkRoom {
    val a = app(); val ui = LocalUi.current; val context = LocalContext.current
    val loaded = loadPage(pageId)
    // Points and brush width as fractions of the page width and height, so they fit the full-size page.
    class Mark(val points: List<Offset>, val brush: Float)
    val marks = remember { mutableStateListOf<Mark>() }
    var live by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var brush by remember { mutableFloatStateOf(.03f) }
    var zoom by remember { mutableFloatStateOf(1f) }; var shift by remember { mutableStateOf(Offset.Zero) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onDone)
            Text(stringResource(R.string.tool_erase), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
            IconButton({ marks.removeAt(marks.size - 1) }, enabled = marks.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo)) }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds(), Alignment.Center) {
            if (loaded == null) { CircularProgressIndicator(); return@BoxWithConstraints }
            val bmp = loaded.second
            val base = fitted(bmp.width, bmp.height, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), 24f)
            fun frame() = Rect(Offset(base.left * zoom + shift.x, base.top * zoom + shift.y), base.size * zoom)
            val page = remember(bmp) { bmp.asImageBitmap() }
            Canvas(Modifier.fillMaxSize().testTag("erase").pointerInput(base) {
                awaitEachGesture {
                    fun local(o: Offset) = frame().let { Offset((o.x - it.left) / it.width, (o.y - it.top) / it.height) }
                    val d = awaitFirstDown(); live = listOf(local(d.position))
                    var pinching = false
                    do {
                        val e = awaitPointerEvent()
                        // One finger paints, two move the page; a stroke begun before the second finger landed is dropped.
                        if (e.changes.count { it.pressed } > 1) {
                            pinching = true; live = emptyList()
                            val old = zoom; zoom = (zoom * e.calculateZoom()).coerceIn(1f, 6f)
                            val c = e.changes.filter { it.pressed }.map { it.position }.reduce { x, y -> x + y } / e.changes.count { it.pressed }.toFloat()
                            shift = (shift - c) * (zoom / old) + c + e.calculatePan()
                            if (zoom == 1f) shift = Offset.Zero
                        } else if (!pinching) live = live + local(e.changes.first().position)
                        e.changes.forEach { it.consume() }
                    } while (e.changes.any { it.pressed })
                    if (!pinching && live.isNotEmpty()) marks += Mark(live, brush / zoom)
                    live = emptyList()
                }
            }) {
                val f = frame()
                drawImage(page, dstOffset = IntOffset(f.left.roundToInt(), f.top.roundToInt()), dstSize = IntSize(f.width.roundToInt(), f.height.roundToInt()))
                for (m in marks + Mark(live, brush / zoom)) if (m.points.isNotEmpty())
                    drawPath(smooth(m.points.map { Offset(f.left + it.x * f.width, f.top + it.y * f.height) }), Color(0x99D9523C), style = Stroke(m.brush * f.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            if (marks.isEmpty() && live.isEmpty()) Text(stringResource(R.string.erase_hint), Modifier.align(Alignment.BottomCenter).padding(16.dp).background(Color.Black.copy(alpha = .75f), RoundedCornerShape(16.dp)).padding(16.dp, 8.dp))
        }
        Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Text(stringResource(R.string.brush), style = MaterialTheme.typography.bodyMedium)
            Slider(brush, { brush = it }, Modifier.weight(1f), valueRange = .01f..0.1f)
            Button({
                val p = loaded?.first ?: return@Button
                ui.run(context.getString(R.string.erasing), R.string.failed_save) {
                    a.repo.edit(p) { m ->
                        val mask = Mat.zeros(m.size(), CvType.CV_8UC1)
                        for (k in marks) {
                            val pts = k.points.map { Point(it.x * m.cols().toDouble(), it.y * m.rows().toDouble()) }
                            val w = (k.brush * m.cols()).roundToInt().coerceAtLeast(2)
                            pts.zipWithNext { x, y -> Imgproc.line(mask, x, y, Scalar(255.0), w) }
                            Imgproc.circle(mask, pts[0], w / 2, Scalar(255.0), -1)
                        }
                        PageImage.erase(m, mask).also { mask.release() }
                    }
                    onDone()
                }
            }, enabled = marks.isNotEmpty()) { Icon(Icons.Filled.Check, null, Modifier.padding(end = 8.dp)); Text(stringResource(R.string.erase)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextScreen(docId: Long, onBack: () -> Unit) {
    val a = app(); val repo = a.repo; val ui = LocalUi.current; val context = LocalContext.current
    val pages by repo.pages(docId).collectAsStateWithLifecycle(null)
    val reading by a.reader.reading.collectAsStateWithLifecycle()
    // With background reading switched off, opening this screen is itself the request to read.
    LaunchedEffect(pages?.map { it.processed }) {
        if (!a.settings.autoRead.value) pages?.filter { it.text == null }?.forEach { p -> ui.run { a.exporter.textOf(p) } } else a.reader.wake()
    }
    val whole = pages.orEmpty().mapNotNull { it.text }.filter { it.isNotBlank() }.joinToString("\n\n")
    Scaffold(topBar = {
        TopAppBar({ Text(stringResource(R.string.text)) }, navigationIcon = { BackButton(onBack) }, actions = {
            IconButton({ context.copyText(whole); if (Build.VERSION.SDK_INT < 33) ui.say(context.getString(R.string.copied)) }, enabled = whole.isNotEmpty()) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.copy)) }
            IconButton({ context.shareText(whole) }, enabled = whole.isNotEmpty()) { Icon(Icons.Outlined.IosShare, stringResource(R.string.share)) }
        })
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.ocr_check), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            pages?.forEachIndexed { i, p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.page_n, i + 1), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (p.text != null) IconButton({
                        ui.run(context.getString(R.string.reading)) {
                            val t = withContext(Dispatchers.IO) { val m = PageImage.read(a.files.page(p.processed)); a.ocr.text(m).also { m.release() } }
                            repo.setText(p, t)
                        }
                    }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.read_again)) }
                }
                if (p.text == null) Row(Modifier.padding(vertical = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.padding(4.dp)); Text(stringResource(if (reading == p.id) R.string.reading else R.string.waiting))
                } else {
                    var value by remember(p.processed, p.text) { mutableStateOf(p.text) }
                    OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.no_text)) })
                    if (value != p.text) Button({ ui.run { repo.setText(p, value) } }, Modifier.align(Alignment.End)) { Text(stringResource(R.string.save)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val a = app(); val s = a.settings; val context = LocalContext.current
    val autoRead by s.autoRead.collectAsStateWithLifecycle()
    val autoCapture by s.autoCapture.collectAsStateWithLifecycle()
    val a4 by s.a4.collectAsStateWithLifecycle()
    val used by produceState(0L) { value = withContext(Dispatchers.IO) { a.files.pages.walk().filter { it.isFile }.sumOf { it.length() } } }
    Scaffold(topBar = { TopAppBar({ Text(stringResource(R.string.settings)) }, navigationIcon = { BackButton(onBack) }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(8.dp)) {
            if (Build.VERSION.SDK_INT >= 33) {
                val manager = context.getSystemService(LocaleManager::class.java)
                val now = manager.applicationLocales.toLanguageTags()
                Text(stringResource(R.string.language), style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((tag, name) in listOf("" to stringResource(R.string.language_phone), "bn" to "বাংলা", "en" to "English"))
                        FilterChip(now == tag, { manager.applicationLocales = LocaleList.forLanguageTags(tag) }, { Text(name) })
                }
            }
            SwitchRow(stringResource(R.string.set_read), stringResource(R.string.set_read_body), autoRead) { s.set(s.autoRead, it); if (it) a.reader.wake() }
            SwitchRow(stringResource(R.string.auto_capture), stringResource(R.string.set_capture_body), autoCapture) { s.set(s.autoCapture, it) }
            SwitchRow(stringResource(R.string.a4), stringResource(R.string.set_a4_body), a4) { s.set(s.a4, it) }
            Column(Modifier.fillMaxWidth().padding(top = 16.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)).padding(16.dp), Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.private_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.private_body), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.storage, Formatter.formatShortFileSize(context, used)), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

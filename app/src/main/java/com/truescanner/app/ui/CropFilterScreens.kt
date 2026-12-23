package com.truescanner.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.RotateLeft
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.truescanner.app.R
import com.truescanner.app.scan.Filter
import com.truescanner.app.scan.Pt
import com.truescanner.app.scan.Quad
import com.truescanner.app.scan.Recipe
import kotlin.math.roundToInt

/** Where a point on the photo lands once the photo is shown turned clockwise, and back again. */
internal fun Pt.turned(degrees: Int) = when ((degrees % 360 + 360) % 360) { 90 -> Pt(1 - y, x); 180 -> Pt(1 - x, 1 - y); 270 -> Pt(y, 1 - x); else -> this }

@Composable
private fun PageSwitch(page: Int, count: Int, onChange: (Int) -> Unit) {
    if (count > 1) Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton({ onChange(page - 1) }, enabled = page > 0) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous_page)) }
        Text("${page + 1} / $count")
        IconButton({ onChange(page + 1) }, enabled = page < count - 1) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next_page)) }
    }
}

@Composable
fun CropScreen(scan: ScanViewModel, onBack: () -> Unit, onNext: () -> Unit) = DarkRoom {
    var page by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(scan.drafts.size) { if (scan.drafts.isEmpty()) onBack() else page = page.coerceAtMost(scan.drafts.size - 1) }
    val draft = scan.drafts.getOrNull(page) ?: return@DarkRoom
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            BackButton(onBack)
            Text(stringResource(R.string.crop), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            PageSwitch(page, scan.drafts.size) { page = it }
            if (scan.redoing == null) IconButton({ scan.remove(page) }) { Icon(Icons.Outlined.Delete, stringResource(R.string.delete_page)) }
        }
        val image by produceState<Bitmap?>(null, draft.file, draft.recipe.rotation) {
            value = scan.preview(draft.file, Recipe(Quad.FULL, draft.recipe.rotation, Filter.ORIGINAL))
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            image?.let { bmp ->
                CropArea(bmp, draft.recipe.quad, draft.recipe.rotation) { q -> scan.update(page) { it.copy(recipe = it.recipe.copy(quad = q)) } }
            } ?: CircularProgressIndicator()
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            fun turn(by: Int) = scan.update(page) { it.copy(recipe = it.recipe.copy(rotation = (it.recipe.rotation + by + 360) % 360), turnedByHand = true) }
            BarAction(Icons.AutoMirrored.Outlined.RotateLeft, stringResource(R.string.left)) { turn(-90) }
            BarAction(Icons.AutoMirrored.Outlined.RotateRight, stringResource(R.string.right)) { turn(90) }
            if (draft.recipe.quad == Quad.FULL && draft.found != null)
                BarAction(Icons.Outlined.AutoFixHigh, stringResource(R.string.auto)) { scan.update(page) { it.copy(recipe = it.recipe.copy(quad = it.found!!)) } }
            else BarAction(Icons.Outlined.CropFree, stringResource(R.string.whole), enabled = draft.recipe.quad != Quad.FULL) { scan.update(page) { it.copy(recipe = it.recipe.copy(quad = Quad.FULL)) } }
            Button({ scan.straighten(); onNext() }, Modifier.padding(start = 8.dp)) {
                Text(stringResource(R.string.next)); Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(start = 8.dp).size(20.dp))
            }
        }
    }
}

/** The photo with its eight handles. [quad] is in photo terms; [rotation] is only how it is being shown. */
@Composable
private fun CropArea(bmp: Bitmap, quad: Quad, rotation: Int, onChange: (Quad) -> Unit) {
    val image = remember(bmp) { bmp.asImageBitmap() }
    val density = LocalDensity.current
    val current by rememberUpdatedState(quad); val change by rememberUpdatedState(onChange)
    var held by remember { mutableStateOf<Int?>(null) }
    val ink = MaterialTheme.colorScheme.primary
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val margin = with(density) { 28.dp.toPx() }
        val vw = constraints.maxWidth.toFloat(); val vh = constraints.maxHeight.toFloat()
        val s = minOf((vw - 2 * margin) / bmp.width, (vh - 2 * margin) / bmp.height)
        val frame = Rect(Offset((vw - bmp.width * s) / 2, (vh - bmp.height * s) / 2), Size(bmp.width * s, bmp.height * s))
        fun at(p: Pt) = p.turned(rotation).let { Offset(frame.left + it.x * frame.width, frame.top + it.y * frame.height) }
        fun back(o: Offset) = Pt((o.x - frame.left) / frame.width, (o.y - frame.top) / frame.height).turned(-rotation)
        // Handles 0-3 are corners, 4-7 the middles of the edges after them.
        fun handles(q: Quad) = q.points.map(::at).let { c -> c + (0..3).map { (c[it] + c[(it + 1) % 4]) / 2f } }

        Canvas(Modifier.fillMaxSize().testTag("crop").pointerInput(rotation, frame) {
            val reach = 40.dp.toPx()
            var grab = Offset.Zero
            detectDragGestures(
                onDragStart = { o ->
                    val h = handles(current)
                    // Corners win ties, since they are what people aim for.
                    held = h.indices.minBy { (h[it] - o).getDistance() + if (it > 3) reach / 4 else 0f }.takeIf { (h[it] - o).getDistance() < reach }
                    held?.let { grab = h[it] - o }
                },
                onDragEnd = { held = null }, onDragCancel = { held = null },
            ) { e, d ->
                val i = held ?: return@detectDragGestures
                e.consume()
                // The handle keeps its distance from the finger, so touching it never makes it jump.
                if (i < 4) change(current.moveCorner(i, back(e.position + grab).clamp()))
                else { val a = back(Offset.Zero); val b = back(d); change(current.moveEdge(i - 4, Pt(b.x - a.x, b.y - a.y))) }
            }
        }) {
            drawImage(image, dstOffset = IntOffset(frame.left.roundToInt(), frame.top.roundToInt()), dstSize = IntSize(frame.width.roundToInt(), frame.height.roundToInt()))
            val h = handles(quad)
            val shape = Path().apply { moveTo(h[0].x, h[0].y); (1..3).forEach { lineTo(h[it].x, h[it].y) }; close() }
            clipPath(shape, androidx.compose.ui.graphics.ClipOp.Difference) { drawRect(Color.Black.copy(alpha = .55f), frame.topLeft, frame.size) }
            drawPath(shape, ink, style = Stroke(2.dp.toPx()))
            h.forEachIndexed { i, o ->
                val r = (if (i < 4) 11.dp else 8.dp).toPx()
                drawCircle(Color.White, r, o); drawCircle(ink, r, o, style = Stroke(2.5.dp.toPx()))
            }
            // A loupe in the corner away from the finger, which otherwise hides the very spot being placed.
            val i = held
            if (i != null && i < 4) {
                val r = 56.dp.toPx(); val zoom = 3f; val p = h[i]
                val c = Offset(if (p.x < vw / 2) vw - r - 16.dp.toPx() else r + 16.dp.toPx(), r + 8.dp.toPx())
                val ring = Path().apply { addOval(Rect(c, r)) }
                clipPath(ring) {
                    drawRect(Color.Black, c - Offset(r, r), Size(2 * r, 2 * r))
                    withTransform({ translate(c.x - p.x * zoom, c.y - p.y * zoom); scale(zoom, zoom, Offset.Zero) }) {
                        drawImage(image, dstOffset = IntOffset(frame.left.roundToInt(), frame.top.roundToInt()), dstSize = IntSize(frame.width.roundToInt(), frame.height.roundToInt()))
                        drawPath(shape, ink, style = Stroke(1.dp.toPx()))
                    }
                    drawLine(Color.White, c - Offset(10f, 0f), c + Offset(10f, 0f), 2f); drawLine(Color.White, c - Offset(0f, 10f), c + Offset(0f, 10f), 2f)
                }
                drawPath(ring, Color.White, style = Stroke(2.dp.toPx()))
            }
        }
    }
}

@Composable
internal fun filterName(f: Filter) = stringResource(when (f) {
    Filter.ORIGINAL -> R.string.filter_original; Filter.ENHANCE -> R.string.filter_enhance; Filter.LIGHTEN -> R.string.filter_lighten
    Filter.NO_SHADOW -> R.string.filter_no_shadow; Filter.GRAY -> R.string.filter_gray; Filter.BW -> R.string.filter_bw
})

@Composable
fun FilterScreen(scan: ScanViewModel, onBack: () -> Unit, onSaved: (Long) -> Unit) = DarkRoom {
    val ui = LocalUi.current; val context = LocalContext.current
    val drafts = scan.drafts
    if (drafts.isEmpty()) return@DarkRoom
    val pager = rememberPagerState { scan.drafts.size }
    var all by rememberSaveable { mutableStateOf(true) }
    var renaming by remember { mutableStateOf(false) }
    var comparing by remember { mutableStateOf(false) }
    val page = pager.currentPage.coerceAtMost(drafts.size - 1)
    val draft = drafts[page]
    fun change(f: (Recipe) -> Recipe) { val g = { d: Draft -> d.copy(recipe = f(d.recipe)) }; if (all) scan.updateAll(g) else scan.update(page, g) }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            BackButton(onBack)
            if (scan.redoing == null && scan.into == null) Row(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { renaming = true }.padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(scan.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.Edit, stringResource(R.string.rename), Modifier.size(18.dp))
            } else Text(stringResource(R.string.filter), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (drafts.size > 1) Text("${page + 1} / ${drafts.size}", Modifier.padding(end = 16.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { scan.drafts.getOrNull(it)?.file?.name ?: it }) { i ->
                val d = scan.drafts.getOrNull(i) ?: return@HorizontalPager
                val shown = if (comparing) d.recipe.copy(filter = Filter.ORIGINAL) else d.recipe
                var bmp by remember { mutableStateOf<Bitmap?>(null) }
                // The old picture stays up until the new one is ready, so changing filter never flashes black.
                LaunchedEffect(d.file, shown) { scan.preview(d.file, shown)?.let { bmp = it } }
                ZoomBox(Modifier.fillMaxSize().padding(16.dp)) {
                    bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } ?: CircularProgressIndicator()
                }
            }
            if (scan.straightening) Row(Modifier.align(Alignment.TopCenter).background(Color.Black.copy(alpha = .7f), RoundedCornerShape(16.dp)).padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Text(stringResource(R.string.straightening), style = MaterialTheme.typography.bodyMedium)
            }
            if (draft.recipe.filter != Filter.ORIGINAL) Row(
                Modifier.align(Alignment.BottomEnd).padding(16.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); comparing = true; do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed }); comparing = false } }
                    .padding(16.dp, 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(Icons.Outlined.Compare, null, Modifier.size(20.dp)); Text(stringResource(R.string.compare))
            }
        }
        if (draft.recipe.filter != Filter.ORIGINAL) {
            var value by remember(draft.file, draft.recipe.filter, draft.recipe.strength) { mutableFloatStateOf(draft.recipe.strength) }
            Row(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Text(stringResource(R.string.strength), style = MaterialTheme.typography.bodyMedium)
                Slider(value, { value = it }, Modifier.weight(1f), onValueChangeFinished = { val v = (value * 20).roundToInt() / 20f; change { it.copy(strength = v) } })
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
            for (f in Filter.entries) {
                val on = draft.recipe.filter == f
                val thumb by produceState<ImageBitmap?>(null, draft.file, draft.recipe.quad, draft.recipe.rotation) {
                    value = scan.preview(draft.file, draft.recipe.copy(filter = f, strength = 1f), 300)?.asImageBitmap()
                }
                Column(Modifier.width(80.dp).clip(RoundedCornerShape(12.dp)).clickable { change { it.copy(filter = f, strength = 1f) } }.padding(4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                    Box(Modifier.size(72.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(if (on) 3.dp else 0.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(8.dp))) {
                        thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                    Text(filterName(f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (on) MaterialTheme.colorScheme.primary else Color.White)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            fun turn(by: Int) = scan.update(page) { it.copy(recipe = it.recipe.copy(rotation = (it.recipe.rotation + by + 360) % 360), turnedByHand = true) }
            BarAction(Icons.AutoMirrored.Outlined.RotateLeft, stringResource(R.string.left)) { turn(-90) }
            BarAction(Icons.Outlined.Crop, stringResource(R.string.crop), onClick = onBack)
            if (drafts.size > 1) FilterChip(all, { all = !all }, { Text(stringResource(R.string.all_pages)) }, Modifier.padding(horizontal = 8.dp))
            Button({
                ui.run(context.getString(R.string.saving), R.string.failed_save) { onSaved(scan.save { ui.progress = it }) }
            }, Modifier.padding(start = 8.dp)) { Icon(Icons.Filled.Check, null, Modifier.padding(end = 8.dp).size(20.dp)); Text(stringResource(R.string.save)) }
        }
    }
    if (renaming) TextDialog(stringResource(R.string.rename), scan.title, stringResource(R.string.name), onDismiss = { renaming = false }) { scan.title = it }
}

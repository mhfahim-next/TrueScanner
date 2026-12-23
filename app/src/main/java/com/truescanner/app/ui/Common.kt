package com.truescanner.app.ui

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.truescanner.app.App
import com.truescanner.app.R
import com.truescanner.app.data.DocRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What every screen needs to do work: a scope, a place for messages, and the "please wait" cover. */
class Ui(val scope: CoroutineScope, val snackbar: SnackbarHostState, private val context: Context) {
    var busy by mutableStateOf<String?>(null)
    var progress by mutableFloatStateOf(0f)

    fun say(text: String) { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(text) } }

    /** Runs [block]; a failure becomes a message instead of a crash. */
    fun run(wait: String? = null, failure: Int = R.string.failed, block: suspend () -> Unit) = scope.launch {
        busy = wait; progress = 0f
        try { block() }
        catch (e: CancellationException) { throw e }
        catch (e: Throwable) {
            android.util.Log.e("TrueScanner", "action failed", e)
            say(context.getString(if (e is OutOfMemoryError) R.string.failed_memory else failure))
        } finally { if (wait != null) busy = null }
    }
}

val LocalUi = staticCompositionLocalOf<Ui> { error("No Ui") }

@Composable fun app(): App = LocalContext.current.applicationContext as App

@Composable
fun BusyCover(text: String, progress: Float) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f)).pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }, Alignment.Center) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(24.dp).width(220.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                if (progress > 0f) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth()) else CircularProgressIndicator()
                Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable fun BackButton(onClick: () -> Unit) =
    IconButton(onClick) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }

/** An icon over its name, sized for a thumb. The workhorse of every bottom bar. */
@Composable
fun RowScope.BarAction(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = Color.Unspecified, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else .4f).heightIn(min = 56.dp).padding(vertical = 8.dp, horizontal = 2.dp),
        Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        val c = if (tint == Color.Unspecified) androidx.compose.material3.LocalContentColor.current else tint
        Icon(icon, null, Modifier.size(24.dp), tint = c)
        Text(label, style = MaterialTheme.typography.labelMedium, color = c, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun PageThumb(file: String?, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop, onShape: (androidx.compose.ui.geometry.Size) -> Unit = {}) {
    val files = app().files
    AsyncImage(file?.let { files.page(it) }, null,
        modifier.clip(RoundedCornerShape(8.dp)).background(if (scale == ContentScale.Fit) MaterialTheme.colorScheme.surfaceContainerHigh else Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
        contentScale = scale, alignment = if (scale == ContentScale.Fit) Alignment.Center else Alignment.TopCenter,
        onSuccess = { onShape(it.painter.intrinsicSize) })
}

@Composable
fun docSubtitle(row: DocRow): String {
    val context = LocalContext.current
    val date = DateUtils.formatDateTime(context, row.doc.updatedAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)
    return "$date  ·  ${pluralStringResource(R.plurals.pages, row.pages, row.pages)}"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocListItem(row: DocRow, selecting: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier, badge: String? = null) {
    Row(
        modifier.fillMaxWidth().semantics { this.selected = selected }.combinedClickable(onLongClick = onLongClick, onClick = onClick)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .5f) else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        PageThumb(row.cover, Modifier.size(56.dp, 72.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Text(row.doc.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(docSubtitle(row), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selecting) SelectMark(selected, badge)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocGridItem(row: DocRow, selecting: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, badge: String? = null) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).semantics { this.selected = selected }.combinedClickable(onLongClick = onLongClick, onClick = onClick)
        .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .5f) else Color.Transparent).padding(8.dp), Arrangement.spacedBy(8.dp)) {
        Box {
            PageThumb(row.cover, Modifier.fillMaxWidth().heightIn(max = 180.dp).then(Modifier.size(180.dp)))
            if (selecting) Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { SelectMark(selected, badge) }
        }
        Text(row.doc.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(docSubtitle(row), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Shows the order of picking when [badge] is given, since merging follows it. */
@Composable
fun SelectMark(selected: Boolean, badge: String? = null) {
    if (selected && badge != null) Box(Modifier.size(24.dp).background(MaterialTheme.colorScheme.primary, CircleShape), Alignment.Center) {
        Text(badge, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium)
    } else Icon(if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
        Modifier.background(MaterialTheme.colorScheme.surface, CircleShape),
        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(32.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.size(4.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) { Spacer(Modifier.size(8.dp)); action() }
    }
}

@Composable
fun ConfirmDialog(title: String, body: String, confirm: String, danger: Boolean = false, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(body) },
    confirmButton = {
        TextButton({ onDismiss(); onConfirm() }, colors = if (danger) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors()) { Text(confirm) }
    },
    dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
)

@Composable
fun TextDialog(title: String, initial: String = "", label: String, confirm: String = stringResource(R.string.save), allowEmpty: Boolean = false, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val ok = allowEmpty || value.text.isNotBlank()
    val done = { if (ok) { onDismiss(); onConfirm(value.text.trim()) } }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text(label) }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { done() })
        },
        confirmButton = { TextButton({ done() }, enabled = ok) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Pinch and double-tap zoom that leaves one-finger swipes to the pager until the page is zoomed in. */
@Composable
fun ZoomBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    Box(modifier.clipToBounds().pointerInput(Unit) {
        var lastTap = 0L
        fun bound(o: Offset): Offset {
            val x = size.width * (scale - 1) / 2; val y = size.height * (scale - 1) / 2
            return Offset(o.x.coerceIn(-x, x), o.y.coerceIn(-y, y))
        }
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var moved = false
            do {
                val e = awaitPointerEvent()
                if (e.changes.size > 1 || scale > 1f) {
                    val zoom = e.calculateZoom(); val pan = e.calculatePan()
                    if (zoom != 1f || pan != Offset.Zero) {
                        val old = scale
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        val c = e.calculateCentroid(useCurrent = false).let { if (it == Offset.Unspecified) Offset(size.width / 2f, size.height / 2f) else it }
                        val fromMiddle = c - Offset(size.width / 2f, size.height / 2f)
                        shift = bound((shift - fromMiddle) * (scale / old) + fromMiddle + pan)
                        e.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                }
                if ((e.changes.first().position - down.position).getDistance() > viewConfiguration.touchSlop || e.changes.size > 1) moved = true
            } while (e.changes.any { it.pressed })
            if (!moved) {
                if (down.uptimeMillis - lastTap < viewConfiguration.doubleTapTimeoutMillis) {
                    if (scale > 1f) { scale = 1f; shift = Offset.Zero }
                    else { scale = 2.5f; shift = bound((Offset(size.width / 2f, size.height / 2f) - down.position) * 1.5f) }
                    lastTap = 0
                } else lastTap = down.uptimeMillis
            }
        }
    }, Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = shift.x; translationY = shift.y }, Alignment.Center) { content() }
    }
}

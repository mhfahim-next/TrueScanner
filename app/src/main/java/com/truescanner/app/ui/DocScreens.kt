package com.truescanner.app.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.AutoFixNormal
import androidx.compose.material.icons.outlined.BrandingWatermark
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.truescanner.app.R
import com.truescanner.app.data.Page
import com.truescanner.app.export.ExportOptions
import com.truescanner.app.export.Format
import com.truescanner.app.export.Quality
import com.truescanner.app.export.Watermark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocScreen(docId: Long, tool: Tool?, onBack: () -> Unit, onPage: (Int) -> Unit, onAdd: () -> Unit, onText: () -> Unit, onSign: (Long) -> Unit, onErase: (Long) -> Unit, onDoc: (Long) -> Unit) {
    val repo = app().repo; val ui = LocalUi.current; val context = LocalContext.current; val activity = LocalActivity.current
    val exporter = app().exporter
    val doc by repo.doc(docId).collectAsStateWithLifecycle(null)
    val saved by repo.pages(docId).collectAsStateWithLifecycle(null)
    val folders by repo.folders.collectAsStateWithLifecycle(emptyList())
    var order by remember { mutableStateOf<List<Page>>(emptyList()) }
    LaunchedEffect(saved) { saved?.let { order = it } }
    var picked by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var sheet by rememberSaveable { mutableStateOf<Format?>(null) }
    var pending by rememberSaveable { mutableStateOf(tool) }
    val d = doc
    val print = {
        ui.run(context.getString(R.string.preparing)) {
            val f = exporter.export(docId, ExportOptions()) { ui.progress = it }.single()
            activity?.printPdf(f, d?.title ?: "scan", order.size)
        }
    }
    // A tool that brought us here opens its own panel once, as soon as there is something to act on.
    LaunchedEffect(pending, saved != null) {
        val pages = saved ?: return@LaunchedEffect
        val t = pending ?: return@LaunchedEffect
        if ((t == Tool.SIGN || t == Tool.ERASE) && pages.size > 1) return@LaunchedEffect
        pending = null
        when (t) {
            Tool.WORD -> sheet = Format.WORD; Tool.EXCEL -> sheet = Format.EXCEL
            Tool.IMAGES -> sheet = Format.IMAGES; Tool.LONG_IMAGE -> sheet = Format.LONG_IMAGE
            Tool.LOCK, Tool.COMPRESS -> sheet = Format.PDF
            Tool.WATERMARK -> dialog = "watermark"; Tool.EXTRACT -> picking = true
            Tool.PRINT -> print()
            Tool.SIGN -> pages.firstOrNull()?.let { onSign(it.id) }; Tool.ERASE -> pages.firstOrNull()?.let { onErase(it.id) }
            else -> Unit
        }
    }
    BackHandler(picking) { picking = false; picked = emptyList() }

    Scaffold(
        topBar = {
            if (picking) TopAppBar({ Text(pluralStringResource(R.plurals.selected, picked.size, picked.size)) },
                navigationIcon = { IconButton({ picking = false; picked = emptyList() }) { Icon(Icons.Filled.Close, stringResource(R.string.clear_selection)) } })
            else TopAppBar({ Text(d?.title ?: "", Modifier.clickable { dialog = "rename" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    var open by remember { mutableStateOf(false) }
                    IconButton({ open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more)) }
                    DropdownMenu(open, { open = false }) {
                        @Composable fun item(label: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, act: () -> Unit) =
                            DropdownMenuItem({ Text(stringResource(label)) }, { open = false; act() }, leadingIcon = { Icon(icon, null) })
                        item(R.string.rename, Icons.Outlined.DriveFileRenameOutline) { dialog = "rename" }
                        item(R.string.move, Icons.AutoMirrored.Outlined.DriveFileMove) { dialog = "move" }
                        item(R.string.tool_watermark, Icons.Outlined.BrandingWatermark) { dialog = "watermark" }
                        item(R.string.select_pages, Icons.Outlined.Checklist) { picking = true }
                        item(R.string.tool_print, Icons.Outlined.Print) { print() }
                        item(R.string.delete, Icons.Outlined.Delete) { dialog = "delete" }
                    }
                })
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (picking) {
                        BarAction(Icons.Outlined.ContentCut, stringResource(R.string.extract_new), picked.isNotEmpty()) {
                            ui.run(context.getString(R.string.preparing)) {
                                val id = repo.extract(picked.toSet(), docId, context.getString(R.string.part_title, d?.title ?: ""))
                                picking = false; picked = emptyList(); onDoc(id)
                            }
                        }
                        BarAction(Icons.Outlined.Delete, stringResource(R.string.delete), picked.isNotEmpty(), MaterialTheme.colorScheme.error) { dialog = "deletePages" }
                    } else {
                        BarAction(Icons.Outlined.AddAPhoto, stringResource(R.string.add_page), onClick = onAdd)
                        BarAction(Icons.AutoMirrored.Outlined.TextSnippet, stringResource(R.string.text), onClick = onText)
                        Button({ sheet = Format.PDF }, Modifier.weight(1.4f).padding(start = 8.dp)) {
                            Icon(Icons.Outlined.IosShare, null, Modifier.padding(end = 8.dp)); Text(stringResource(R.string.share))
                        }
                    }
                }
            }
        },
    ) { pad ->
        PageGrid(
            order, pad, d?.watermark, picking, picked,
            header = {
                val s = d?.suggestedTitle
                if (s != null && !picking) Surface(Modifier.fillMaxWidth().padding(bottom = 8.dp), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.secondaryContainer) {
                    Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                            Text(stringResource(R.string.suggested_name), style = MaterialTheme.typography.bodyMedium)
                            Text(s, style = MaterialTheme.typography.titleMedium)
                        }
                        TextButton({ ui.run { repo.rename(docId, s) } }) { Text(stringResource(R.string.use)) }
                        IconButton({ ui.run { repo.dismissSuggestion(docId) } }) { Icon(Icons.Filled.Close, stringResource(R.string.dismiss)) }
                    }
                }
                val hint = when { pending == Tool.SIGN -> R.string.tap_to_sign; pending == Tool.ERASE -> R.string.tap_to_erase; picking -> R.string.tap_to_pick; order.size > 1 -> R.string.drag_hint; else -> null }
                if (hint != null) Text(stringResource(hint), Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            },
            onTap = { i ->
                val p = order[i]
                when {
                    picking -> picked = if (p.id in picked) picked - p.id else picked + p.id
                    pending == Tool.SIGN -> { pending = null; onSign(p.id) }
                    pending == Tool.ERASE -> { pending = null; onErase(p.id) }
                    else -> onPage(i)
                }
            },
            onMove = { from, to -> order = order.toMutableList().apply { add(to, removeAt(from)) } },
            onDrop = { if (order.map { it.id } != saved?.map { it.id }) ui.run { repo.reorder(docId, order.map { it.id }) } },
        )
    }

    val clear = { dialog = null }
    if (d != null) when (dialog) {
        "rename" -> TextDialog(stringResource(R.string.rename), d.title, stringResource(R.string.name), onDismiss = clear) { n -> ui.run { repo.rename(docId, n) } }
        "watermark" -> TextDialog(stringResource(R.string.tool_watermark), d.watermark ?: "", stringResource(R.string.watermark_label), allowEmpty = true, onDismiss = clear) { n -> ui.run { repo.watermark(docId, n) } }
        "move" -> MoveDialog(folders, clear) { f -> ui.run { repo.move(listOf(docId), f); ui.say(context.getString(R.string.moved)) } }
        "delete" -> ConfirmDialog(pluralStringResource(R.plurals.delete_docs, 1, 1), stringResource(R.string.delete_forever), stringResource(R.string.delete), true, clear) { ui.run { repo.deleteDocs(listOf(docId)); onBack() } }
        "deletePages" -> ConfirmDialog(pluralStringResource(R.plurals.delete_pages, picked.size, picked.size), stringResource(R.string.delete_forever), stringResource(R.string.delete), true, clear) {
            val ids = picked.toSet(); picking = false; picked = emptyList()
            ui.run { if (repo.deletePages(docId, ids)) onBack() }
        }
    }
    sheet?.let { ExportSheet(docId, d?.title ?: "", it, order.size, tool) { sheet = null } }
}

@Composable
private fun PageGrid(pages: List<Page>, pad: PaddingValues, watermark: String?, picking: Boolean, picked: List<Long>, header: @Composable () -> Unit, onTap: (Int) -> Unit, onMove: (Int, Int) -> Unit, onDrop: () -> Unit) {
    val state = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    var held by remember { mutableStateOf<Long?>(null) }
    var drag by remember { mutableStateOf(Offset.Zero) }
    val list by rememberUpdatedState(pages); val move by rememberUpdatedState(onMove); val drop by rememberUpdatedState(onDrop)
    LazyVerticalGrid(GridCells.Adaptive(152.dp), Modifier.fillMaxSize().testTag("pages").pointerInput(picking) {
        if (picking) return@pointerInput
        detectDragGesturesAfterLongPress(
            onDragStart = { o ->
                held = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key is Long && androidx.compose.ui.geometry.Rect(it.offset.toOffset(), it.size.toSize()).contains(o - Offset(0f, 0f)) }?.key as? Long
                drag = Offset.Zero
            },
            onDragEnd = { held = null; drop() }, onDragCancel = { held = null; drop() },
        ) { e, by ->
            val id = held ?: return@detectDragGesturesAfterLongPress
            e.consume(); drag += by
            val me = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: return@detectDragGesturesAfterLongPress
            val middle = me.offset.toOffset() + Offset(me.size.width / 2f, me.size.height / 2f) + drag
            val over = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key is Long && it.key != id && androidx.compose.ui.geometry.Rect(it.offset.toOffset(), it.size.toSize()).contains(middle) }
            if (over != null) {
                move(list.indexOfFirst { it.id == id }, list.indexOfFirst { it.id == over.key })
                // The page has jumped to a new slot; take that jump back out so it stays under the finger.
                drag += (me.offset - over.offset).toOffset()
            }
            val edge = 80.dp.toPx()
            val push = when { e.position.y < edge -> -24f; e.position.y > size.height - edge -> 24f; else -> 0f }
            if (push != 0f) scope.launch { drag += Offset(0f, state.scrollBy(push)) }
        }
    }, state, contentPadding = PaddingValues(16.dp, pad.calculateTopPadding() + 8.dp, 16.dp, pad.calculateBottomPadding() + 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item("header", { GridItemSpan(maxLineSpan) }) { Column { header() } }
        itemsIndexed(pages, { _, p -> p.id }) { i, p ->
            val lifted = held == p.id
            val lift by animateFloatAsState(if (lifted) 1.05f else 1f, label = "lift")
            val name = stringResource(R.string.page_n, i + 1)
            Column(Modifier.zIndex(if (lifted) 1f else 0f).then(if (lifted) Modifier else Modifier.animateItem())
                .graphicsLayer { if (lifted) { translationX = drag.x; translationY = drag.y }; scaleX = lift; scaleY = lift }
                .semantics { contentDescription = name }.clickable { onTap(i) }, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                Box {
                    var shape by remember { mutableStateOf<androidx.compose.ui.geometry.Size?>(null) }
                    PageThumb(p.processed, Modifier.fillMaxWidth().aspectRatio(.75f), ContentScale.Fit) { shape = it }
                    if (watermark != null) shape?.let { WatermarkOver(watermark, it, Modifier.matchParentSize()) }
                    if (picking) Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { SelectMark(p.id in picked) }
                }
                Text("${i + 1}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun WatermarkOver(text: String, page: androidx.compose.ui.geometry.Size, modifier: Modifier) = Canvas(modifier) {
    val s = minOf(size.width / page.width, size.height / page.height)
    val w = page.width * s; val h = page.height * s
    translate((size.width - w) / 2, (size.height - h) / 2) { drawIntoCanvas { Watermark.draw(it.nativeCanvas, w, h, text) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageScreen(docId: Long, start: Int, onBack: () -> Unit, onCrop: (Page) -> Unit, onSign: (Long) -> Unit, onErase: (Long) -> Unit) = DarkRoom {
    val a = app(); val repo = a.repo; val ui = LocalUi.current; val context = LocalContext.current
    val pages by repo.pages(docId).collectAsStateWithLifecycle(null)
    val list = pages ?: return@DarkRoom
    if (list.isEmpty()) { LaunchedEffect(Unit) { onBack() }; return@DarkRoom }
    val pager = rememberPagerState(start.coerceIn(0, list.size - 1)) { list.size }
    val page = list[pager.currentPage.coerceAtMost(list.size - 1)]
    var dialog by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopAppBar({ Text("${pager.currentPage + 1} / ${list.size}") }, navigationIcon = { BackButton(onBack) },
            actions = { IconButton({ dialog = "delete" }) { Icon(Icons.Outlined.Delete, stringResource(R.string.delete_page)) } },
            colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Black))
        HorizontalPager(pager, Modifier.weight(1f), key = { list.getOrNull(it)?.id ?: it }) { i ->
            val p = list.getOrNull(i) ?: return@HorizontalPager
            ZoomBox(Modifier.fillMaxSize()) { AsyncImage(a.files.page(p.processed), stringResource(R.string.page_n, i + 1), Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp)) {
            BarAction(Icons.Outlined.Crop, stringResource(R.string.crop_filter)) { if (page.edited) dialog = "redo" else onCrop(page) }
            BarAction(Icons.AutoMirrored.Outlined.RotateRight, stringResource(R.string.turn)) { ui.run(context.getString(R.string.saving)) { repo.turn(page, 90) } }
            BarAction(Icons.Outlined.Draw, stringResource(R.string.tool_sign)) { onSign(page.id) }
            BarAction(Icons.Outlined.AutoFixNormal, stringResource(R.string.tool_erase)) { onErase(page.id) }
        }
    }
    when (dialog) {
        "delete" -> ConfirmDialog(pluralStringResource(R.plurals.delete_pages, 1, 1), stringResource(R.string.delete_forever), stringResource(R.string.delete), true, { dialog = null }) { ui.run { if (repo.deletePages(docId, setOf(page.id))) onBack() } }
        "redo" -> ConfirmDialog(stringResource(R.string.redo_title), stringResource(R.string.redo_body), stringResource(R.string.go_on), false, { dialog = null }) { onCrop(page) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ExportSheet(docId: Long, title: String, first: Format, pages: Int, tool: Tool?, onClose: () -> Unit) {
    val a = app(); val ui = LocalUi.current; val context = LocalContext.current
    val a4Default by a.settings.a4.collectAsStateWithLifecycle()
    var format by rememberSaveable { mutableStateOf(first) }
    var quality by rememberSaveable { mutableStateOf(if (tool == Tool.COMPRESS) Quality.MEDIUM else Quality.FULL) }
    var a4 by rememberSaveable { mutableStateOf(a4Default) }
    var locked by rememberSaveable { mutableStateOf(tool == Tool.LOCK) }
    var password by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf<List<File>>(emptyList()) }
    val ok = format != Format.PDF || !locked || password.length >= 4

    fun make(then: suspend (List<File>) -> Unit) = ui.run(context.getString(R.string.preparing), R.string.failed_export) {
        val o = ExportOptions(format, quality, password.takeIf { locked && format == Format.PDF }, a4)
        then(a.exporter.export(docId, o) { ui.progress = it })
    }
    fun done(files: List<File>) { ui.say(context.getString(R.string.saved_size, Formatter.formatShortFileSize(context, files.sumOf { it.length() }))); onClose() }
    val mime = format.mime
    val saveOne = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data
        if (r.resultCode == Activity.RESULT_OK && uri != null) ui.run(failure = R.string.failed_save) { withContext(Dispatchers.IO) { context.copyInto(ready.single(), uri) }; done(ready) }
    }
    val saveMany = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree != null) ui.run(failure = R.string.failed_save) { withContext(Dispatchers.IO) { context.copyIntoFolder(ready, tree, mime) }; done(ready) }
    }

    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp, 0.dp, 24.dp, 24.dp), Arrangement.spacedBy(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (f in Format.entries) if (f != Format.LONG_IMAGE || pages > 1 || format == f) FilterChip(format == f, { format = f }, { Text(formatName(f)) })
            }
            if (format == Format.PDF || format == Format.IMAGES) {
                Text(stringResource(R.string.size), style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((q, n) in listOf(Quality.FULL to R.string.size_full, Quality.MEDIUM to R.string.size_medium, Quality.SMALL to R.string.size_small)) FilterChip(quality == q, { quality = q }, { Text(stringResource(n)) })
                }
            }
            if (format == Format.PDF) {
                SwitchRow(stringResource(R.string.a4), null, a4) { a4 = it }
                SwitchRow(stringResource(R.string.lock), null, locked) { locked = it }
                if (locked) OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.password)) }, singleLine = true,
                    supportingText = { Text(stringResource(R.string.password_hint)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
            if (format == Format.WORD || format == Format.EXCEL || format == Format.TEXT)
                Text(stringResource(if (format == Format.EXCEL) R.string.excel_note else R.string.ocr_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedButton({
                    make { files ->
                        ready = files
                        if (files.size == 1) saveOne.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, files[0].name))
                        else saveMany.launch(null)
                    }
                }, Modifier.weight(1f), enabled = ok) { Icon(Icons.Outlined.SaveAlt, null, Modifier.padding(end = 8.dp)); Text(stringResource(R.string.save_phone), maxLines = 1) }
                Button({ make { files -> context.shareFiles(files, mime); onClose() } }, Modifier.weight(1f), enabled = ok) { Icon(Icons.Outlined.IosShare, null, Modifier.padding(end = 8.dp)); Text(stringResource(R.string.share), maxLines = 1) }
            }
        }
    }
}

@Composable
private fun formatName(f: Format) = stringResource(when (f) {
    Format.PDF -> R.string.format_pdf; Format.IMAGES -> R.string.format_images; Format.LONG_IMAGE -> R.string.format_long
    Format.WORD -> R.string.format_word; Format.EXCEL -> R.string.format_excel; Format.TEXT -> R.string.format_text
})

@Composable
fun SwitchRow(title: String, body: String?, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Switch) { onChange(!on) }.padding(vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, onChange)
    }

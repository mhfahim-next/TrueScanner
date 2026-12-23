package com.truescanner.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMerge
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.SortByAlpha
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.truescanner.app.R
import com.truescanner.app.data.DocRepository
import com.truescanner.app.data.DocRow
import com.truescanner.app.data.FolderRow

@Composable
fun HomeScreen(padding: PaddingValues, scan: ScanViewModel, onSearch: () -> Unit, onTool: (Tool) -> Unit, onAllTools: () -> Unit, onDoc: (Long) -> Unit, onFiles: () -> Unit, onResume: () -> Unit) {
    val docs by app().repo.docs.collectAsStateWithLifecycle(null)
    var discarding by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 96.dp)) {
        item {
            Row(Modifier.padding(16.dp, 8.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(role = Role.Button, onClick = onSearch).padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Icon(Icons.Outlined.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.search_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (scan.unfinished > 0) item {
            Surface(Modifier.padding(16.dp, 8.dp).fillMaxWidth(), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.secondaryContainer) {
                Column(Modifier.padding(16.dp, 16.dp, 8.dp, 8.dp)) {
                    Text(stringResource(R.string.unfinished), style = MaterialTheme.typography.titleMedium)
                    Text(pluralStringResource(R.plurals.unfinished_body, scan.unfinished, scan.unfinished))
                    Row(Modifier.align(Alignment.End)) {
                        TextButton({ discarding = true }) { Text(stringResource(R.string.discard)) }
                        TextButton(onResume) { Text(stringResource(R.string.resume)) }
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(8.dp)) {
                ToolGrid(listOf(Tool.ID_CARD, Tool.IMPORT_IMAGES, Tool.IMPORT_PDF, Tool.TEXT, Tool.SIGN, Tool.MERGE, Tool.CODE), onAllTools, onTool)
            }
        }
        val list = docs
        if (list != null && list.isEmpty()) item {
            EmptyState(Icons.Outlined.DocumentScanner, stringResource(R.string.empty_title), stringResource(R.string.empty_body), Modifier.padding(top = 16.dp))
        }
        if (!list.isNullOrEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(stringResource(R.string.recent), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                    TextButton(onFiles) { Text(stringResource(R.string.view_all)) }
                }
            }
            items(list.take(8), { it.doc.id }) { row -> DocListItem(row, false, false, { onDoc(row.doc.id) }, { onDoc(row.doc.id) }) }
        }
    }
    if (discarding) ConfirmDialog(stringResource(R.string.discard_title), stringResource(R.string.discard_body), stringResource(R.string.discard), true, { discarding = false }) { scan.discard() }
}

/** All documents, one folder, or a document chooser for a tool. */
@Composable
fun FilesScreen(
    padding: PaddingValues, folderId: Long?, onDoc: (Long) -> Unit, onFolder: (Long) -> Unit,
    searching: Boolean = false, tool: Tool? = null, onBack: (() -> Unit)? = null,
) {
    val a = app(); val repo = a.repo; val settings = a.settings
    val ui = LocalUi.current; val context = LocalContext.current
    val docs by repo.docs.collectAsStateWithLifecycle(null)
    val folders by repo.folders.collectAsStateWithLifecycle(emptyList())
    val grid by settings.grid.collectAsStateWithLifecycle()
    val byName by settings.sortByName.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val inText by remember(query) { repo.docsWithText(query) }.collectAsStateWithLifecycle(emptyList())
    var picked by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    val merging = tool == Tool.MERGE
    val selecting = picked.isNotEmpty() || merging
    var dialog by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (searching) focus.requestFocus() }
    BackHandler(picked.isNotEmpty()) { picked = emptyList() }

    val q = DocRepository.normalise(query).lowercase()
    val shown = docs?.filter { r ->
        if (q.isNotEmpty()) DocRepository.normalise(r.doc.title).lowercase().contains(q) || r.doc.id in inText
        else if (tool != null || searching) true else r.doc.folderId == folderId
    }?.let { l -> if (byName) l.sortedBy { it.doc.title.lowercase() } else l }
    val folder = folders.firstOrNull { it.folder.id == folderId }
    val showFolders = folderId == null && q.isEmpty() && tool == null && !searching && !selecting

    fun toggle(id: Long) { picked = if (id in picked) picked - id else picked + id }
    fun open(id: Long) = if (selecting) toggle(id) else onDoc(id)
    fun merge() = ui.run(context.getString(R.string.merging)) {
        val ids = picked
        val id = repo.merge(ids, context.getString(R.string.merged_title, docs?.firstOrNull { it.doc.id == ids.first() }?.doc?.title ?: ""))
        picked = emptyList(); onDoc(id)
    }

    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (picked.isNotEmpty() && !merging) {
                IconButton({ picked = emptyList() }) { Icon(Icons.Filled.Close, stringResource(R.string.clear_selection)) }
                Text(pluralStringResource(R.plurals.selected, picked.size, picked.size), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (picked.size > 1) IconButton({ merge() }) { Icon(Icons.AutoMirrored.Outlined.CallMerge, stringResource(R.string.tool_merge)) }
                IconButton({ dialog = "move" }) { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, stringResource(R.string.move)) }
                IconButton({ dialog = "delete" }) { Icon(Icons.Outlined.Delete, stringResource(R.string.delete)) }
            } else {
                if (onBack != null) BackButton(onBack)
                if (tool != null || folder != null) Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(if (tool != null) stringResource(tool.label) else folder!!.folder.name, style = MaterialTheme.typography.titleLarge)
                    if (tool != null) Text(stringResource(if (merging) R.string.pick_many else R.string.pick_one), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else OutlinedTextField(query, { query = it }, Modifier.weight(1f).padding(horizontal = 8.dp).focusRequester(focus), singleLine = true, shape = RoundedCornerShape(28.dp),
                    placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1) }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = if (query.isEmpty()) null else ({ IconButton({ query = "" }) { Icon(Icons.Filled.Close, stringResource(R.string.clear)) } }))
                if (tool == null && !searching) {
                    IconButton({ settings.set(settings.grid, !grid) }) { Icon(if (grid) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView, stringResource(if (grid) R.string.as_list else R.string.as_grid)) }
                    Box {
                        var open by remember { mutableStateOf(false) }
                        IconButton({ open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more)) }
                        DropdownMenu(open, { open = false }) {
                            if (folder == null) DropdownMenuItem({ Text(stringResource(R.string.new_folder)) }, { open = false; dialog = "new" }, leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null) })
                            else {
                                DropdownMenuItem({ Text(stringResource(R.string.rename)) }, { open = false; dialog = "rename" }, leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) })
                                DropdownMenuItem({ Text(stringResource(R.string.delete_folder)) }, { open = false; dialog = "deleteFolder" }, leadingIcon = { Icon(Icons.Outlined.Delete, null) })
                            }
                            DropdownMenuItem({ Text(stringResource(if (byName) R.string.sort_date else R.string.sort_name)) }, { open = false; settings.set(settings.sortByName, !byName) }, leadingIcon = { Icon(Icons.Outlined.SortByAlpha, null) })
                        }
                    }
                }
            }
        }
        val bottom = PaddingValues(bottom = padding.calculateBottomPadding() + 96.dp)
        Box(Modifier.weight(1f)) {
            when {
                shown == null -> Unit
                shown.isEmpty() && !(showFolders && folders.isNotEmpty()) -> when {
                    q.isNotEmpty() -> EmptyState(Icons.Outlined.SearchOff, stringResource(R.string.no_match), stringResource(R.string.no_match_body))
                    folderId != null -> EmptyState(Icons.Outlined.Folder, stringResource(R.string.empty_folder), stringResource(R.string.empty_folder_body))
                    else -> EmptyState(Icons.Outlined.DocumentScanner, stringResource(R.string.empty_title), stringResource(R.string.empty_body))
                }
                grid && tool == null -> LazyVerticalGrid(GridCells.Adaptive(152.dp), Modifier.fillMaxSize().padding(horizontal = 8.dp), contentPadding = bottom) {
                    if (showFolders) items(folders, { "f${it.folder.id}" }, { GridItemSpan(maxLineSpan) }) { FolderItem(it) { onFolder(it.folder.id) } }
                    items(shown, { it.doc.id }) { r -> DocGridItem(r, selecting, r.doc.id in picked, { open(r.doc.id) }, { toggle(r.doc.id) }) }
                }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = bottom) {
                    if (showFolders) items(folders, { "f${it.folder.id}" }) { FolderItem(it) { onFolder(it.folder.id) } }
                    items(shown, { it.doc.id }) { r ->
                        DocListItem(r, selecting, r.doc.id in picked, { open(r.doc.id) }, { if (tool == null || merging) toggle(r.doc.id) else open(r.doc.id) },
                            badge = if (merging) "${picked.indexOf(r.doc.id) + 1}" else null)
                    }
                }
            }
            if (merging) Button({ merge() }, Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding() + 16.dp), enabled = picked.size > 1) {
                Text(stringResource(R.string.merge_n, picked.size))
            }
        }
    }

    val clear = { dialog = null }
    when (dialog) {
        "new" -> TextDialog(stringResource(R.string.new_folder), "", stringResource(R.string.name), onDismiss = clear) { n -> ui.run { repo.addFolder(n) } }
        "rename" -> TextDialog(stringResource(R.string.rename), folder?.folder?.name ?: "", stringResource(R.string.name), onDismiss = clear) { n -> ui.run { repo.renameFolder(folderId!!, n) } }
        "deleteFolder" -> ConfirmDialog(stringResource(R.string.delete_folder), stringResource(R.string.delete_folder_body), stringResource(R.string.delete), true, clear) { ui.run { repo.deleteFolder(folderId!!); onBack?.invoke() } }
        "delete" -> ConfirmDialog(pluralStringResource(R.plurals.delete_docs, picked.size, picked.size), stringResource(R.string.delete_forever), stringResource(R.string.delete), true, clear) { val ids = picked; picked = emptyList(); ui.run { repo.deleteDocs(ids) } }
        "move" -> MoveDialog(folders, clear) { f -> val ids = picked; picked = emptyList(); ui.run { repo.move(ids, f); ui.say(context.getString(R.string.moved)) } }
    }
}

@Composable
private fun FolderItem(row: FolderRow, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp, 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
    Box(Modifier.size(56.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(12.dp)), Alignment.Center) {
        Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
    }
    Column {
        Text(row.folder.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
        Text(pluralStringResource(R.plurals.docs, row.docs, row.docs), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun MoveDialog(folders: List<FolderRow>, onDismiss: () -> Unit, onPick: (Long?) -> Unit) {
    val repo = app().repo; val ui = LocalUi.current
    var naming by remember { mutableStateOf(false) }
    if (naming) { TextDialog(stringResource(R.string.new_folder), "", stringResource(R.string.name), onDismiss = { naming = false }) { n -> ui.run { val id = repo.addFolder(n); onDismiss(); onPick(id) } }; return }
    AlertDialog(onDismiss, confirmButton = { TextButton({ naming = true }) { Text(stringResource(R.string.new_folder)) } }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.move)) },
        text = {
            LazyColumn {
                item { ListItem({ Text(stringResource(R.string.no_folder)) }, Modifier.clickable { onDismiss(); onPick(null) }); HorizontalDivider() }
                items(folders) { f -> ListItem({ Text(f.folder.name) }, Modifier.clickable { onDismiss(); onPick(f.folder.id) }, leadingContent = { Icon(Icons.Outlined.Folder, null) }) }
            }
        })
}

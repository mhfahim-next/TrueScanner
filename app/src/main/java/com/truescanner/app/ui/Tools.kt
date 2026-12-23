package com.truescanner.app.ui

import androidx.annotation.StringRes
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMerge
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import androidx.compose.material.icons.outlined.AutoFixNormal
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.BrandingWatermark
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.ViewDay
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.truescanner.app.R

/** Everything the app can do. [onDoc] tools first ask which document to work on. */
enum class Tool(@StringRes val label: Int, val icon: ImageVector, val group: Int, val onDoc: Boolean = true) {
    SCAN(R.string.tool_scan, Icons.Outlined.DocumentScanner, 0, false),
    ID_CARD(R.string.tool_id, Icons.Outlined.Badge, 0, false),
    TEXT(R.string.tool_text, Icons.AutoMirrored.Outlined.TextSnippet, 0),
    CODE(R.string.tool_code, Icons.Outlined.QrCodeScanner, 0, false),
    IMPORT_IMAGES(R.string.tool_import_images, Icons.Outlined.PhotoLibrary, 1, false),
    IMPORT_PDF(R.string.tool_import_pdf, Icons.Outlined.PictureAsPdf, 1, false),
    WORD(R.string.tool_word, Icons.Outlined.Description, 2),
    EXCEL(R.string.tool_excel, Icons.Outlined.TableChart, 2),
    IMAGES(R.string.tool_images, Icons.Outlined.Image, 2),
    LONG_IMAGE(R.string.tool_long_image, Icons.Outlined.ViewDay, 2),
    SIGN(R.string.tool_sign, Icons.Outlined.Draw, 3),
    WATERMARK(R.string.tool_watermark, Icons.Outlined.BrandingWatermark, 3),
    ERASE(R.string.tool_erase, Icons.Outlined.AutoFixNormal, 3),
    MERGE(R.string.tool_merge, Icons.AutoMirrored.Outlined.CallMerge, 3),
    EXTRACT(R.string.tool_extract, Icons.Outlined.ContentCut, 3),
    REORDER(R.string.tool_reorder, Icons.Outlined.SwapVert, 3),
    LOCK(R.string.tool_lock, Icons.Outlined.Lock, 3),
    COMPRESS(R.string.tool_compress, Icons.Outlined.Compress, 3),
    PRINT(R.string.tool_print, Icons.Outlined.Print, 3);
}

private val groups = listOf(R.string.group_scan, R.string.group_import, R.string.group_convert, R.string.group_edit)

@Composable
fun ToolTile(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(4.dp, 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp)), Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ToolGrid(tools: List<Tool>, onAll: (() -> Unit)? = null, onTool: (Tool) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    for (row in tools.chunked(4)) Row(Modifier.fillMaxWidth()) {
        for (t in row) ToolTile(t.icon, stringResource(t.label), Modifier.weight(1f)) { onTool(t) }
        if (onAll != null && row.size < 4) ToolTile(Icons.Outlined.Widgets, stringResource(R.string.all_tools), Modifier.weight(1f), onAll)
        repeat(4 - row.size - if (onAll != null) 1 else 0) { Box(Modifier.weight(1f)) }
    }
}

@Composable
fun ToolsScreen(padding: PaddingValues, onTool: (Tool) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = 8.dp).padding(bottom = 96.dp)) {
        groups.forEachIndexed { g, title ->
            Text(stringResource(title), Modifier.padding(8.dp, 16.dp, 8.dp, 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            ToolGrid(Tool.entries.filter { it.group == g }, onTool = onTool)
        }
    }
}

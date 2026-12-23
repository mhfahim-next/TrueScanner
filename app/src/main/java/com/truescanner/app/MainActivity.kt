package com.truescanner.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.truescanner.app.ui.BusyCover
import com.truescanner.app.ui.CameraScreen
import com.truescanner.app.ui.CodeScreen
import com.truescanner.app.ui.CropScreen
import com.truescanner.app.ui.DocScreen
import com.truescanner.app.ui.EraseScreen
import com.truescanner.app.ui.FilesScreen
import com.truescanner.app.ui.FilterScreen
import com.truescanner.app.ui.HomeScreen
import com.truescanner.app.ui.LocalUi
import com.truescanner.app.ui.PageScreen
import com.truescanner.app.ui.ScanMode
import com.truescanner.app.ui.ScanViewModel
import com.truescanner.app.ui.ScannerTheme
import com.truescanner.app.ui.SettingsScreen
import com.truescanner.app.ui.SignScreen
import com.truescanner.app.ui.TextScreen
import com.truescanner.app.ui.Tool
import com.truescanner.app.ui.ToolsScreen
import com.truescanner.app.ui.Ui

class MainActivity : ComponentActivity() {
    private val scan: ScanViewModel by viewModels()
    private var shared by mutableStateOf<List<Uri>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) receive(intent)
        setContent { ScannerTheme { Surface(Modifier.fillMaxSize()) { Root(scan, shared) { shared = emptyList() } } } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); receive(intent) }

    /** Pictures or a PDF sent here from another app's share sheet. */
    private fun receive(i: Intent) {
        shared = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
    }
}

private fun NavHostController.openDoc(id: Long, tool: Tool? = null) =
    navigate("doc/$id?tool=${tool?.name ?: ""}") { popUpTo("main") }

/** Never leaves the first screen, however fast someone taps back; doing so would leave an empty window. */
private fun NavHostController.back() { if (previousBackStackEntry != null) popBackStack() }

@Composable
private fun Root(scan: ScanViewModel, shared: List<Uri>, onTaken: () -> Unit) {
    val nav = rememberNavController()
    val context = LocalContext.current; val app = context.applicationContext as App
    val snackbar = remember { SnackbarHostState() }
    // Lives as long as the scan does, so turning the phone does not abandon a save halfway.
    val ui = remember { Ui(scan.viewModelScope, snackbar, context) }

    fun title(uri: Uri) = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }?.substringBeforeLast('.')?.ifBlank { null } ?: app.settings.automaticTitle()
    fun importPdf(uri: Uri) = ui.run(context.getString(R.string.importing), R.string.failed_pdf) { nav.openDoc(app.repo.importPdf(uri, title(uri))) }
    fun importImages(uris: List<Uri>) = ui.run(context.getString(R.string.importing), R.string.failed_import) {
        scan.start(ScanMode.DOCUMENT)
        val failed = scan.addAll(uris) { ui.progress = it }
        if (failed > 0) ui.say(context.resources.getQuantityString(R.plurals.skipped, failed, failed))
        nav.navigate("crop") { popUpTo("main") }
    }
    val images = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { if (it.isNotEmpty()) importImages(it) }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::importPdf) }
    LaunchedEffect(shared) {
        if (shared.isEmpty()) return@LaunchedEffect
        val uris = shared; onTaken()
        if (context.contentResolver.getType(uris[0]) == "application/pdf") importPdf(uris[0]) else importImages(uris)
    }
    fun use(tool: Tool) {
        when (tool) {
            Tool.SCAN -> { scan.start(ScanMode.DOCUMENT); nav.navigate("camera") }
            Tool.ID_CARD -> { scan.start(ScanMode.ID_CARD); nav.navigate("camera") }
            Tool.CODE -> nav.navigate("code")
            Tool.IMPORT_IMAGES -> images.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            Tool.IMPORT_PDF -> pdf.launch(arrayOf("application/pdf"))
            else -> nav.navigate("pick/${tool.name}")
        }
    }

    CompositionLocalProvider(LocalUi provides ui) {
        Box(Modifier.fillMaxSize()) {
            NavHost(nav, "main") {
                composable("main") { Main(scan, nav, ::use) }
                composable("search") { FilesPage(nav, searching = true) }
                composable("folder/{id}") { FilesPage(nav, folder = it.arguments!!.getString("id")!!.toLong()) }
                composable("pick/{tool}") { e -> FilesPage(nav, tool = Tool.valueOf(e.arguments!!.getString("tool")!!)) }
                composable("camera") { CameraScreen(scan, { nav.back() }) { nav.navigate("crop") } }
                composable("code") { CodeScreen { nav.back() } }
                composable("crop") { CropScreen(scan, { nav.back() }) { nav.navigate("filter") } }
                composable("filter") {
                    FilterScreen(scan, { nav.back() }) { id ->
                        // Back to the document if the scan started from one, otherwise on to the new document.
                        if (!nav.popBackStack("doc/{id}?tool={tool}", false)) nav.openDoc(id)
                    }
                }
                composable("doc/{id}?tool={tool}") { e ->
                    val id = e.arguments!!.getString("id")!!.toLong()
                    val tool = e.arguments!!.getString("tool")?.takeIf { it.isNotEmpty() }?.let(Tool::valueOf)
                    DocScreen(id, tool, { nav.back() }, { nav.navigate("page/$id/$it") },
                        { scan.start(ScanMode.DOCUMENT, into = id); nav.navigate("camera") },
                        { nav.navigate("text/$id") }, { nav.navigate("sign/$it") }, { nav.navigate("erase/$it") }, { nav.openDoc(it) })
                }
                composable("page/{id}/{start}") { e ->
                    PageScreen(e.arguments!!.getString("id")!!.toLong(), e.arguments!!.getString("start")!!.toInt(), { nav.back() },
                        { scan.startRedo(it); nav.navigate("crop") }, { nav.navigate("sign/$it") }, { nav.navigate("erase/$it") })
                }
                composable("text/{id}") { e -> TextScreen(e.arguments!!.getString("id")!!.toLong()) { nav.back() } }
                composable("sign/{id}") { e -> SignScreen(e.arguments!!.getString("id")!!.toLong()) { nav.back() } }
                composable("erase/{id}") { e -> EraseScreen(e.arguments!!.getString("id")!!.toLong()) { nav.back() } }
                composable("settings") { SettingsScreen { nav.back() } }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp))
            ui.busy?.let { BusyCover(it, ui.progress) }
        }
    }
}

@Composable
private fun FilesPage(nav: NavHostController, folder: Long? = null, tool: Tool? = null, searching: Boolean = false) = Scaffold { pad ->
    FilesScreen(pad, folder, { id ->
        when {
            tool == Tool.TEXT -> nav.navigate("text/$id") { popUpTo("main") }
            tool != null && tool != Tool.MERGE -> nav.openDoc(id, tool)
            tool == Tool.MERGE -> nav.openDoc(id)
            else -> nav.navigate("doc/$id?tool=")
        }
    }, {}, searching, tool) { nav.back() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Main(scan: ScanViewModel, nav: NavHostController, use: (Tool) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    androidx.activity.compose.BackHandler(tab != 0) { tab = 0 }
    Scaffold(
        topBar = {
            if (tab != 1) TopAppBar({ Text(stringResource(if (tab == 0) R.string.app_name else R.string.tools), fontWeight = FontWeight.SemiBold) },
                actions = { IconButton({ nav.navigate("settings") }) { Icon(Icons.Outlined.Settings, stringResource(R.string.settings)) } })
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                val tabs = listOf(Triple(R.string.home, Icons.Filled.Home, Icons.Outlined.Home), Triple(R.string.files, Icons.Filled.Folder, Icons.Outlined.Folder), Triple(R.string.tools, Icons.Filled.Widgets, Icons.Outlined.Widgets))
                tabs.forEachIndexed { i, (name, on, off) -> NavigationBarItem(tab == i, { tab = i }, { Icon(if (tab == i) on else off, null) }, label = { Text(stringResource(name)) }) }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton({ use(Tool.SCAN) }, containerColor = MaterialTheme.colorScheme.tertiary, contentColor = MaterialTheme.colorScheme.onTertiary) {
                Icon(Icons.Filled.PhotoCamera, null, Modifier.padding(end = 12.dp)); Text(stringResource(R.string.scan))
            }
        },
    ) { pad ->
        when (tab) {
            0 -> HomeScreen(pad, scan, { nav.navigate("search") }, use, { tab = 2 }, { nav.navigate("doc/$it?tool=") }, { tab = 1 }) { nav.navigate("crop") }
            1 -> FilesScreen(pad, null, { nav.navigate("doc/$it?tool=") }, { nav.navigate("folder/$it") })
            else -> ToolsScreen(pad, use)
        }
    }
}

package io.github.muhammadhanzala103.sadaa.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.SadaaApp
import io.github.muhammadhanzala103.sadaa.data.AppLanguage
import io.github.muhammadhanzala103.sadaa.data.AppSettings
import kotlinx.coroutines.launch

/** Where the user is. The four first ones have a button at the bottom. */
enum class Page { Record, Library, Studio, Settings, Player, Editor, Clean, Trash }

/** One step of the way through the app, as text so that Android can keep it. */
class Navigator(private val steps: List<String>, private val set: (List<String>) -> Unit) {
    val page: Page get() = Page.valueOf(steps.last().substringBefore(':'))
    val id: Long get() = steps.last().substringAfter(':', "0").toLong()
    val key: String get() = steps.last()
    val canGoBack: Boolean get() = steps.size > 1

    fun tab(page: Page) = set(if (page == Page.Record) listOf(page.name) else listOf(Page.Record.name, page.name))
    fun open(page: Page, id: Long = 0) = set(steps + "${page.name}:$id")
    fun back() = set(steps.dropLast(1).ifEmpty { listOf(Page.Record.name) })

    /** Shows a finished recording; going back leads to the list, not into the tool that made it. */
    fun showRecording(id: Long) = set(listOf(Page.Record.name, Page.Library.name, "${Page.Player.name}:$id"))
}

@Composable
fun AppRoot(app: SadaaApp, settings: AppSettings, recordNow: Boolean, onRecordHandled: () -> Unit, onLanguageChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var steps by rememberSaveable { mutableStateOf(listOf(Page.Record.name)) }
    val navigator = Navigator(steps) { steps = it }
    var info by remember { mutableStateOf<InfoText?>(null) }
    var refused by remember { mutableStateOf(false) }
    val recording by app.recorder.state.collectAsStateWithLifecycle()

    val setLanguage = { language: AppLanguage ->
        if (language != app.preferences.value.language) {
            app.preferences.update { it.copy(language = language) }
            app.createChannels()
            onLanguageChanged()
        }
    }

    val begin = { app.recorder.start(app.preferences.value.recordSettings(), app.preferences.value.selected) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        if (answers[Manifest.permission.RECORD_AUDIO] == true) begin()
        // Android asks only twice; after that only its settings help.
        else if (!ActivityCompat.shouldShowRequestPermissionRationale(context as Activity, Manifest.permission.RECORD_AUDIO)) refused = true
    }
    val record = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            begin()
        } else {
            permissions.launch(
                buildList {
                    add(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                }.toTypedArray(),
            )
        }
    }

    if (!settings.welcomed) {
        WelcomePage(settings.language, setLanguage) { app.preferences.update { it.copy(welcomed = true) } }
        return
    }

    LaunchedEffect(recordNow) {
        if (recordNow) {
            onRecordHandled()
            navigator.tab(Page.Record)
            if (!app.recorder.state.value.busy) record()
        }
    }

    val rescued = stringResource(R.string.rescued)
    LaunchedEffect(Unit) { if (app.ready.await() > 0 && savedOnce(app)) snackbar.showSnackbar(rescued) }

    // A finished recording opens by itself, so it can be heard, named and shared at once.
    LaunchedEffect(recording.savedId) {
        recording.savedId?.let {
            app.recorder.acknowledge()
            navigator.showRecording(it)
        }
    }

    BackHandler(navigator.canGoBack) { navigator.back() }

    val states = rememberSaveableStateHolder()
    CompositionLocalProvider(LocalInfo provides { info = it }) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    listOf(
                        Triple(Page.Record, Icons.Mic, R.string.nav_record),
                        Triple(Page.Library, Icons.List, R.string.nav_library),
                        Triple(Page.Studio, Icons.Sliders, R.string.nav_studio),
                        Triple(Page.Settings, Icons.Settings, R.string.nav_settings),
                    ).forEach { (page, icon, label) ->
                        val current = when (navigator.page) {
                            Page.Player, Page.Editor, Page.Clean, Page.Trash -> Page.Library
                            else -> navigator.page
                        }
                        NavigationBarItem(
                            selected = page == current, onClick = { navigator.tab(page) },
                            icon = { Icon(icon, null) }, label = { BarLabel(stringResource(label)) },
                        )
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
                    states.SaveableStateProvider(navigator.key) {
                        val say: (String) -> Unit = { text -> scope.launch { snackbar.showSnackbar(text) } }
                        when (navigator.page) {
                            Page.Record -> RecordPage(app, settings, recording, setLanguage, onRecord = record, onStudio = { navigator.tab(Page.Studio) })
                            Page.Library -> LibraryPage(app, navigator, snackbar)
                            Page.Studio -> StudioPage(app, settings, recording)
                            Page.Settings -> SettingsPage(app, settings, setLanguage)
                            Page.Player -> PlayerPage(app, navigator, navigator.id, say)
                            Page.Editor -> EditorPage(app, navigator, navigator.id, say)
                            Page.Clean -> CleanPage(app, navigator, navigator.id, say)
                            Page.Trash -> TrashPage(app, navigator)
                        }
                    }
                }
            }
        }
        info?.let { InfoSheet(it) { info = null } }
    }

    if (refused) {
        ConfirmDialog(
            stringResource(R.string.permission_title), stringResource(R.string.permission_text), stringResource(R.string.open_settings),
            onClose = { refused = false },
        ) { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
    }
}

/** Four names have to fit beside each other, so they do not grow with the letter size of the phone; the pages do. */
@Composable
private fun BarLabel(text: String) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1f))) {
        Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

private var told = false

/** The page is built anew when the phone is turned; the message about a rescue should come only once. */
private fun savedOnce(@Suppress("UNUSED_PARAMETER") app: SadaaApp): Boolean = !told.also { told = true }

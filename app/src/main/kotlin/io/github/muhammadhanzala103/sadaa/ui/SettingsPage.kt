package io.github.muhammadhanzala103.sadaa.ui

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.muhammadhanzala103.sadaa.BuildConfig
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.SadaaApp
import io.github.muhammadhanzala103.sadaa.data.AppLanguage
import io.github.muhammadhanzala103.sadaa.data.AppSettings
import io.github.muhammadhanzala103.sadaa.data.AppTheme
import io.github.muhammadhanzala103.sadaa.engine.Native

@Composable
fun SettingsPage(app: SadaaApp, settings: AppSettings, onLanguage: (AppLanguage) -> Unit) {
    val context = LocalContext.current
    val keep = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    val release = {
        val old = app.preferences.value.backupFolder
        if (old.isNotEmpty()) runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), keep) }
    }
    val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            release()
            runCatching { context.contentResolver.takePersistableUriPermission(uri, keep) }
                .onSuccess { app.preferences.update { it.copy(backupFolder = uri.toString()) } }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageHeader(stringResource(R.string.nav_settings))
        Card {
            Choice(stringResource(R.string.language), languages(), settings.language, onSelect = onLanguage)
            Choice(
                stringResource(R.string.theme),
                listOf(AppTheme.System to stringResource(R.string.theme_system), AppTheme.Light to stringResource(R.string.theme_light), AppTheme.Dark to stringResource(R.string.theme_dark)),
                settings.theme,
            ) { v -> app.preferences.update { it.copy(theme = v) } }
        }

        SectionTitle(stringResource(R.string.recording))
        Card {
            SwitchRow(stringResource(R.string.calls), settings.pauseForCalls, { v -> app.preferences.update { it.copy(pauseForCalls = v) } }, stringResource(R.string.calls_text))
            SwitchRow(stringResource(R.string.screen_on), settings.keepScreenOn, { v -> app.preferences.update { it.copy(keepScreenOn = v) } }, stringResource(R.string.screen_on_text))
        }

        SectionTitle(stringResource(R.string.backup_folder))
        Card {
            Text(
                if (settings.backupFolder.isEmpty()) stringResource(R.string.backup_folder_off)
                else stringResource(if (app.library.backupFailed) R.string.backup_failed else R.string.backup_folder_on, remember(settings.backupFolder) { folderName(settings.backupFolder) }),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyLarge,
            )
            ActionRow(Icons.Folder, stringResource(R.string.backup_choose)) { runCatching { chooseFolder.launch(null) } }
            if (settings.backupFolder.isNotEmpty()) {
                ActionRow(Icons.Close, stringResource(R.string.backup_stop)) {
                    release()
                    app.preferences.update { it.copy(backupFolder = "") }
                }
            }
        }

        SectionTitle(stringResource(R.string.about))
        Card {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.titleMedium)
                Text(remember { runCatching { Native.opusVersion() }.getOrDefault("") }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.about_text), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.credits), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.credits_text), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** "primary:Music/Backup" becomes "Music/Backup". */
private fun folderName(uri: String): String =
    runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(uri)).substringAfter(':').ifEmpty { "/" } }.getOrDefault(uri)

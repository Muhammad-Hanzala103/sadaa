package io.github.muhammadhanzala103.sadaa.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.util.UUID

enum class AppLanguage(val tag: String) { English("en"), RomanUrdu("ur-Latn") }

enum class AppTheme { System, Light, Dark }

@Serializable
data class AppSettings(
    val language: AppLanguage = AppLanguage.English,
    val theme: AppTheme = AppTheme.System,
    val welcomed: Boolean = false,
    /** Id of a [Mode], [CUSTOM], or the id of a [SavedPreset]. */
    val selected: String = Mode.Auto.id,
    val custom: RecordSettings = Mode.Voice.settings,
    val presets: List<SavedPreset> = emptyList(),
    /** Address of the wanted microphone, empty for the choice of the phone. */
    val microphone: String = "",
    val pauseForCalls: Boolean = true,
    val keepScreenOn: Boolean = false,
    /** Folder that gets a copy of every new recording, empty for none. */
    val backupFolder: String = "",
    val playbackSpeed: Float = 1f,
) {
    fun recordSettings(id: String = selected): RecordSettings =
        Mode.of(id)?.settings ?: presets.firstOrNull { it.id == id }?.settings ?: custom

    companion object {
        const val CUSTOM = "custom"
    }
}

/** All settings in one value, kept in one place. */
class Preferences(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val flow: StateFlow<AppSettings> = state.asStateFlow()
    val value: AppSettings get() = state.value

    @Synchronized
    fun update(change: (AppSettings) -> AppSettings) {
        val new = change(state.value)
        if (new == state.value) return
        state.value = new
        store.edit { putString(KEY, AppJson.encodeToString(new)) }
    }

    /** Changes the settings of "My settings" and selects them. */
    fun updateCustom(change: (RecordSettings) -> RecordSettings) =
        update { it.copy(custom = change(it.custom), selected = AppSettings.CUSTOM) }

    fun savePreset(name: String) = update {
        val preset = SavedPreset(UUID.randomUUID().toString(), name, it.custom)
        it.copy(presets = it.presets + preset, selected = preset.id)
    }

    fun deletePreset(id: String) = update {
        it.copy(presets = it.presets.filterNot { p -> p.id == id }, selected = if (it.selected == id) Mode.Auto.id else it.selected)
    }

    // Settings that cannot be read, for example from a newer version, must not keep the app from starting.
    private fun read(): AppSettings =
        store.getString(KEY, null)?.let { runCatching { AppJson.decodeFromString<AppSettings>(it) }.getOrNull() } ?: AppSettings()

    private companion object {
        const val KEY = "all"
    }
}

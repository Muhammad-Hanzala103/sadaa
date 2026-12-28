package io.github.muhammadhanzala103.sadaa

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.muhammadhanzala103.sadaa.ui.AppRoot
import io.github.muhammadhanzala103.sadaa.ui.SadaaTheme
import io.github.muhammadhanzala103.sadaa.ui.isDark
import java.util.Locale

class MainActivity : ComponentActivity() {
    /** Set by the tile and the shortcut: record at once. */
    private var recordNow by mutableStateOf(false)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        applyOverrideConfiguration(
            Configuration().apply {
                fontScale = 0f // Zero means: leave the size that the user chose for the phone.
                setLocale(Locale.forLanguageTag(SadaaApp.of(base).preferences.value.language.tag))
                setLayoutDirection(Locale.ENGLISH)
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) recordNow = intent.action == ACTION_RECORD
        val app = SadaaApp.of(this)
        setContent {
            val settings by app.preferences.flow.collectAsStateWithLifecycle()
            val dark = isDark(settings.theme)
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(style, style)
            }
            SadaaTheme(dark) {
                AppRoot(app, settings, recordNow, onRecordHandled = { recordNow = false }, onLanguageChanged = ::recreate)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == ACTION_RECORD) recordNow = true
    }

    companion object {
        const val ACTION_RECORD = "io.github.muhammadhanzala103.sadaa.RECORD"
    }
}

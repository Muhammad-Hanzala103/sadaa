package io.github.muhammadhanzala103.sadaa.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.data.AppLanguage

/** Shown once: the language first, because everything after it has to be readable. */
@Composable
fun WelcomePage(language: AppLanguage, onLanguage: (AppLanguage) -> Unit, onStart: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.size(24.dp))
        Image(
            painterResource(R.drawable.ic_launcher_foreground), null,
            Modifier.size(96.dp).clip(MaterialTheme.shapes.extraLarge).background(colorResource(R.color.icon_back)),
        )
        Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground)
        Text(stringResource(R.string.welcome_text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(8.dp))
        Card {
            Choice(stringResource(R.string.welcome_language), languages(), language, onSelect = onLanguage)
        }
        Button(onStart, Modifier.fillMaxWidth().heightIn(min = 60.dp), shape = MaterialTheme.shapes.large) {
            Text(stringResource(R.string.welcome_start), style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
fun languages() = listOf(AppLanguage.English to stringResource(R.string.language_english), AppLanguage.RomanUrdu to stringResource(R.string.language_roman))

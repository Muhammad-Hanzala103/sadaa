package io.github.muhammadhanzala103.sadaa

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.muhammadhanzala103.sadaa.data.AppLanguage
import io.github.muhammadhanzala103.sadaa.data.AppTheme
import io.github.muhammadhanzala103.sadaa.data.Bookmark
import io.github.muhammadhanzala103.sadaa.data.EncoderSetting
import io.github.muhammadhanzala103.sadaa.data.Library
import io.github.muhammadhanzala103.sadaa.data.RecordSettings
import io.github.muhammadhanzala103.sadaa.engine.Native
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/** Runs the real app on the computer: every page, in both languages, light and dark, with the real engine. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-xxhdpi")
class AppTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: SadaaApp get() = ApplicationProvider.getApplicationContext()

    @Before
    fun engine() = assumeTrue("Needs an engine for this computer", System.getProperty("sadaa.engine") == "true")

    /** Puts an invented recording into the library, in the same way as the recorder does. */
    private fun record(title: String, seconds: Int, folder: String = "", marks: List<Bookmark> = emptyList(), createdAt: Long = 1_798_000_000_000): Long =
        wait { make(title, seconds, folder, marks, createdAt) }

    private suspend fun make(title: String, seconds: Int, folder: String = "", marks: List<Bookmark> = emptyList(), createdAt: Long = 1_798_000_000_000): Long {
        val draft = app.library.Draft(Library.Note(title, createdAt, folder))
        val handle = Native.recorderCreate(RecordSettings(encoder = EncoderSetting()).toEngineJson(title), draft.sound.path, null)
        val status = FloatArray(Native.STATUS_SIZE)
        val block = FloatArray(480)
        for (b in 0 until seconds * 100) {
            for (i in block.indices) {
                val t = (b * 480 + i) / 48_000.0
                // Syllables, sentences and pauses, roughly as somebody who speaks.
                val loud = (0.55 + 0.45 * sin(2 * PI * 3.1 * t)) * (0.6 + 0.4 * sin(2 * PI * 0.37 * t)) * if (sin(2 * PI * 0.11 * t) > -0.75) 1.0 else 0.04
                block[i] = (0.4 * loud * (sin(2 * PI * 140 * t) + 0.5 * sin(2 * PI * 280 * t) + 0.3 * sin(2 * PI * 1220 * t))).toFloat()
            }
            Native.recorderWrite(handle, block, 480, status)
        }
        val length = Native.recorderFinish(handle, draft.wave.path)
        return draft.keep(length, marks, "")
    }

    /** Waits for work that itself needs the main thread, which `runBlocking` would hold up for ever. */
    private fun <T> wait(work: suspend CoroutineScope.() -> T): T {
        val result = CoroutineScope(Dispatchers.IO).async(block = work)
        compose.waitUntil(60_000) {
            shadowOf(Looper.getMainLooper()).idle()
            result.isCompleted
        }
        return runBlocking { result.await() }
    }

    private fun open(language: AppLanguage = AppLanguage.English, theme: AppTheme = AppTheme.Light): ActivityScenario<MainActivity> {
        app.preferences.update { it.copy(welcomed = true, language = language, theme = theme) }
        return ActivityScenario.launch(MainActivity::class.java)
    }

    /** With `sadaa.screenshots` in local.properties the page is also kept as a picture. */
    private fun ActivityScenario<MainActivity>.picture(name: String) {
        compose.waitForIdle()
        val folder = System.getProperty("sadaa.screenshots") ?: return
        onActivity { activity ->
            val view = activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(folder).mkdirs()
            File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun text(id: Int, vararg values: Any) = SadaaApp.localized(app).getString(id, *values)

    private fun waitForText(value: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(value, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `welcome page lets choose the language`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.picture("welcome")
            tap("Roman Urdu")
            compose.waitForIdle()
            assertEquals(AppLanguage.RomanUrdu, app.preferences.value.language)
            waitForText("Shuru karein")
            tap("Shuru karein")
            waitForText("Kya record karna hai?")
        }
    }

    private fun tap(value: String, scroll: Boolean = false) {
        waitForText(value)
        compose.onNodeWithText(value).run { if (scroll) performScrollTo() else this }.performClick()
        compose.waitForIdle()
    }

    private fun allPages(language: AppLanguage, theme: AppTheme) {
        val end = "-${language.tag}-${theme.name.lowercase()}"
        record("Biology, chapter 4", 40, "University", listOf(Bookmark(12_000, "Cell membrane"), Bookmark(27_000)))
        record("Shopping list", 9, createdAt = 1_798_100_000_000)
        val trashed = record("Old test", 5)
        wait { app.library.trash(listOf(trashed)) }
        open(language, theme).use { scenario ->
            waitForText(text(R.string.choose_mode))
            scenario.picture("record$end")

            compose.onAllNodesWithContentDescription(text(R.string.info_about, text(R.string.m_auto))).onFirst().performClick()
            waitForText(text(R.string.m_auto_what))
            compose.onNodeWithText(text(R.string.info_when)).assertExists()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

            tap(text(R.string.nav_library))
            waitForText("Biology, chapter 4")
            compose.onNodeWithText("Old test").assertDoesNotExist()
            scenario.picture("library$end")
            compose.onNodeWithContentDescription(text(R.string.trash)).performClick()
            waitForText("Old test")
            compose.onNodeWithText(text(R.string.days_left, 30)).assertExists()
            scenario.picture("trash$end")
            compose.onNodeWithContentDescription(text(R.string.back)).performClick()

            tap("Biology, chapter 4")
            waitForText("Cell membrane")
            compose.waitUntil(10_000) { app.player.state.value.durationMs > 0 }
            app.player.seek(16_000)
            compose.waitUntil(10_000) { app.player.state.value.positionMs in 15_900..16_100 }
            scenario.picture("player$end")
            tap(text(R.string.edit), scroll = true)
            waitForText(text(R.string.editor_hint))
            scenario.picture("editor$end")
            compose.onNodeWithContentDescription(text(R.string.back)).performClick()
            tap(text(R.string.clean), scroll = true)
            waitForText(text(R.string.clean_text))
            scenario.picture("clean$end")

            tap(text(R.string.nav_studio))
            waitForText(text(R.string.quality))
            scenario.picture("studio$end")
            compose.onNodeWithText(text(R.string.f_limiter)).performScrollTo()
            scenario.picture("filters$end")
            tap(text(R.string.nav_settings))
            waitForText(text(R.string.about))
            scenario.picture("settings$end")
        }
    }

    @Test
    fun `all pages in English and light`() = allPages(AppLanguage.English, AppTheme.Light)

    @Test
    fun `all pages in Roman Urdu and dark`() = allPages(AppLanguage.RomanUrdu, AppTheme.Dark)

    @Test
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.5f)
    fun `all pages on a small phone with large letters`() = allPages(AppLanguage.RomanUrdu, AppTheme.Light)

    @Test
    fun `deleting for good asks first and then does it every time`() {
        val ids = (1..6).map { record("Old $it", 1) }
        val files = wait { ids.map { app.library.sound(app.library.get(it)!!) } }
        wait { app.library.trash(ids) }
        open().use {
            tap(text(R.string.nav_library))
            compose.onNodeWithContentDescription(text(R.string.trash)).performClick()
            for (left in ids.size downTo 1) {
                waitForText(text(R.string.trash_text))
                compose.waitUntil(10_000) { wait { app.library.trash.first().size } == left }
                val bins = compose.onAllNodesWithContentDescription(text(R.string.delete_forever))
                bins.onFirst().performClick()
                waitForText(text(R.string.delete_forever_text))
                tap(text(R.string.cancel))
                assertEquals(left, wait { app.library.trash.first().size })
                bins.onFirst().performClick()
                waitForText(text(R.string.delete_forever_text))
                compose.onAllNodesWithText(text(R.string.delete_forever)).onLast().performClick()
                compose.waitUntil(10_000) { wait { app.library.trash.first().size } == left - 1 }
            }
            waitForText(text(R.string.trash_empty))
        }
        assertTrue(files.none { it.exists() })
    }

    @Test
    fun `keeping a part makes a new recording and leaves the old one`() {
        val id = record("Talk", 20)
        open().use {
            tap(text(R.string.nav_library))
            waitForText("Talk")
            tap("Talk")
            tap(text(R.string.edit), scroll = true)
            waitForText(text(R.string.editor_hint))
            // Fifty times a tenth of a second.
            repeat(50) { compose.onAllNodesWithText("+0.1 s").onFirst().performClick() }
            tap(text(R.string.editor_keep), scroll = true)
            waitForText("Talk (part)")
        }
        val all = wait { app.library.recordings.first() }
        assertEquals(20_000L, all.single { it.id == id }.durationMs)
        assertEquals(15_000.0, all.single { it.title == "Talk (part)" }.durationMs.toDouble(), 20.0)
    }

    @Test
    fun `render cleans, joins and reports progress`() = wait {
        val a = app.library.get(make("A", 6))!!
        val b = app.library.get(make("B", 4))!!
        var last = 0f
        val parts = listOf(Library.Part(app.library.sound(a).path), Library.Part(app.library.sound(b).path))
        val id = app.library.render(Library.Job(parts, fadeInMs = 500, normalize = true, encoder = app.library.encoderFor(a)), "A and B", "") { last = it; true }
        assertEquals(10_000.0, app.library.get(id)!!.durationMs.toDouble(), 30.0)
        assertTrue(last > 0.9f)
        val stopped = runCatching { app.library.render(Library.Job(parts), "never", "") { false } }
        assertTrue(stopped.isFailure)
        assertTrue(app.library.recordings.first().none { it.title == "never" })
    }

    @Test
    fun `a recording that was cut off is rescued with its marks`() = wait {
        app.ready.await()
        val draft = app.library.Draft(Library.Note("Interrupted", 1_798_000_000_000))
        draft.save(listOf(Bookmark(1000, "here")))
        val handle = Native.recorderCreate(RecordSettings().toEngineJson("Interrupted"), draft.sound.path, null)
        val status = FloatArray(Native.STATUS_SIZE)
        repeat(1000) { Native.recorderWrite(handle, FloatArray(480) { i -> 0.2f * sin(i * 0.05f) }, 480, status) }
        // The phone goes off here: nobody closes the file. A copy stands for what is left on the storage.
        val left = draft.sound.readBytes()
        Native.recorderFinish(handle, draft.wave.path)
        draft.sound.writeBytes(left.copyOf(left.size - 7))
        draft.wave.delete()

        assertEquals(1, app.library.tidyUp())
        val rescued = app.library.recordings.first().single { it.title == "Interrupted" }
        assertTrue("${rescued.durationMs}", rescued.durationMs in 7_900..10_000)
        assertEquals("here", rescued.bookmarks.single().text)
    }

    @Test
    fun `recycle bin keeps for 30 days and not longer`() = wait {
        app.ready.await()
        val id = make("Gone", 2)
        val file = app.library.sound(app.library.get(id)!!)
        app.library.trash(listOf(id))
        val day = 24L * 3600 * 1000
        app.library.tidyUp(System.currentTimeMillis() + 29 * day)
        assertTrue(file.exists())
        app.library.tidyUp(System.currentTimeMillis() + 31 * day)
        assertEquals(null, app.library.get(id))
        assertTrue(!file.exists())
    }
}

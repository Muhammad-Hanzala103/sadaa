package io.github.muhammadhanzala103.sadaa.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import io.github.muhammadhanzala103.sadaa.engine.Native
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * All recordings: their files and what is known about them.
 *
 * A running recording lies in `active/` with a small note beside it. Only when it is finished does it move
 * to `recordings/` and into the database. Whatever is still in `active/` at the next start was cut short,
 * and is rescued from there.
 */
class Library(private val context: Context, private val dao: RecordingDao, private val preferences: Preferences) {
    private val folder = File(context.filesDir, "recordings").apply { mkdirs() }
    private val active = File(context.filesDir, "active").apply { mkdirs() }
    private val work = File(context.cacheDir, "work")

    val recordings: Flow<List<Recording>> = dao.library()
    val trash: Flow<List<Recording>> = dao.trash()

    fun watch(id: Long): Flow<Recording?> = dao.watch(id)
    suspend fun get(id: Long): Recording? = dao.byIds(listOf(id)).firstOrNull()
    fun sound(recording: Recording) = File(folder, "${recording.file}.$ENDING")
    private fun wave(recording: Recording) = File(folder, "${recording.file}.wave")

    // ---- Recording ----

    @Serializable
    data class Note(val title: String, val createdAt: Long, val folder: String = "", val bookmarks: List<Bookmark> = emptyList())

    /** The files of one running recording. */
    inner class Draft(val note: Note, private val name: String = UUID.randomUUID().toString()) {
        val sound = File(active, "$name.$ENDING")
        val original = File(active, "$name$ORIGINAL.$ENDING")
        val wave = File(active, "$name.wave")
        private val description = File(active, "$name.json")

        fun save(bookmarks: List<Bookmark>) {
            // Written beside and renamed, so a crash in between never leaves half a note.
            val temporary = File(active, "$name.tmp")
            temporary.writeText(AppJson.encodeToString(note.copy(bookmarks = bookmarks)))
            temporary.renameTo(description)
        }

        suspend fun keep(durationMs: Long, bookmarks: List<Bookmark>, originalTitle: String): Long = withContext(Dispatchers.IO) {
            val id = adopt(sound, wave, Recording(title = note.title, file = name, createdAt = note.createdAt, durationMs = durationMs, bytes = sound.length(), folder = note.folder, bookmarks = bookmarks))
            if (original.exists()) {
                val originalWave = File(active, "$name$ORIGINAL.wave")
                val ms = Native.analyze(original.path, originalWave.path)
                adopt(original, originalWave, Recording(title = originalTitle, file = name + ORIGINAL, createdAt = note.createdAt, durationMs = ms, bytes = original.length(), folder = note.folder, bookmarks = bookmarks))
            }
            description.delete()
            id
        }

        fun discard() = listOf(sound, original, wave, description).forEach { it.delete() }
    }

    /** Moves a finished file into the library. */
    private suspend fun adopt(sound: File, wave: File, recording: Recording): Long {
        wave.renameTo(wave(recording))
        if (!sound.renameTo(sound(recording))) throw IOException("The recording could not be moved")
        val id = dao.insert(recording)
        copyToBackup(recording)
        return id
    }

    /** Run at every start, never while recording. Returns how many recordings were rescued. */
    suspend fun tidyUp(now: Long = System.currentTimeMillis()): Int = withContext(Dispatchers.IO) {
        work.deleteRecursively()
        var rescued = 0
        active.listFiles { f -> f.extension == ENDING }.orEmpty().sortedBy { it.name }.forEach { file ->
            runCatching { if (rescue(file)) rescued++ }.onFailure { Log.w(TAG, "Not rescued: ${file.name}", it) }
        }
        active.listFiles { f -> f.extension == "json" && !File(active, "${f.nameWithoutExtension}.$ENDING").exists() }?.forEach { it.delete() }
        // A crash between moving a file and writing the database would hide a recording for ever.
        val known = dao.files().toSet()
        folder.listFiles { f -> f.extension == ENDING && f.nameWithoutExtension !in known }?.forEach { file ->
            runCatching {
                val wave = File(folder, "${file.nameWithoutExtension}.wave")
                val ms = Native.analyze(file.path, wave.path)
                dao.insert(Recording(title = RESCUED_TITLE, file = file.nameWithoutExtension, createdAt = file.lastModified(), durationMs = ms, bytes = file.length()))
            }
        }
        deleteForever(dao.trashedBefore(now - TimeUnit.DAYS.toMillis(TRASH_DAYS.toLong())).map { it.id })
        rescued
    }

    private suspend fun rescue(file: File): Boolean {
        val name = file.nameWithoutExtension
        val note = File(active, "${name.removeSuffix(ORIGINAL)}.json").takeIf { it.exists() }
            ?.let { runCatching { AppJson.decodeFromString<Note>(it.readText()) }.getOrNull() }
            ?: Note(RESCUED_TITLE, file.lastModified())
        val ms = Native.repair(file.path)
        if (ms <= 0) {
            file.delete()
            return false
        }
        val wave = File(active, "$name.wave")
        Native.analyze(file.path, wave.path)
        val title = if (name.endsWith(ORIGINAL)) "${note.title} (original)" else note.title
        adopt(file, wave, Recording(title = title, file = name, createdAt = note.createdAt, durationMs = ms, bytes = file.length(), folder = note.folder, bookmarks = note.bookmarks))
        return true
    }

    // ---- Library ----

    suspend fun rename(id: Long, title: String) = dao.rename(id, title.trim())
    suspend fun move(ids: Collection<Long>, folder: String) = dao.move(ids, folder.trim())
    suspend fun setFavorite(id: Long, favorite: Boolean) = dao.setFavorite(id, favorite)
    suspend fun setBookmarks(id: Long, bookmarks: List<Bookmark>) = dao.setBookmarks(id, bookmarks.sortedBy { it.ms })
    suspend fun trash(ids: Collection<Long>) = dao.setTrashed(ids, System.currentTimeMillis())
    suspend fun restore(ids: Collection<Long>) = dao.setTrashed(ids, null)

    suspend fun deleteForever(ids: Collection<Long>) = withContext(Dispatchers.IO) {
        dao.byIds(ids).forEach {
            sound(it).delete()
            wave(it).delete()
        }
        dao.delete(ids)
    }

    /** The picture of a recording in so many columns, each from 0 to 1. */
    suspend fun waveform(recording: Recording, bars: Int): FloatArray = withContext(Dispatchers.IO) {
        val file = wave(recording)
        if (!file.exists()) runCatching { Native.analyze(sound(recording).path, file.path) }
        val out = FloatArray(bars)
        if (file.exists()) Native.shrinkWaveform(file.readBytes(), bars, out)
        out
    }

    // ---- Editing: always makes a new recording ----

    @Serializable
    data class Part(val path: String, val startMs: Long = 0, val endMs: Long? = null)

    @Serializable
    data class Job(
        val parts: List<Part>,
        val fadeInMs: Long = 0,
        val fadeOutMs: Long = 0,
        val filters: List<FilterSetting> = emptyList(),
        val normalize: Boolean = false,
        val encoder: EncoderSetting = EncoderSetting(),
    )

    /** Encoding a second time costs a little quality, so the copy gets somewhat more room than its source. */
    suspend fun encoderFor(source: Recording): EncoderSetting = withContext(Dispatchers.IO) {
        val handle = Native.playerOpen(sound(source).path)
        val channels = try {
            Native.playerChannels(handle)
        } finally {
            Native.playerClose(handle)
        }
        val average = (source.bytes * 8000 / source.durationMs.coerceAtLeast(1)).toInt()
        EncoderSetting(bitrate = (average * 13 / 10).coerceIn(24_000 * channels, 256_000), channels = channels)
    }

    /** Keeps one part of a recording, bit for bit. */
    suspend fun keepPart(source: Recording, startMs: Long, endMs: Long, title: String): Long = create(title, source.folder) { sound, wave ->
        Native.copyPart(sound(source).path, sound.path, startMs, endMs, title)
        Native.analyze(sound.path, wave.path)
    }

    suspend fun render(job: Job, title: String, folder: String, progress: Native.Progress): Long = create(title, folder) { sound, wave ->
        Native.render(AppJson.encodeToString(job.copy(encoder = job.encoder.copy(title = title))), sound.path, wave.path, progress)
    }

    private suspend fun create(title: String, folder: String, make: (sound: File, wave: File) -> Long): Long = withContext(Dispatchers.IO) {
        work.mkdirs()
        val name = UUID.randomUUID().toString()
        val sound = File(work, "$name.$ENDING")
        val wave = File(work, "$name.wave")
        try {
            val ms = make(sound, wave)
            adopt(sound, wave, Recording(title = title, file = name, createdAt = System.currentTimeMillis(), durationMs = ms, bytes = sound.length(), folder = folder))
        } finally {
            sound.delete()
            wave.delete()
        }
    }

    // ---- In and out ----

    fun shareIntent(recordings: List<Recording>): Intent {
        val uris = ArrayList(recordings.map { FileProvider.getUriForFile(context, "${context.packageName}.files", sound(it), fileName(it.title)) })
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        intent.type = "audio/ogg"
        intent.clipData = android.content.ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
        return Intent.createChooser(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)
    }

    suspend fun saveCopy(recording: Recording, target: Uri) = withContext(Dispatchers.IO) {
        val out = context.contentResolver.openOutputStream(target, "wt") ?: throw IOException("No access")
        out.use { sound(recording).inputStream().use { input -> input.copyTo(it) } }
    }

    /** Takes over an Opus file from elsewhere. Throws when it is something else. */
    suspend fun import(source: Uri): Long {
        val resolver = context.contentResolver
        val title = displayName(resolver, source)?.substringBeforeLast('.')?.ifBlank { null } ?: RESCUED_TITLE
        return create(title, "") { sound, wave ->
            val input = resolver.openInputStream(source) ?: throw IOException("No access")
            input.use { sound.outputStream().use { out -> it.copyTo(out) } }
            Native.analyze(sound.path, wave.path)
        }
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String? =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

    /** The folder may be gone or full; that must never touch the recording itself. */
    private fun copyToBackup(recording: Recording) {
        val tree = preferences.value.backupFolder.ifEmpty { return }
        runCatching {
            val uri = Uri.parse(tree)
            val parent = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
            // With an audio type some phones would add a second ending to the name.
            val target = DocumentsContract.createDocument(context.contentResolver, parent, "application/octet-stream", fileName(recording.title))
                ?: throw IOException("No access")
            context.contentResolver.openOutputStream(target)!!.use { out -> sound(recording).inputStream().use { it.copyTo(out) } }
            backupFailed = false
        }.onFailure {
            Log.w(TAG, "No copy in the backup folder", it)
            backupFailed = true
        }
    }

    /** Whether the last copy into the backup folder went wrong. */
    @Volatile
    var backupFailed = false
        private set

    companion object {
        const val TRASH_DAYS = 30
        private const val ENDING = "opus"
        private const val ORIGINAL = "-original"
        private const val RESCUED_TITLE = "Recording"
        private const val TAG = "Library"

        /** A title as a file name: without signs that file systems refuse. */
        fun fileName(title: String): String =
            title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "-").trim(' ', '.').take(100).ifEmpty { RESCUED_TITLE } + ".$ENDING"
    }
}

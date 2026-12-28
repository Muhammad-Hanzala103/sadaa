package io.github.muhammadhanzala103.sadaa.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
data class Bookmark(val ms: Long, val text: String = "")

@Entity(tableName = "recordings")
data class Recording(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** Name of the file without its ending; the waveform has the same name. */
    val file: String,
    val createdAt: Long,
    val durationMs: Long,
    val bytes: Long,
    val folder: String = "",
    val favorite: Boolean = false,
    val bookmarks: List<Bookmark> = emptyList(),
    /** When it was moved to the recycle bin; null while it is in the library. */
    val trashedAt: Long? = null,
)

class Converters {
    @TypeConverter
    fun bookmarksToText(value: List<Bookmark>): String = AppJson.encodeToString(value)

    @TypeConverter
    fun textToBookmarks(value: String): List<Bookmark> = runCatching { AppJson.decodeFromString<List<Bookmark>>(value) }.getOrDefault(emptyList())
}

@Dao
interface RecordingDao {
    @Query("SELECT * FROM recordings WHERE trashedAt IS NULL ORDER BY createdAt DESC, id DESC")
    fun library(): Flow<List<Recording>>

    @Query("SELECT * FROM recordings WHERE trashedAt IS NOT NULL ORDER BY trashedAt DESC")
    fun trash(): Flow<List<Recording>>

    @Query("SELECT * FROM recordings WHERE id = :id")
    fun watch(id: Long): Flow<Recording?>

    @Query("SELECT * FROM recordings WHERE id IN (:ids)")
    suspend fun byIds(ids: Collection<Long>): List<Recording>

    @Query("SELECT * FROM recordings WHERE trashedAt < :before")
    suspend fun trashedBefore(before: Long): List<Recording>

    @Query("SELECT file FROM recordings")
    suspend fun files(): List<String>

    @Insert
    suspend fun insert(recording: Recording): Long

    @Query("UPDATE recordings SET title = :title WHERE id = :id")
    suspend fun rename(id: Long, title: String)

    @Query("UPDATE recordings SET folder = :folder WHERE id IN (:ids)")
    suspend fun move(ids: Collection<Long>, folder: String)

    @Query("UPDATE recordings SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE recordings SET bookmarks = :bookmarks WHERE id = :id")
    suspend fun setBookmarks(id: Long, bookmarks: List<Bookmark>)

    @Query("UPDATE recordings SET trashedAt = :at WHERE id IN (:ids)")
    suspend fun setTrashed(ids: Collection<Long>, at: Long?)

    @Query("DELETE FROM recordings WHERE id IN (:ids)")
    suspend fun delete(ids: Collection<Long>)
}

@Database(entities = [Recording::class], version = 1)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun recordings(): RecordingDao

    companion object {
        fun open(context: Context): AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "sadaa.db").build()
    }
}

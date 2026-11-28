package tv.sloopy.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.execSQL
import androidx.room.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * The same schema as the Android database (entities and DAOs are the shared files), on Room's
 * bundled SQLite. A desktop install starts at the current version, so there are no migrations;
 * the database is a cache and a schema change simply rebuilds it.
 */
@Database(
    entities = [
        ChannelEntity::class, CategoryEntity::class, ProgrammeEntity::class, EpgChannelEntity::class,
        FavouriteEntity::class, FavouriteItemEntity::class, ProgressEntity::class, VodEntity::class, SeriesEntity::class, MetaEntity::class, RecordingEntity::class, ReminderEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class SloopyDb : RoomDatabase() {
    abstract fun channels(): ChannelDao
    abstract fun categories(): CategoryDao
    abstract fun programmes(): ProgrammeDao
    abstract fun epgChannels(): EpgChannelDao
    abstract fun favourites(): FavouriteDao
    abstract fun favouriteItems(): FavouriteItemDao
    abstract fun progress(): ProgressDao
    abstract fun vod(): VodDao
    abstract fun series(): SeriesDao
    abstract fun meta(): MetaDao
    abstract fun recordings(): RecordingDao
    abstract fun reminders(): ReminderDao

    /** Where the file is; set by [open]. */
    var filePath: String = ""
        internal set

    /** The few raw statements Catalog runs (checkpoint, vacuum), on Android's SupportSQLite shape. */
    val openHelper: CompatHelper by lazy { CompatHelper(this) }

    companion object {
        /** Kept for the root's "PREPARING THE GUIDE" notice; no migrations run on the desktop. */
        val migrating = kotlinx.coroutines.flow.MutableStateFlow(false)

        fun open(context: Context): SloopyDb {
            val path = context.getDatabasePath("sloopy.db").path
            return Room.databaseBuilder<SloopyDb>(name = path)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .fallbackToDestructiveMigration(dropAllTables = true)   // cache only; credentials live in the vault
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
                .also { it.filePath = path }
        }
    }
}

class CompatHelper(private val db: SloopyDb) {
    val writableDatabase: CompatDatabase get() = CompatDatabase(db)
}

class CompatDatabase(private val db: SloopyDb) {
    val path: String? get() = db.filePath

    fun execSQL(sql: String) = runBlocking { db.useWriterConnection { it.execSQL(sql) } }

    /** Runs [sql] and keeps its first row's integer columns, which is all Catalog reads. */
    fun query(sql: String): CompatCursor = runBlocking {
        db.useWriterConnection { c ->
            c.usePrepared(sql) { st ->
                var first: LongArray? = null
                while (st.step()) if (first == null) first = LongArray(st.getColumnCount()) { i -> st.getLong(i) }
                CompatCursor(first)
            }
        }
    }
}

class CompatCursor(private val row: LongArray?) : java.io.Closeable {
    fun moveToFirst(): Boolean = row != null
    fun getInt(i: Int): Int = row!![i].toInt()
    fun getLong(i: Int): Long = row!![i]
    override fun close() {}
}

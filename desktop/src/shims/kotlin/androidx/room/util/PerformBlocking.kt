package androidx.room.util

import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteConnection

/**
 * Room's code generator writes the shared DAO's few blocking queries (the guide's windowed reads,
 * run on Dispatchers.IO) against this helper, which Room ships for Android only. Same contract.
 */
fun <R> performBlocking(db: RoomDatabase, isReadOnly: Boolean, inTransaction: Boolean, block: (SQLiteConnection) -> R): R =
    kotlinx.coroutines.runBlocking { performSuspending(db, isReadOnly, inTransaction, block) }

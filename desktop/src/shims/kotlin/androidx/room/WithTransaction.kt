package androidx.room

/** Android's `withTransaction`: DAO calls inside [block] run on the transaction's connection. */
suspend fun <R> RoomDatabase.withTransaction(block: suspend () -> R): R =
    useWriterConnection { conn -> conn.immediateTransaction { block() } }

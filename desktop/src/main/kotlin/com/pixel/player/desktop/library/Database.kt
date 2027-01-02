package com.pixel.player.desktop.library

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * An SQLite file with one connection that writes and one that reads, so that reading never waits
 * for a scan. Each runs on one thread at a time, and never on the caller's.
 *
 * Each of [versions] is the SQL that makes a database out of the one before it. A new file runs all
 * of them, an older one those that it lacks.
 */
internal class Database(private val file: Path, private val versions: List<List<String>>) : AutoCloseable {
    private val writing = Dispatchers.IO.limitedParallelism(1)
    private val reading = Dispatchers.IO.limitedParallelism(1)

    private val writer = lazy {
        Files.createDirectories(file.parent)
        Session(connect()).apply {
            try {
                update()
            } catch (e: Throwable) {
                // Nobody else would, and Windows keeps hold of a file that is open.
                close()
                throw e
            }
        }
    }
    private val reader = lazy {
        writer.value
        Session(connect())
    }

    private fun Session.update() {
        val version = query("PRAGMA user_version") { getInt(0) }.single()
        if (version < versions.size) transaction {
            versions.drop(version).flatten().forEach { execute(it) }
            execute("PRAGMA user_version = ${versions.size}")
        }
    }

    private fun connect(): SQLiteConnection = BundledSQLiteDriver().open(file.toString()).apply {
        execSQL("PRAGMA journal_mode = WAL")
        // Safe with WAL: a power cut can lose the last commits, but never damages the file.
        execSQL("PRAGMA synchronous = NORMAL")
        execSQL("PRAGMA busy_timeout = 5000")
    }

    suspend fun <T> read(block: Session.() -> T): T = withContext(reading) { reader.value.block() }

    /** Runs [block] in one transaction. */
    suspend fun <T> write(block: Session.() -> T): T = withContext(writing) {
        writer.value.run { transaction { block() } }
    }

    /** Waits for what is running. Nothing may be read or written afterwards. */
    override fun close() = runBlocking {
        withContext(reading) { if (reader.isInitialized()) reader.value.close() }
        withContext(writing) { if (writer.isInitialized()) writer.value.close() }
    }
}

/** A connection with the statements it used last, for one thread at a time. */
internal class Session(private val connection: SQLiteConnection) : AutoCloseable {
    private val statements = object : LinkedHashMap<String, SQLiteStatement>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, SQLiteStatement>): Boolean {
            if (size <= MAX_STATEMENTS) return false
            eldest.value.close()
            return true
        }
    }

    fun <T> query(sql: String, vararg args: Any?, row: SQLiteStatement.() -> T): List<T> = run(sql, args) { statement ->
        buildList { while (statement.step()) add(statement.row()) }
    }

    fun execute(sql: String, vararg args: Any?): Unit = run(sql, args) { statement ->
        while (statement.step()) Unit
    }

    fun <T> transaction(block: Session.() -> T): T {
        execute("BEGIN IMMEDIATE")
        try {
            return block().also { execute("COMMIT") }
        } catch (e: Throwable) {
            execute("ROLLBACK")
            throw e
        }
    }

    private inline fun <T> run(sql: String, args: Array<out Any?>, block: (SQLiteStatement) -> T): T {
        val statement = statements.getOrPut(sql) { connection.prepare(sql) }
        try {
            args.forEachIndexed { index, value -> statement.bind(index + 1, value) }
            return block(statement)
        } finally {
            statement.reset()
            statement.clearBindings()
        }
    }

    private fun SQLiteStatement.bind(index: Int, value: Any?) = when (value) {
        null -> bindNull(index)
        is String -> bindText(index, value)
        is Long -> bindLong(index, value)
        is Int -> bindLong(index, value.toLong())
        is Boolean -> bindLong(index, if (value) 1 else 0)
        is Float -> bindDouble(index, value.toDouble())
        else -> error("No SQL type for $value")
    }

    override fun close() {
        statements.values.forEach { it.close() }
        connection.close()
    }

    private companion object {
        const val MAX_STATEMENTS = 32
    }
}

package com.vibra.shared.data

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.vibra.db.VibraDatabase
import java.io.File
import java.util.Properties

actual class DatabaseDriverFactory {
    actual fun createDriver(): SqlDriver {
        val appDir = File(System.getProperty("user.home"), ".vibra")
        if (!appDir.exists()) appDir.mkdirs()
        val dbFile = File(appDir, "vibra.db")
        return createOrMigrateDriver(dbFile)
    }

    companion object {
        fun createOrMigrateDriver(dbFile: File): SqlDriver {
            val dbExists = dbFile.exists() && dbFile.length() > 0L
            val props = Properties().apply {
                put("foreign_keys", "true")
                put("busy_timeout", "5000")
            }
            val driver = JdbcSqliteDriver("jdbc:sqlite:${dbFile.absolutePath}", props)
            driver.execute(null, "PRAGMA foreign_keys = ON;", 0)
            driver.execute(null, "PRAGMA busy_timeout = 5000;", 0)
            runCatching { driver.execute(null, "PRAGMA journal_mode = WAL;", 0) }
            migrateIfNeeded(driver, dbExists)
            return driver
        }

        fun migrateIfNeeded(driver: SqlDriver, dbExists: Boolean) {
            val targetVersion = VibraDatabase.Schema.version
            if (!dbExists) {
                VibraDatabase.Schema.create(driver)
                driver.execute(null, "PRAGMA user_version = $targetVersion;", 0)
                return
            }

            val storedVersion = driver.executeQuery(
                identifier = null,
                sql = "PRAGMA user_version;",
                mapper = { cursor ->
                    val hasRow = cursor.next().value
                    QueryResult.Value(if (hasRow) cursor.getLong(0) ?: 0L else 0L)
                },
                parameters = 0
            ).value

            val effectiveVersion = if (storedVersion == 0L) {
                val hasSongTable = driver.executeQuery(
                    identifier = null,
                    sql = "SELECT name FROM sqlite_master WHERE type='table' AND name='Song';",
                    mapper = { cursor -> QueryResult.Value(cursor.next().value) },
                    parameters = 0
                ).value
                if (hasSongTable) 1L else 0L
            } else {
                storedVersion
            }

            if (effectiveVersion == 0L) {
                VibraDatabase.Schema.create(driver)
            } else if (effectiveVersion < targetVersion) {
                VibraDatabase.Schema.migrate(driver, effectiveVersion, targetVersion)
            }
            if (effectiveVersion < targetVersion || storedVersion != targetVersion) {
                driver.execute(null, "PRAGMA user_version = $targetVersion;", 0)
            }
        }
    }
}

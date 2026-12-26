package com.vibra.shared.data

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.vibra.db.VibraDatabase
import java.io.File

actual class DatabaseDriverFactory {
    actual fun createDriver(): SqlDriver {
        val appDir = File(System.getProperty("user.home"), ".vibra")
        if (!appDir.exists()) appDir.mkdirs()
        val dbFile = File(appDir, "vibra.db")
        val dbExists = dbFile.exists()
        val driver = JdbcSqliteDriver("jdbc:sqlite:${dbFile.absolutePath}")
        if (!dbExists) {
            VibraDatabase.Schema.create(driver)
        }
        return driver
    }
}

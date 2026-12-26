package com.vibra.shared.data

import app.cash.sqldelight.db.SqlDriver
import com.vibra.db.VibraDatabase

expect class DatabaseDriverFactory {
    fun createDriver(): SqlDriver
}

fun createDatabase(driverFactory: DatabaseDriverFactory): VibraDatabase {
    return VibraDatabase(driverFactory.createDriver())
}

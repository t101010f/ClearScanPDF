package com.clearscanner.app.data.local.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** v2: per-document note + reusable hand-drawn signatures. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE documents ADD COLUMN note TEXT")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS signatures (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                imagePath TEXT NOT NULL,
                createdAt INTEGER NOT NULL,
                widthPx INTEGER NOT NULL,
                heightPx INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }
}

val ALL_MIGRATIONS = arrayOf<Migration>(MIGRATION_1_2)

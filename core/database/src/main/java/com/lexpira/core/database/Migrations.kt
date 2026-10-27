package com.lexpira.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Schema migrations. v2 adds the annotation layer (ink strokes + brush presets);
 * existing v1 tables are untouched, so reading data survives the upgrade.
 */
object LexpiraMigrations {

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `ink_strokes` (
                    `strokeId` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `documentRevision` INTEGER NOT NULL,
                    `pageIndex` INTEGER NOT NULL,
                    `brushPresetId` TEXT NOT NULL,
                    `colorArgb` INTEGER NOT NULL,
                    `baseThickness` REAL NOT NULL,
                    `opacity` REAL NOT NULL,
                    `pressureSensitivity` REAL NOT NULL,
                    `coordinateSpaceVersion` INTEGER NOT NULL,
                    `samplesBlob` BLOB NOT NULL,
                    `brushFamilyBlob` BLOB,
                    `boundsLeft` REAL NOT NULL,
                    `boundsTop` REAL NOT NULL,
                    `boundsRight` REAL NOT NULL,
                    `boundsBottom` REAL NOT NULL,
                    `zOrder` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`strokeId`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_ink_strokes_documentId` ON `ink_strokes` (`documentId`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_ink_strokes_documentId_pageIndex` ON `ink_strokes` (`documentId`, `pageIndex`)"
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `ink_brush_presets` (
                    `presetId` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `kind` TEXT NOT NULL,
                    `colorArgb` INTEGER NOT NULL,
                    `thickness` REAL NOT NULL,
                    `opacity` REAL NOT NULL,
                    `pressureSensitivity` REAL NOT NULL,
                    `tiltSensitivity` REAL NOT NULL,
                    `pinch` REAL NOT NULL,
                    `slantDegrees` REAL NOT NULL,
                    `tipScaleX` REAL NOT NULL,
                    `tipScaleY` REAL NOT NULL,
                    `cornerRounding` REAL NOT NULL,
                    `brushFamilyBlob` BLOB,
                    `isBuiltin` INTEGER NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    PRIMARY KEY(`presetId`)
                )
                """.trimIndent()
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}
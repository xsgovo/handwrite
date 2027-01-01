package com.xsgovo.handwrite.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LibraryItemEntity::class,
        DocumentStateEntity::class,
        PageEntity::class,
        PageElementEntity::class,
        ResourceEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
abstract class HandwriteDatabase : RoomDatabase() {
    abstract fun handwriteDao(): HandwriteDao
}

// v3 → v4：页面增加书签标记。
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE pages ADD COLUMN bookmarked INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE document_states ADD COLUMN layout TEXT NOT NULL DEFAULT 'HORIZONTAL'")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE library_items ADD COLUMN folderId INTEGER")
        db.execSQL("ALTER TABLE library_items ADD COLUMN trashedAtEpochMillis INTEGER")
    }
}

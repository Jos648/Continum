package com.projectmemory.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProjectEntity::class,
        MessageEntity::class,
        MemoryItemEntity::class,
        CodeBlockEntity::class,
        LinkEntity::class,
        ImportWarningEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class ProjectMemoryDatabase : RoomDatabase() {
    abstract fun dao(): ProjectMemoryDao

    companion object {
        @Volatile
        private var instance: ProjectMemoryDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE messages ADD COLUMN conversationId TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE messages ADD COLUMN sourceMessageKey TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_messages_projectId_conversationId " +
                        "ON messages(projectId, conversationId)"
                )
            }
        }

        fun get(context: Context): ProjectMemoryDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ProjectMemoryDatabase::class.java,
                    "project-memory-offline.db"
                )
                    // Explicit non-destructive migration — never wipe user data.
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}

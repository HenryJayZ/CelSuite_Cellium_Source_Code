package CelSuite.HenryJayz.Cellium.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProviderProfileEntity::class,
        SessionEntity::class,
        MessageEntity::class,
        CustomPersonaEntity::class,
        MemoryEntity::class,
        PromptTemplateEntity::class,
        ArtworkEntity::class,
    ],
    version = 7,
    exportSchema = false,
)
abstract class CelliumDatabase : RoomDatabase() {
    abstract fun dao(): CelliumDao

    companion object {
        @Volatile
        private var INSTANCE: CelliumDatabase? = null

        private fun hasColumn(db: SupportSQLiteDatabase, table: String, column: String): Boolean {
            db.query("PRAGMA table_info(`$table`)").use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0 && cursor.getString(nameIdx).equals(column, ignoreCase = true)) {
                        return true
                    }
                }
            }
            return false
        }

        private fun addColumnIfMissing(
            db: SupportSQLiteDatabase,
            table: String,
            column: String,
            definition: String,
        ) {
            if (!hasColumn(db, table, column)) {
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $definition")
            }
        }

        private fun normalizeIndicesForV6(db: SupportSQLiteDatabase) {
            // Remove legacy undeclared indices injected by older INDEX_CALLBACK.onOpen()
            db.execSQL("DROP INDEX IF EXISTS `idx_sessions_updated`")
            db.execSQL("DROP INDEX IF EXISTS `idx_messages_session_created`")
            // Ensure Room-declared indices match CelliumEntities.kt exactly
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_updatedAtMs` ON `sessions` (`updatedAtMs`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_sessionId` ON `messages` (`sessionId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_parentId` ON `messages` (`parentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_sessionId_createdAtMs` ON `messages` (`sessionId`, `createdAtMs`)")
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "providers", "usageCount", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "messages", "isCompactSummary", "INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "sessions", "isLocked", "INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "providers", "supportedThinkingLevels", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "providers", "selectedThinkingLevel", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "sessions", "arenaParticipantsJson", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "messages", "preToolContent", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "messages", "toolPillsJson", "TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("DROP INDEX IF EXISTS `idx_sessions_updated`")
                db.execSQL("DROP INDEX IF EXISTS `idx_messages_session_created`")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Idempotently ensure all v5 columns exist in case a user arrived from an intermediate build
                addColumnIfMissing(db, "providers", "supportedThinkingLevels", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "providers", "selectedThinkingLevel", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "sessions", "arenaParticipantsJson", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "messages", "preToolContent", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "messages", "toolPillsJson", "TEXT NOT NULL DEFAULT '[]'")
                normalizeIndicesForV6(db)
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "providers", "extraApiKeysJson", "TEXT NOT NULL DEFAULT '[]'")
                addColumnIfMissing(db, "providers", "fallbackModelsJson", "TEXT NOT NULL DEFAULT '[]'")
            }
        }

        fun getInstance(context: Context): CelliumDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CelliumDatabase::class.java,
                    "cel_cellium_local.db",
                ).addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.dao.DownloadDao
import com.example.data.local.dao.EngineDao
import com.example.data.local.dao.ScanDao
import com.example.data.local.dao.SettingsDao
import com.example.data.local.entity.AppSettingsEntity
import com.example.data.local.entity.DownloadEngineEntity
import com.example.data.local.entity.DownloadHistoryEntity
import com.example.data.local.entity.DownloadTaskEntity
import com.example.data.local.entity.EngineVersionEntity
import com.example.data.local.entity.MediaFormatEntity
import com.example.data.local.entity.MediaItemEntity
import com.example.data.local.entity.RuntimeConfigurationEntity
import com.example.data.local.entity.ScanResultEntity
import com.example.data.local.entity.WebpageScanEntity

@Database(
    entities = [
        DownloadTaskEntity::class,
        MediaItemEntity::class,
        MediaFormatEntity::class,
        DownloadEngineEntity::class,
        EngineVersionEntity::class,
        WebpageScanEntity::class,
        ScanResultEntity::class,
        RuntimeConfigurationEntity::class,
        DownloadHistoryEntity::class,
        AppSettingsEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class MediaXDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun scanDao(): ScanDao
    abstract fun engineDao(): EngineDao
    abstract fun settingsDao(): SettingsDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_engines ADD COLUMN backendType TEXT NOT NULL DEFAULT 'TERMUX'")
                db.execSQL("ALTER TABLE download_engines ADD COLUMN installState TEXT NOT NULL DEFAULT 'NOT_INSTALLED'")
            }
        }

        @Volatile
        private var INSTANCE: MediaXDatabase? = null

        fun getInstance(context: Context): MediaXDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MediaXDatabase::class.java,
                    "mediax_core.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

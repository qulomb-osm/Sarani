package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ProjectEntity::class, TrackPointEntity::class],
    version = 2,
    exportSchema = false
)
abstract class StreetMapperDatabase : RoomDatabase() {
    abstract fun streetMapperDao(): StreetMapperDao

    companion object {
        @Volatile
        private var INSTANCE: StreetMapperDatabase? = null

        /**
         * Non-destructive migration preserving all existing offline survey projects & photos
         * while adding the nullable cameraAzimuth heading column to track_points.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE track_points ADD COLUMN cameraAzimuth REAL")
            }
        }

        fun getInstance(context: Context): StreetMapperDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    StreetMapperDatabase::class.java,
                    "streetmapper_offline.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

package com.yogacoach.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [PracticeSessionEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class PracticeDatabase : RoomDatabase() {
    abstract fun practiceSessionDao(): PracticeSessionDao

    companion object {
        private const val DATABASE_NAME = "yoga_coach_practice.db"

        @Volatile
        private var instance: PracticeDatabase? = null

        fun getInstance(context: Context): PracticeDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PracticeDatabase::class.java,
                    DATABASE_NAME,
                ).build().also { instance = it }
            }
        }
    }
}

package com.plenara.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SessionEntity::class, MessageEntity::class, ConceptEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class PlenaraDatabase : RoomDatabase() {
    abstract fun dao(): PlenaraDao

    companion object {
        @Volatile
        private var instance: PlenaraDatabase? = null

        fun get(context: Context): PlenaraDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PlenaraDatabase::class.java,
                    "plenara.db",
                ).build().also { instance = it }
            }
    }
}

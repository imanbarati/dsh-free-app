package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ChannelEntity::class,
        ModelEntity::class,
        FallbackChainEntity::class,
        RequestLogEntity::class,
        ChatMessageEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class DshDatabase : RoomDatabase() {
    abstract fun dshDao(): DshDao

    companion object {
        @Volatile
        private var INSTANCE: DshDatabase? = null

        fun getInstance(context: Context): DshDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DshDatabase::class.java,
                    "dsh_our_free_model.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

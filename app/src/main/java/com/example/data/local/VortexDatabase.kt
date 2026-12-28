package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SubscriptionEntity::class, ProxyNodeEntity::class],
    version = 2,
    exportSchema = false
)
abstract class VortexDatabase : RoomDatabase() {
    abstract fun vortexDao(): VortexDao

    companion object {
        @Volatile
        private var instance: VortexDatabase? = null

        fun getInstance(context: Context): VortexDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    VortexDatabase::class.java,
                    "vortex_vpn.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}

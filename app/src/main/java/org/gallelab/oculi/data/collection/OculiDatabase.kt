package org.gallelab.oculi.data.collection

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SightingEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class OculiDatabase : RoomDatabase() {
    abstract fun sightingDao(): SightingDao

    companion object {
        private const val DB_NAME = "oculi_sightings.db"

        @Volatile
        private var instance: OculiDatabase? = null

        fun getInstance(context: Context): OculiDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    OculiDatabase::class.java,
                    DB_NAME,
                ).build().also { instance = it }
            }
    }
}

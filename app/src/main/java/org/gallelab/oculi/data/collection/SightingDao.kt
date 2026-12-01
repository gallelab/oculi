package org.gallelab.oculi.data.collection

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SightingDao {
    @Query("SELECT * FROM sightings ORDER BY observedAtEpochMs DESC, id DESC")
    fun observeAll(): Flow<List<SightingEntity>>

    @Query("SELECT * FROM sightings WHERE taxonGroup = :taxonGroup ORDER BY observedAtEpochMs DESC, id DESC")
    fun observeByGroup(taxonGroup: String): Flow<List<SightingEntity>>

    @Query("SELECT * FROM sightings ORDER BY observedAtEpochMs DESC, id DESC")
    suspend fun getAllOnce(): List<SightingEntity>

    @Query("SELECT * FROM sightings WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SightingEntity?

    @Query("SELECT COUNT(*) FROM sightings")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SightingEntity): Long

    @Update
    suspend fun update(entity: SightingEntity)

    @Query("DELETE FROM sightings WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM sightings")
    suspend fun deleteAll()
}

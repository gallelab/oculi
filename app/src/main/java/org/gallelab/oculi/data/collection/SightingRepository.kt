package org.gallelab.oculi.data.collection

import kotlinx.coroutines.flow.Flow

/**
 * Repository contract for offline sightings so ViewModels and Stitch UI can bind cleanly
 * and JVM unit tests can swap in an in-memory implementation.
 */
interface SightingRepository {
    fun observeAll(): Flow<List<SightingEntity>>
    fun observeByGroup(taxonGroup: String): Flow<List<SightingEntity>>
    fun observeCount(): Flow<Int>
    suspend fun getAllOnce(): List<SightingEntity>
    suspend fun getById(id: Long): SightingEntity?
    suspend fun save(entity: SightingEntity): Long
    suspend fun update(entity: SightingEntity)
    suspend fun deleteById(id: Long): Boolean
}

class RoomSightingRepository(
    private val dao: SightingDao,
) : SightingRepository {
    override fun observeAll(): Flow<List<SightingEntity>> = dao.observeAll()

    override fun observeByGroup(taxonGroup: String): Flow<List<SightingEntity>> =
        dao.observeByGroup(taxonGroup)

    override fun observeCount(): Flow<Int> = dao.observeCount()

    override suspend fun getAllOnce(): List<SightingEntity> = dao.getAllOnce()

    override suspend fun getById(id: Long): SightingEntity? = dao.getById(id)

    override suspend fun save(entity: SightingEntity): Long = dao.insert(entity)

    override suspend fun update(entity: SightingEntity) = dao.update(entity)

    override suspend fun deleteById(id: Long): Boolean = dao.deleteById(id) > 0
}

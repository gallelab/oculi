package org.gallelab.oculi.collection

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.gallelab.oculi.data.collection.SightingEntity
import org.gallelab.oculi.data.collection.SightingRepository
import org.gallelab.oculi.export.DarwinCoreCsvExporter
import org.gallelab.oculi.export.EBirdCsvExporter
import org.gallelab.oculi.export.EBirdSchemaConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class CollectionViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeSightingRepository : SightingRepository {
        private val items = MutableStateFlow<List<SightingEntity>>(emptyList())
        private var nextId = 1L

        override fun observeAll(): Flow<List<SightingEntity>> = items

        override fun observeByGroup(taxonGroup: String): Flow<List<SightingEntity>> =
            items.map { list -> list.filter { it.taxonGroup == taxonGroup } }

        override fun observeCount(): Flow<Int> = items.map { it.size }

        override suspend fun getAllOnce(): List<SightingEntity> = items.value

        override suspend fun getById(id: Long): SightingEntity? =
            items.value.firstOrNull { it.id == id }

        override suspend fun save(entity: SightingEntity): Long {
            val assigned = if (entity.id == 0L) entity.copy(id = nextId++) else entity
            items.value = listOf(assigned) + items.value.filterNot { it.id == assigned.id }
            return assigned.id
        }

        override suspend fun update(entity: SightingEntity) {
            items.value = items.value.map { if (it.id == entity.id) entity else it }
        }

        override suspend fun deleteById(id: Long): Boolean {
            val before = items.value.size
            items.value = items.value.filterNot { it.id == id }
            return items.value.size < before
        }
    }

    @Test
    fun `addSighting, filter by group, and export eBird and DarwinCore`() = runTest(testDispatcher) {
        val repo = FakeSightingRepository()
        val ebird = EBirdCsvExporter(
            schemaProvider = {
                EBirdSchemaConfig(
                    columns = listOf(
                        "Common Name", "Genus", "Species", "Number", "Species Comments",
                        "Location Name", "Latitude", "Longitude", "Date", "Start Time",
                        "State/Province", "Country Code", "Protocol", "Number of Observers",
                        "Duration", "All observations reported?", "Effort Distance Miles",
                        "Effort area acres", "Submission Comments",
                    ),
                )
            },
        )
        val vm = CollectionViewModel(
            sightingRepository = repo,
            checklistBySlugProvider = { emptyMap() },
            eBirdExporter = ebird,
            darwinCoreExporter = DarwinCoreCsvExporter(),
        )

        val collectJob = backgroundScope.launch { vm.uiState.collect {} }

        vm.addSighting(
            SightingEntity(
                slug = "thraupis-episcopus",
                scientificName = "Thraupis episcopus",
                commonNameEs = "Azulejo Común",
                commonNameEn = "Blue-gray Tanager",
                taxonGroup = "birds",
                observedAtEpochMs = 1_764_600_000_000L,
            ),
        )
        vm.addSighting(
            SightingEntity(
                slug = "andinobates-bombetes",
                scientificName = "Andinobates bombetes",
                commonNameEs = "Rana Venenosa",
                commonNameEn = "Cauca Poison Frog",
                taxonGroup = "frogs",
                observedAtEpochMs = 1_764_600_100_000L,
            ),
        )
        advanceUntilIdle()

        assertEquals(2, vm.uiState.value.totalCount)
        assertEquals(2, vm.uiState.value.sightings.size)

        vm.setGroupFilter("birds")
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.sightings.size)
        assertEquals("thraupis-episcopus", vm.uiState.value.sightings.first().slug)

        val tmpDir = Files.createTempDirectory("col-vm-test").toFile()
        try {
            vm.exportEBird(tmpDir)
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.lastExportFiles.size)
            assertTrue(vm.uiState.value.lastExportMessage!!.contains("1 registros de aves"))

            val dwcFile = tmpDir.resolve("dwc.csv")
            vm.exportDarwinCore(dwcFile)
            advanceUntilIdle()
            assertTrue(dwcFile.exists())
            assertTrue(vm.uiState.value.lastExportMessage!!.contains("1 registros Darwin Core"))
        } finally {
            tmpDir.deleteRecursively()
        }
        collectJob.cancel()
    }
}

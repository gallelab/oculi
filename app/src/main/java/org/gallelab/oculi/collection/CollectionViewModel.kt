package org.gallelab.oculi.collection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.gallelab.oculi.data.ChecklistEntry
import org.gallelab.oculi.data.collection.SightingEntity
import org.gallelab.oculi.data.collection.SightingRepository
import org.gallelab.oculi.export.DarwinCoreCsvExporter
import org.gallelab.oculi.export.EBirdCsvExporter
import org.gallelab.oculi.export.ExportResult
import java.io.File

data class CollectionUiState(
    val sightings: List<SightingEntity> = emptyList(),
    val selectedGroupFilter: String? = null,
    val totalCount: Int = 0,
    val isExporting: Boolean = false,
    val lastExportMessage: String? = null,
    val lastExportFiles: List<File> = emptyList(),
)

/**
 * State holder & repository coordinator for the Slice 2 Collection Gallery and eBird/DwC exports.
 * Ready to be bound by Stitch Compose UI without any UI coupling.
 */
class CollectionViewModel(
    private val sightingRepository: SightingRepository,
    private val checklistBySlugProvider: () -> Map<String, ChecklistEntry>,
    private val eBirdExporter: EBirdCsvExporter,
    private val darwinCoreExporter: DarwinCoreCsvExporter,
) : ViewModel() {

    private val groupFilter = MutableStateFlow<String?>(null)
    private val exportState = MutableStateFlow<Triple<Boolean, String?, List<File>>>(
        Triple(false, null, emptyList()),
    )

    val uiState: StateFlow<CollectionUiState> = combine(
        sightingRepository.observeAll(),
        groupFilter,
        exportState,
    ) { allSightings, filter, exp ->
        val filtered = if (filter.isNullOrBlank()) {
            allSightings
        } else {
            allSightings.filter { it.taxonGroup.equals(filter, ignoreCase = true) }
        }
        CollectionUiState(
            sightings = filtered,
            selectedGroupFilter = filter,
            totalCount = allSightings.size,
            isExporting = exp.first,
            lastExportMessage = exp.second,
            lastExportFiles = exp.third,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CollectionUiState(),
    )

    fun setGroupFilter(taxonGroup: String?) {
        groupFilter.value = taxonGroup
    }

    fun addSighting(entity: SightingEntity) {
        viewModelScope.launch {
            sightingRepository.save(entity)
        }
    }

    fun deleteSighting(id: Long) {
        viewModelScope.launch {
            sightingRepository.deleteById(id)
        }
    }

    fun exportEBird(outDir: File) {
        viewModelScope.launch {
            exportState.value = Triple(true, null, emptyList())
            val result: ExportResult = runCatching {
                val all = sightingRepository.getAllOnce()
                eBirdExporter.exportToDirectory(all, outDir, checklistBySlugProvider())
            }.getOrElse { ex ->
                exportState.value = Triple(false, "Error eBird: ${ex.message}", emptyList())
                return@launch
            }
            val msg = if (result.recordCount == 0) {
                "Sin avistamientos de aves para exportar a eBird."
            } else {
                "Exportados ${result.recordCount} registros de aves (${result.files.size} archivo(s))."
            }
            exportState.value = Triple(false, msg, result.files)
        }
    }

    fun exportDarwinCore(outFile: File, includeBirds: Boolean = false) {
        viewModelScope.launch {
            exportState.value = Triple(true, null, emptyList())
            val result: ExportResult = runCatching {
                val all = sightingRepository.getAllOnce()
                darwinCoreExporter.exportToFile(all, outFile, checklistBySlugProvider(), includeBirds)
            }.getOrElse { ex ->
                exportState.value = Triple(false, "Error Darwin Core: ${ex.message}", emptyList())
                return@launch
            }
            val msg = if (result.recordCount == 0) {
                "Sin registros para exportar a Darwin Core."
            } else {
                "Exportados ${result.recordCount} registros Darwin Core."
            }
            exportState.value = Triple(false, msg, result.files)
        }
    }
}

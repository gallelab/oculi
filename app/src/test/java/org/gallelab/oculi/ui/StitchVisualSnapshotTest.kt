package org.gallelab.oculi.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.gallelab.oculi.data.ChecklistEntry
import org.gallelab.oculi.data.FichaSection
import org.gallelab.oculi.data.FichaStatus
import org.gallelab.oculi.data.SpeciesFicha
import org.gallelab.oculi.data.TaxonGroup
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.download.ModelTier
import org.gallelab.oculi.ml.ClassificationResult
import org.gallelab.oculi.ml.PlantOrgan
import org.gallelab.oculi.ml.PredictionStatus
import org.gallelab.oculi.ml.TaxonCandidate
import org.gallelab.oculi.ui.components.OculiBottomNavBar
import org.gallelab.oculi.ui.components.OculiBottomTab
import org.gallelab.oculi.ui.download.CorePackDownloadingContent
import org.gallelab.oculi.ui.ficha.ChecklistContent
import org.gallelab.oculi.ui.ficha.FichaContent
import org.gallelab.oculi.ui.photoid.CameraGuideContent
import org.gallelab.oculi.ui.photoid.IdentifiedResultView
import org.gallelab.oculi.ui.photoid.UncertainResultView
import org.gallelab.oculi.ui.preview.ListeningPreviewScreen
import org.gallelab.oculi.ui.preview.MapCollectionPreviewScreen
import org.gallelab.oculi.ui.preview.NightModePreviewScreen
import org.gallelab.oculi.ui.settings.SettingsScreen
import org.gallelab.oculi.ui.theme.OculiTheme
import org.gallelab.oculi.ui.tier.TierWelcomeContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "es-rCO-w412dp-h915dp-xhdpi")
class StitchVisualSnapshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun capture(name: String, nightMode: Boolean = false, content: @Composable () -> Unit) {
        composeTestRule.setContent {
            OculiTheme(nightMode = nightMode) {
                content()
            }
        }
        composeTestRule.onRoot().captureRoboImage(
            filePath = "build/outputs/roborazzi/$name.png",
        )
    }

    private fun entry(
        slug: String,
        commonEs: String,
        scientific: String,
        group: TaxonGroup,
    ) = ChecklistEntry(
        slug = slug,
        scientificName = scientific,
        rank = "species",
        commonNameEs = commonEs,
        commonNameEn = commonEs,
        taxonGroup = group,
        habitatTags = listOf("bosque seco"),
        ebirdCode = "",
        gbifKey = "",
        perchLabel = "",
        occurrenceEvidence = "",
        status = "verified",
    )

    @Test
    fun screen_01b_bienvenida() {
        capture("01b_bienvenida") {
            TierWelcomeContent(
                selectedTier = ModelTier.BASIC,
                recommendedTier = ModelTier.BASIC,
                proAvailableInManifest = false,
                showTierPicker = false,
                onToggleTierPicker = {},
                onSelectTier = {},
                onConfirm = {},
            )
        }
    }

    @Test
    fun screen_01c_descargando() {
        capture("01c_descargando") {
            CorePackDownloadingContent(
                percent = 68,
                totalSizeLabel = "250 MB",
            )
        }
    }

    @Test
    fun screen_02_camara() {
        capture("02_camara") {
            CameraGuideContent(
                activeOrgan = PlantOrgan.LEAF,
                selectedOrgans = emptyList(),
                modelsReady = true,
                tierDisplayName = "BASIC",
                epLabel = "CPU",
                isRunning = false,
                errorMessage = null,
                onSelectOrgan = {},
                onClearPhotos = {},
                onToggleNightMode = {},
                onOpenGallery = {},
                onTakePhoto = {},
                onIdentify = {},
                onOpenSound = {},
                useStitchSampleViewfinder = true,
            )
        }
    }

    @Test
    fun screen_03a_identificado() {
        val guayacan = entry(
            slug = "handroanthus-chrysanthus",
            commonEs = "Guayacán amarillo",
            scientific = "Handroanthus chrysanthus",
            group = TaxonGroup.TREES,
        )
        val result = ClassificationResult(
            status = PredictionStatus.CONFIDENT,
            topCandidates = listOf(
                TaxonCandidate(guayacan.slug, guayacan, 0.94f, isZeroShotOnly = false, isGenusLevel = false),
            ),
            otrosScore = 0.02f,
            margin = 0.80f,
            appliedThreshold = 0.50f,
            appliedMargin = 0.15f,
            photoCount = 2,
            isMultiOrganFused = true,
            distractorRejected = false,
        )
        capture("03a_identificado") {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = { OculiBottomNavBar(selectedTab = OculiBottomTab.IDENTIFY, onSelectTab = {}) },
            ) { pad ->
                Box(modifier = Modifier.padding(pad)) {
                    IdentifiedResultView(
                        result = result,
                        usedOrgans = listOf(PlantOrgan.LEAF, PlantOrgan.FLOWER),
                        inferenceMs = 42L,
                        onBackToCamera = {},
                        onOpenFicha = {},
                    )
                }
            }
        }
    }

    @Test
    fun screen_03b_no_estoy_seguro() {
        val c1 = entry("cecropia", "Yarumo blanco", "Cecropia telealba", TaxonGroup.TREES)
        val c2 = entry("clusia-multiflora", "Chagualo", "Clusia multiflora", TaxonGroup.TREES)
        val c3 = entry("quercus-humboldtii", "Roble colombiano", "Quercus humboldtii", TaxonGroup.TREES)
        val result = ClassificationResult(
            status = PredictionStatus.UNCERTAIN,
            topCandidates = listOf(
                TaxonCandidate(c1.slug, c1, 0.58f, isZeroShotOnly = false, isGenusLevel = false),
                TaxonCandidate(c2.slug, c2, 0.27f, isZeroShotOnly = false, isGenusLevel = false),
                TaxonCandidate(c3.slug, c3, 0.15f, isZeroShotOnly = false, isGenusLevel = false),
            ),
            otrosScore = 0.18f,
            margin = 0.10f,
            appliedThreshold = 0.60f,
            appliedMargin = 0.15f,
            photoCount = 1,
            isMultiOrganFused = false,
            distractorRejected = false,
        )
        capture("03b_no_estoy_seguro") {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = { OculiBottomNavBar(selectedTab = OculiBottomTab.IDENTIFY, onSelectTab = {}) },
            ) { pad ->
                Box(modifier = Modifier.padding(pad)) {
                    UncertainResultView(
                        result = result,
                        missingOrgan = PlantOrgan.BARK,
                        onBackToCamera = {},
                        onAddMissingOrganPhoto = {},
                        onOpenFicha = {},
                    )
                }
            }
        }
    }

    @Test
    fun screen_04b_ficha_editorial() {
        val guayacan = entry("handroanthus-chrysanthus", "Guayacán amarillo", "Handroanthus chrysanthus", TaxonGroup.TREES)
        val ficha = SpeciesFicha(
            slug = guayacan.slug,
            status = FichaStatus.VERIFIED,
            rawStatus = "verificada",
            sources = listOf("Herbario CUVC"),
            reviewedBy = "Oculi",
            sections = listOf(
                FichaSection(
                    "Identificación",
                    "Árbol caducifolio de copa amplia y corteza grisácea fisurada. Sus hojas son opuestas y digitadas, compuestas por cinco folíolos de borde aserrado.\n\nDurante la época seca pierde el follaje y se cubre de ramilletes terminales con flores amarillas en forma de trompeta, visibles desde las laderas de Cali.",
                ),
                FichaSection("Hábitat", "Bosque seco tropical y piedemonte de los Farallones de Cali."),
                FichaSection("Floración", "Floración masiva tras lluvias de enero–febrero y julio–agosto."),
                FichaSection("Seguridad", "Especie no tóxica al tacto."),
                FichaSection("Notas", "En el Parque del Acueducto florece 4 a 6 días tras el primer aguacero."),
            ),
        )
        capture("04b_ficha_editorial") {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = { OculiBottomNavBar(selectedTab = OculiBottomTab.IDENTIFY, onSelectTab = {}) },
            ) { pad ->
                Box(modifier = Modifier.padding(pad)) {
                    FichaContent(slug = guayacan.slug, entry = guayacan, ficha = ficha, onBack = {})
                }
            }
        }
    }

    @Test
    fun screen_04c_ficha_pendiente() {
        val roble = entry("quercus-humboldtii", "Roble colombiano", "Quercus humboldtii", TaxonGroup.TREES)
        val ficha = SpeciesFicha(
            slug = roble.slug,
            status = FichaStatus.DRAFT,
            rawStatus = "borrador",
            sources = emptyList(),
            reviewedBy = "",
            sections = listOf(
                FichaSection("Identificación", ""),
                FichaSection("Hábitat", ""),
                FichaSection("Floración", ""),
                FichaSection("Seguridad", ""),
                FichaSection("Notas", ""),
            ),
        )
        capture("04c_ficha_pendiente") {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = { OculiBottomNavBar(selectedTab = OculiBottomTab.IDENTIFY, onSelectTab = {}) },
            ) { pad ->
                Box(modifier = Modifier.padding(pad)) {
                    FichaContent(slug = roble.slug, entry = roble, ficha = ficha, onBack = {})
                }
            }
        }
    }

    @Test
    fun screen_05b_mapa_coleccion() {
        capture("05b_mapa_coleccion") {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = { OculiBottomNavBar(selectedTab = OculiBottomTab.MAP, onSelectTab = {}) },
            ) { pad ->
                Box(modifier = Modifier.padding(pad)) {
                    MapCollectionPreviewScreen(
                        previewEnabled = true,
                        onEnablePreview = {},
                        onOpenCollection = {},
                    )
                }
            }
        }
    }

    @Test
    fun screen_05c_coleccion() {
        val sampleEntries = listOf(
            entry("handroanthus-chrysanthus", "Guayacán amarillo", "Handroanthus chrysanthus", TaxonGroup.TREES),
            entry("momotus-aequatorialis", "Barranquero andino", "Momotus aequatorialis", TaxonGroup.BIRDS),
            entry("cecropia", "Yarumo blanco", "Cecropia telealba", TaxonGroup.TREES),
            entry("andinobates-bombetes", "Rana del Cauca", "Andinobates bombetes", TaxonGroup.FROGS),
        )
        capture("05c_coleccion") {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = { OculiBottomNavBar(selectedTab = OculiBottomTab.COLLECTION, onSelectTab = {}) },
            ) { pad ->
                Box(modifier = Modifier.padding(pad)) {
                    ChecklistContent(allEntries = sampleEntries, onOpenFicha = {})
                }
            }
        }
    }

    @Test
    fun screen_06_modo_noche() {
        capture("06_modo_noche", nightMode = true) {
            NightModePreviewScreen(onExit = {})
        }
    }

    @Test
    fun screen_07_escuchando() {
        capture("07_escuchando") {
            ListeningPreviewScreen(onBack = {})
        }
    }

    @Test
    fun screen_08_ajustes() {
        capture("08_ajustes") {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = { OculiBottomNavBar(selectedTab = OculiBottomTab.SETTINGS, onSelectTab = {}) },
            ) { pad ->
                Box(modifier = Modifier.padding(pad)) {
                    SettingsScreen(
                        settings = UserSettings(onboardingComplete = true, enableFutureSlicePreviews = true),
                        onToggleNightMode = {},
                        onToggleFuturePreviews = {},
                        onOpenPacks = {},
                        onOpenTier = {},
                        onOpenDiagnostics = {},
                        onOpenMapPreview = {},
                        onOpenListeningPreview = {},
                        onOpenNightAudioPreview = {},
                    )
                }
            }
        }
    }
}

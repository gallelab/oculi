package org.gallelab.oculi

import android.Manifest
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class OculiE2ETest {

    @get:Rule(order = 0)
    val permissionRule: GrantPermissionRule = GrantPermissionRule.grant(
        *buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray(),
    )

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    private lateinit var device: UiDevice
    private lateinit var screenshotsDir: File

    @Before
    fun setup() {
        val inst = InstrumentationRegistry.getInstrumentation()
        device = UiDevice.getInstance(inst)
        val targetCtx = inst.targetContext
        screenshotsDir = File(targetCtx.getExternalFilesDir(null), "e2e_screenshots").apply {
            mkdirs()
        }
        stageMediaFixtures(inst.context, targetCtx)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun fullFieldWorkflow_onlineDownloadThenAirplaneModeOffline() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        // =====================================================================
        // (a) Onboarding + Real Core Pack Download from Hugging Face to 100%
        // =====================================================================
        val continueBtn = composeRule.onAllNodesWithText("Continuar", substring = true)
        if (continueBtn.fetchSemanticsNodes().isNotEmpty()) {
            captureScreenshot("01_onboarding_tier.png")
            continueBtn.onFirst().performClick()
            composeRule.waitForIdle()
        }

        // Navigate to Mapa -> "Descargar Core Pack" if Core Pack not yet complete
        composeRule.onNodeWithText("Mapa", substring = false).performClick()
        composeRule.waitForIdle()
        val downloadCta = composeRule.onAllNodesWithText("Descargar Core Pack", substring = true)
        if (downloadCta.fetchSemanticsNodes().isNotEmpty()) {
            downloadCta.onFirst().performClick()
            composeRule.waitForIdle()
            val startDownloadBtn = composeRule.onAllNodesWithText("Descargar guía", substring = true)
            if (startDownloadBtn.fetchSemanticsNodes().isNotEmpty()) {
                startDownloadBtn.onFirst().performClick()
            }
            captureScreenshot("01b_core_pack_downloading.png")
            // Wait up to 6 minutes for real Hugging Face Core Pack download (252 MB)
            composeRule.waitUntil(timeoutMillis = 360_000L) {
                composeRule.onAllNodesWithText("listo", substring = true, ignoreCase = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            captureScreenshot("01c_core_pack_ready.png")
            // Back to main scaffold
            composeRule.onNodeWithContentDescription("Volver", ignoreCase = true).performClick()
            composeRule.waitForIdle()
        }

        // =====================================================================
        // (h) Enable Airplane Mode (offline) right after download completes!
        // =====================================================================
        enableAirplaneMode()

        // =====================================================================
        // (b) Map: Verify MapLibre loaded vector tiles (feature count > 0 at Km 18)
        // =====================================================================
        composeRule.onNodeWithText("Mapa", substring = false).performClick()
        composeRule.waitForIdle()
        val km18Count = verifyMapLibreKm18Tiles(composeRule.activity)
        assertTrue("Expected MapLibre rendered features > 0 at Km 18, got $km18Count", km18Count > 0)
        captureScreenshot("02_mapa_km18.png")

        // =====================================================================
        // (c) Camera / Photo ID: Inject Guayacán photo -> Handroanthus chrysanthus in top-3
        // =====================================================================
        composeRule.onNodeWithText("Identificar", substring = false).performClick()
        composeRule.waitForIdle()
        captureScreenshot("03a_camara_en_vivo.png")

        // Pick staged guayacan_e2e.jpg from Gallery
        composeRule.onNodeWithContentDescription("Elegir foto de galería", ignoreCase = true).performClick()
        selectFirstMediaItemInSystemPicker("guayacan_e2e")
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText("Identificar (", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Identificar (", substring = true).performClick()
        composeRule.waitUntil(timeoutMillis = 45_000L) {
            composeRule.onAllNodesWithText("Handroanthus chrysanthus", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("Guayacán amarillo", substring = true, ignoreCase = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }
        captureScreenshot("03b_identificado_guayacan.png")

        // =====================================================================
        // (d) Save sighting & verify it appears in Collection and as Map pin
        // =====================================================================
        val saveBtn = composeRule.onAllNodesWithText("Guardar avistamiento", substring = true)
        if (saveBtn.fetchSemanticsNodes().isNotEmpty()) {
            saveBtn.onFirst().performClick()
        } else {
            composeRule.onNodeWithContentDescription("Guardar avistamiento", ignoreCase = true).performClick()
        }
        composeRule.waitForIdle()

        // =====================================================================
        // (e) Ficha Q&A: "¿En qué mes florece?" returns factual response from ficha
        // =====================================================================
        composeRule.onNodeWithText("Ver ficha", substring = true).performClick()
        composeRule.waitForIdle()
        val qaInput = composeRule.onNode(hasSetTextAction())
        qaInput.performScrollTo()
        qaInput.performTextInput("¿En qué mes florece?")
        composeRule.onNode(hasContentDescription("Enviar", substring = true, ignoreCase = true)).performClick()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("periodos secos", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("florecer", substring = true, ignoreCase = true)
                    .fetchSemanticsNodes().size >= 2
        }
        captureScreenshot("06_ficha_qa.png")

        // Verify Collection tab shows saved sighting
        composeRule.onNodeWithText("Colección", substring = false).performClick()
        composeRule.waitForIdle()
        val sightingsTab = composeRule.onAllNodesWithText("Avistamientos (", substring = true)
        if (sightingsTab.fetchSemanticsNodes().isNotEmpty()) {
            sightingsTab.onFirst().performClick()
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText("Guayacán amarillo", substring = true).assertIsDisplayed()
        captureScreenshot("04_coleccion_avistamiento.png")

        // Verify Map tab shows >= 1 saved sighting pin
        composeRule.onNodeWithText("Mapa", substring = false).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1 avistamientos", substring = true).assertIsDisplayed()
        captureScreenshot("05_mapa_pin.png")

        // =====================================================================
        // (f) Audio: Import Barranquero clip -> Momotus aequatorialis in top-3
        // =====================================================================
        composeRule.onNodeWithText("Ajustes", substring = false).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Identificador de audio (Perch)", substring = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Importar audio", substring = true).performClick()
        selectFileInDocumentsUi("barranquero_test.wav")
        composeRule.waitUntil(timeoutMillis = 60_000L) {
            composeRule.onAllNodesWithText("Momotus aequatorialis", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("Barranquero", substring = true, ignoreCase = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }
        captureScreenshot("07_audio_barranquero.png")

        // =====================================================================
        // (g) Red Night Mode: Screenshot each tab & assert no dominant white pixels
        // =====================================================================
        composeRule.onNodeWithContentDescription("Modo noche rojo", ignoreCase = true).performClick()
        composeRule.waitForIdle()
        Thread.sleep(600)
        assertNightScreenshot("08_night_audio.png")

        composeRule.onNodeWithContentDescription("Volver", ignoreCase = true).performClick()
        composeRule.waitForIdle()
        Thread.sleep(500)
        assertNightScreenshot("09_night_settings.png")

        composeRule.onNodeWithText("Identificar", substring = false).performClick()
        composeRule.waitForIdle()
        Thread.sleep(500)
        assertNightScreenshot("10_night_identify.png")

        composeRule.onNodeWithText("Mapa", substring = false).performClick()
        composeRule.waitForIdle()
        Thread.sleep(1000)
        assertNightScreenshot("11_night_map.png")

        composeRule.onNodeWithText("Colección", substring = false).performClick()
        composeRule.waitForIdle()
        Thread.sleep(500)
        assertNightScreenshot("12_night_collection.png")
    }

    private fun stageMediaFixtures(testCtx: Context, targetCtx: Context) {
        val resolver = targetCtx.contentResolver

        // 1. Guayacán image -> MediaStore.Images.Media (for System Photo Picker)
        runCatching {
            val imgValues = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "guayacan_e2e.jpg")
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
                put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
            }
            val imgUri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, imgValues)
            if (imgUri != null) {
                resolver.openOutputStream(imgUri)?.use { out ->
                    targetCtx.assets.open("species_photos/handroanthus-chrysanthus.webp").use { input ->
                        val bmp = BitmapFactory.decodeStream(input)
                        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
                        bmp.recycle()
                    }
                }
                imgValues.clear()
                imgValues.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(imgUri, imgValues, null, null)
            }
        }

        // 2. Barranquero WAV -> MediaStore.Downloads (for DocumentsUI OpenDocument)
        runCatching {
            val dlValues = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "barranquero_test.wav")
                put(android.provider.MediaStore.Downloads.MIME_TYPE, "audio/wav")
                put(android.provider.MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
            }
            val dlUri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, dlValues)
            if (dlUri != null) {
                resolver.openOutputStream(dlUri)?.use { out ->
                    testCtx.assets.open("barranquero_test.wav").use { input ->
                        input.copyTo(out)
                    }
                }
                dlValues.clear()
                dlValues.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(dlUri, dlValues, null, null)
            }
        }
    }

    private fun enableAirplaneMode() {
        runCatching {
            device.executeShellCommand("svc wifi disable")
            device.executeShellCommand("svc data disable")
            device.executeShellCommand("cmd connectivity airplane-mode enable")
            Thread.sleep(1500)
        }
    }

    private fun verifyMapLibreKm18Tiles(activity: Activity): Int {
        val count = AtomicInteger(0)
        val latch = CountDownLatch(1)
        activity.runOnUiThread {
            val mapView = findViewByType(activity.window.decorView, MapView::class.java)
            if (mapView == null) {
                latch.countDown()
                return@runOnUiThread
            }
            mapView.getMapAsync { map ->
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(3.505, -76.625), 13.5))
                mapView.postDelayed({
                    val rect = RectF(0f, 0f, mapView.width.toFloat(), mapView.height.toFloat())
                    val features = map.queryRenderedFeatures(
                        rect,
                        "roads",
                        "landuse-park",
                        "earth",
                        "water",
                        "buildings",
                    )
                    count.set(features.size)
                    latch.countDown()
                }, 4000L)
            }
        }
        latch.await(15, TimeUnit.SECONDS)
        return count.get()
    }

    private fun <T : View> findViewByType(root: View, clazz: Class<T>): T? {
        if (clazz.isInstance(root)) return clazz.cast(root)
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findViewByType(root.getChildAt(i), clazz)
                if (found != null) return found
            }
        }
        return null
    }

    private fun selectFirstMediaItemInSystemPicker(nameHint: String) {
        device.waitForIdle(2000)
        val byName = device.findObject(By.textContains(nameHint))
        if (byName != null) {
            byName.click()
            return
        }
        // System Photo Picker thumbnail (ImageView inside RecyclerView/Compose grid)
        val thumb = device.wait(
            Until.findObject(By.pkg("com.google.android.providers.media.module").clazz("android.widget.ImageView")),
            5000,
        ) ?: device.wait(Until.findObject(By.descContains("Photo")), 3000)
        thumb?.click()
        Thread.sleep(1000)
    }

    private fun selectFileInDocumentsUi(filename: String) {
        device.waitForIdle(2000)
        val direct = device.wait(Until.findObject(By.textContains(filename)), 4000)
        if (direct != null) {
            direct.click()
            return
        }
        // Open Downloads or search in DocumentsUI
        val searchBtn = device.findObject(By.descContains("Search"))
            ?: device.findObject(By.res("com.google.android.documentsui:id/option_menu_search"))
        if (searchBtn != null) {
            searchBtn.click()
            val edit = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 2000)
            edit?.text = filename
            device.pressEnter()
            val hit = device.wait(Until.findObject(By.textContains(filename)), 4000)
            hit?.click()
        }
    }

    private fun captureScreenshot(name: String): File {
        val out = File(screenshotsDir, name)
        device.takeScreenshot(out)
        return out
    }

    private fun assertNightScreenshot(name: String) {
        val file = captureScreenshot(name)
        val bmp = BitmapFactory.decodeFile(file.absolutePath)
            ?: error("Failed to decode screenshot $name")
        try {
            var whiteCount = 0
            var total = 0
            // Sample every 4th pixel for speed
            for (y in 0 until bmp.height step 4) {
                for (x in 0 until bmp.width step 4) {
                    val px = bmp.getPixel(x, y)
                    val r = (px shr 16) and 0xFF
                    val g = (px shr 8) and 0xFF
                    val b = px and 0xFF
                    if (r > 190 && g > 190 && b > 190) {
                        whiteCount++
                    }
                    total++
                }
            }
            val whiteRatio = whiteCount.toDouble() / total.coerceAtLeast(1)
            assertTrue(
                "Night mode screenshot $name has too many bright/white pixels: ${(whiteRatio * 100).toInt()}%",
                whiteRatio < 0.03,
            )
        } finally {
            bmp.recycle()
        }
    }
}

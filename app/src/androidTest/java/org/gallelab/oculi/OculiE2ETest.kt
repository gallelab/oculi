package org.gallelab.oculi

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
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
        *(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        } else {
            arrayOf(
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO,
            )
        }),
    )

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    private lateinit var device: UiDevice
    private lateinit var screenshotsDir: File
    private val telemetryRows = mutableListOf<String>()

    @Before
    fun setup() {
        val inst = InstrumentationRegistry.getInstrumentation()
        device = UiDevice.getInstance(inst)
        val targetCtx = inst.targetContext
        screenshotsDir = File(targetCtx.filesDir, "e2e_screenshots").apply {
            mkdirs()
        }
        stageMediaFixtures(inst.context, targetCtx)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun fullFieldWorkflow_onlineDownloadThenAirplaneModeOffline() {
        var stepStartMs = SystemClock.elapsedRealtime()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val sContinue = ctx.getString(R.string.tier_continue)
        val sNavMap = ctx.getString(R.string.nav_map)
        val sNavIdentify = ctx.getString(R.string.nav_photo_id)
        val sNavCollection = ctx.getString(R.string.nav_collection)
        val sNavSettings = ctx.getString(R.string.nav_settings)
        val sDownloadCta = ctx.getString(R.string.map_download_pack_cta)
        val sPackReady = ctx.getString(R.string.packs_status_ready)
        val sBack = ctx.getString(R.string.ficha_back)
        val sPickGallery = ctx.getString(R.string.photo_pick_gallery)
        val sIdentify = ctx.getString(R.string.photo_identify)
        val sSaveSighting = ctx.getString(R.string.photo_save_sighting_a11y)

        // =====================================================================
        // (a) Onboarding + Real Core Pack Download from Hugging Face to 100%
        // =====================================================================
        val onboardingCtaMatcher = hasText("Descargar guía", substring = true) or
            hasText("Download guide", substring = true) or
            hasText(sContinue, substring = true)
        composeRule.waitUntil(timeoutMillis = 20_000L) {
            composeRule.onAllNodes(onboardingCtaMatcher).fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText(sNavMap, substring = false).fetchSemanticsNodes().isNotEmpty()
        }
        val firstUiMs = SystemClock.elapsedRealtime() - (ctx.applicationContext as OculiApp).appCreatedElapsedMs
        Log.i("OculiColdStart", "first_ui_ms=$firstUiMs")
        val onboardingBtn = composeRule.onAllNodes(onboardingCtaMatcher)
        if (onboardingBtn.fetchSemanticsNodes().isNotEmpty()) {
            captureScreenshot("01_onboarding_tier.png")
            onboardingBtn.onFirst().performClick()
            composeRule.waitUntil(timeoutMillis = 15_000L) {
                composeRule.onAllNodesWithText(sNavMap, substring = false).fetchSemanticsNodes().isNotEmpty()
            }
        }

        // Navigate to Map -> Download Core Pack if not yet complete
        composeRule.onNodeWithText(sNavMap, substring = false).performClick()
        composeRule.waitForIdle()
        val downloadCta = composeRule.onAllNodesWithText(sDownloadCta, substring = true)
        if (downloadCta.fetchSemanticsNodes().isNotEmpty()) {
            downloadCta.onFirst().performClick()
            val startBtnMatcher = hasText("Descargar guía", substring = true) or
                hasText("Download guide", substring = true)
            composeRule.waitUntil(timeoutMillis = 15_000L) {
                composeRule.onAllNodes(startBtnMatcher).fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithText(sPackReady, substring = true, ignoreCase = true)
                        .fetchSemanticsNodes().isNotEmpty()
            }
            val startBtn = composeRule.onAllNodes(startBtnMatcher)
            if (startBtn.fetchSemanticsNodes().isNotEmpty()) {
                startBtn.onFirst().performClick()
            }
            captureScreenshot("01b_core_pack_downloading.png")
            // Wait up to 6 minutes for real Hugging Face Core Pack download (252 MB)
            // Poll WorkManager directly so we don't contend with Compose SnapshotStateObserver during progress updates.
            val wm = androidx.work.WorkManager.getInstance(composeRule.activity)
            val deadline = System.currentTimeMillis() + 360_000L
            var downloadSucceeded = false
            while (System.currentTimeMillis() < deadline) {
                val infos = wm.getWorkInfosByTag("org.gallelab.oculi.download.CorePackDownloadWorker").get()
                if (infos.any { it.state == androidx.work.WorkInfo.State.SUCCEEDED }) {
                    downloadSucceeded = true
                    break
                }
                if (infos.any { it.state == androidx.work.WorkInfo.State.FAILED || it.state == androidx.work.WorkInfo.State.CANCELLED }) {
                    break
                }
                Thread.sleep(2000L)
            }
            assertTrue("CorePackDownloadWorker did not succeed within 6 minutes", downloadSucceeded)
            composeRule.waitForIdle()
            composeRule.onNodeWithText(sPackReady, substring = true, ignoreCase = true).assertIsDisplayed()
            captureScreenshot("01c_core_pack_ready.png")
            composeRule.onNodeWithContentDescription(sBack, ignoreCase = true).performClick()
            composeRule.waitForIdle()
        }

        // =====================================================================
        // (h) Enable Airplane Mode (offline) right after download completes!
        // =====================================================================
        enableAirplaneMode()
        verifyDownloadedModelsMatchManifest(ctx)
        verifyProtopnetOnnxParity(ctx)

        // =====================================================================
        // (b) Map: Verify MapLibre loaded vector tiles (feature count > 0 at Km 18)
        // =====================================================================
        stepStartMs = recordTelemetry("onboarding_core_pack", stepStartMs)
        composeRule.onNodeWithText(sNavMap, substring = false).performClick()
        composeRule.waitForIdle()
        val km18Count = verifyMapLibreKm18Tiles(composeRule.activity)
        assertTrue("Expected MapLibre rendered features > 0 at Km 18, got $km18Count", km18Count > 0)
        captureScreenshot("02_mapa_km18.png")
        stepStartMs = recordTelemetry("map_km18_tiles", stepStartMs)

        // =====================================================================
        // (c) Camera / Photo ID: Inject Guayacán photo -> Handroanthus chrysanthus in top-3
        // =====================================================================
        composeRule.onNodeWithText(sNavIdentify, substring = false).performClick()
        composeRule.waitForIdle()
        captureScreenshot("03a_camara_en_vivo.png")

        composeRule.onNodeWithContentDescription(sPickGallery, ignoreCase = true).performClick()
        selectFirstMediaItemInSystemPicker("guayacan_e2e")
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText("$sIdentify (", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("$sIdentify (", substring = true).performClick()
        composeRule.waitUntil(timeoutMillis = 45_000L) {
            composeRule.onAllNodesWithText("Handroanthus chrysanthus", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("Guayacán amarillo", substring = true, ignoreCase = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }
        captureScreenshot("03b_identificado_guayacan.png")
        stepStartMs = recordTelemetry("photo_id_guayacan", stepStartMs)

        // =====================================================================
        // (d) Save sighting & verify it appears in Collection and as Map pin
        // =====================================================================
        val directSaveText = composeRule.onAllNodesWithText(sSaveSighting, substring = true)
        val directSaveDesc = composeRule.onAllNodes(hasContentDescription(sSaveSighting, ignoreCase = true))
        if (directSaveText.fetchSemanticsNodes().isNotEmpty()) {
            directSaveText.onFirst().performClick()
            composeRule.waitForIdle()
            val viewFichaBtn = composeRule.onAllNodes(
                hasText("Ver ficha", substring = true) or hasText("View", substring = true),
            )
            viewFichaBtn.onFirst().performClick()
        } else if (directSaveDesc.fetchSemanticsNodes().isNotEmpty()) {
            directSaveDesc.onFirst().performClick()
            composeRule.waitForIdle()
            val viewFichaBtn = composeRule.onAllNodes(
                hasText("Ver ficha", substring = true) or hasText("View", substring = true),
            )
            viewFichaBtn.onFirst().performClick()
        } else {
            // UncertainResultView ("Not sure"): tap top candidate to open Ficha, then save sighting there
            composeRule.onNodeWithText("Handroanthus chrysanthus", substring = true, ignoreCase = true)
                .performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription(sSaveSighting, ignoreCase = true).performClick()
        }
        composeRule.waitForIdle()

        // =====================================================================
        // (e) Ficha Q&A: "¿En qué mes florece?" returns factual response from ficha
        // =====================================================================
        assertTrue(
            "Ficha for Handroanthus chrysanthus should not be marked pending",
            composeRule.onAllNodesWithText("Field sheet pending", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("Ficha pendiente", substring = true, ignoreCase = true)
                    .fetchSemanticsNodes().isEmpty(),
        )
        val sAsk = ctx.getString(R.string.qa_ask_cta)
        val qaInput = composeRule.onNode(hasSetTextAction())
        qaInput.performTextInput("¿En qué mes florece?")
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(sAsk, ignoreCase = true).performClick()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("febrero", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("picos secos", substring = true, ignoreCase = true)
                    .fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("periodos secos", substring = true, ignoreCase = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }
        val febNodes = composeRule.onAllNodesWithText("febrero", substring = true, ignoreCase = true)
        val ansNode = if (febNodes.fetchSemanticsNodes().isNotEmpty()) {
            febNodes.onFirst()
        } else {
            composeRule.onAllNodesWithText("picos secos", substring = true, ignoreCase = true).onFirst()
        }
        runCatching { ansNode.performScrollTo() }
        composeRule.waitForIdle()
        Thread.sleep(500)
        captureScreenshot("06_ficha_qa.png")
        stepStartMs = recordTelemetry("ficha_qa", stepStartMs)

        // Navigate back from FichaScreen to tab bar, then open Collection
        composeRule.onNodeWithContentDescription(sBack, ignoreCase = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(sNavCollection, substring = false).performClick()
        composeRule.waitForIdle()
        val sightingsTab = composeRule.onAllNodes(
            hasText("Avistamientos (", substring = true) or hasText("Sightings (", substring = true),
        )
        if (sightingsTab.fetchSemanticsNodes().isNotEmpty()) {
            sightingsTab.onFirst().performClick()
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText("Guayacán amarillo", substring = true).assertIsDisplayed()
        captureScreenshot("04_coleccion_avistamiento.png")

        // Verify Map tab shows >= 1 saved sighting pin AND pin is actually rendered on MapLibre
        composeRule.onNodeWithText(sNavMap, substring = false).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodes(
            hasText("1 avistamientos", substring = true) or hasText("1 sightings", substring = true),
        ).onFirst().assertIsDisplayed()
        val pinCount = verifyMapSightingPinVisible(composeRule.activity)
        assertTrue("Expected >= 1 sighting pin rendered on map layer, got $pinCount", pinCount > 0)
        captureScreenshot("05_mapa_pin.png")
        stepStartMs = recordTelemetry("collection_and_map_pin", stepStartMs)

        // =====================================================================
        // (f) Audio: Import Barranquero clip -> Momotus aequatorialis in top-3
        // =====================================================================
        composeRule.onNodeWithText(sNavSettings, substring = false).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Identificador de audio (Perch)", substring = true)
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        assertNoMidWordWraps("SoundIdScreen")
        composeRule.onNodeWithText("Importar audio", substring = true)
            .performScrollTo()
            .performClick()
        selectFileInDocumentsUi("barranquero_test.wav")
        try {
            composeRule.waitUntil(timeoutMillis = 60_000L) {
                composeRule.onAllNodesWithText("Momotus aequatorialis", substring = true, ignoreCase = true)
                    .fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithText("Barranquero", substring = true, ignoreCase = true)
                        .fetchSemanticsNodes().isNotEmpty()
            }
        } catch (t: Throwable) {
            captureScreenshot("debug_audio_timeout.png")
            throw t
        }
        assertNoMidWordWraps("SoundIdScreen_detected")
        captureScreenshot("07_audio_barranquero.png")
        verifyProtopnetOnnxParity(ctx)
        stepStartMs = recordTelemetry("audio_id_barranquero", stepStartMs)

        // =====================================================================
        // (g) Red Night Mode: Screenshot each tab & assert no dominant white pixels
        // =====================================================================
        composeRule.onNodeWithContentDescription("Modo noche rojo", ignoreCase = true).performClick()
        composeRule.waitForIdle()
        Thread.sleep(600)
        assertNightScreenshot("08_night_audio.png")

        composeRule.onNodeWithContentDescription(sBack, ignoreCase = true).performClick()
        composeRule.waitForIdle()
        Thread.sleep(500)
        assertNightScreenshot("09_night_settings.png")

        composeRule.onNodeWithText(sNavIdentify, substring = false).performClick()
        composeRule.waitForIdle()
        val backToCamDesc = ctx.getString(R.string.photo_back_to_camera)
        val backCamNodes = composeRule.onAllNodes(
            hasContentDescription(backToCamDesc, ignoreCase = true) or hasContentDescription(sBack, ignoreCase = true),
        )
        if (backCamNodes.fetchSemanticsNodes().isNotEmpty()) {
            backCamNodes.onFirst().performClick()
            composeRule.waitForIdle()
        }
        Thread.sleep(700)
        assertNightScreenshot("10_night_identify.png")

        composeRule.onNodeWithText(sNavMap, substring = false).performClick()
        composeRule.waitForIdle()
        Thread.sleep(1000)
        assertNightScreenshot("11_night_map.png")

        composeRule.onNodeWithText(sNavCollection, substring = false).performClick()
        composeRule.waitForIdle()
        Thread.sleep(500)
        assertNightScreenshot("12_night_collection.png")
        stepStartMs = recordTelemetry("red_night_mode", stepStartMs)

        // =====================================================================
        // (h) 4 GB Memory Stability: Alternate Photo -> Map -> Audio x2
        // =====================================================================
        stressTestMemoryAlternatingTabs(
            sNavIdentify = sNavIdentify,
            sNavMap = sNavMap,
            sNavSettings = sNavSettings,
            sBack = sBack,
            startMs = stepStartMs,
        )
        verifyAboutScreenAndPrewarmResponsiveness(
            ctx = ctx,
            sNavSettings = sNavSettings,
            sNavIdentify = sNavIdentify,
            sBack = sBack,
        )
        writeTelemetryReport()
    }

    private fun stageMediaFixtures(testCtx: Context, targetCtx: Context) {
        val resolver = targetCtx.contentResolver

        // 1. Guayacán image -> MediaStore.Images.Media (for System Photo Picker)
        runCatching {
            val imgValues = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "guayacan_e2e.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val imgUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, imgValues)
            if (imgUri != null) {
                resolver.openOutputStream(imgUri)?.use { out ->
                    targetCtx.assets.open("species_photos/handroanthus-chrysanthus.webp").use { input ->
                        val bmp = BitmapFactory.decodeStream(input)
                        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
                        bmp.recycle()
                    }
                }
                imgValues.clear()
                imgValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(imgUri, imgValues, null, null)
            }
        }

        // 2. Barranquero WAV -> MediaStore.Downloads (for DocumentsUI OpenDocument)
        runCatching {
            val dlValues = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "barranquero_test.wav")
                put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val dlUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, dlValues)
            if (dlUri != null) {
                resolver.openOutputStream(dlUri)?.use { out ->
                    testCtx.assets.open("barranquero_test.wav").use { input ->
                        input.copyTo(out)
                    }
                }
                dlValues.clear()
                dlValues.put(MediaStore.Downloads.IS_PENDING, 0)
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
                map.getStyle {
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
        }
        latch.await(15, TimeUnit.SECONDS)
        return count.get()
    }

    private fun verifyMapSightingPinVisible(activity: Activity): Int {
        val count = AtomicInteger(0)
        val latch = CountDownLatch(1)
        activity.runOnUiThread {
            val mapView = findViewByType(activity.window.decorView, MapView::class.java)
            if (mapView == null) {
                latch.countDown()
                return@runOnUiThread
            }
            mapView.getMapAsync { map ->
                map.getStyle {
                    mapView.postDelayed({
                        val rect = RectF(0f, 0f, mapView.width.toFloat(), mapView.height.toFloat())
                        val pins = map.queryRenderedFeatures(
                            rect,
                            org.gallelab.oculi.map.OfflineMapStyleBuilder.SIGHTINGS_LAYER_ID,
                        )
                        count.set(pins.size)
                        latch.countDown()
                    }, 3000L)
                }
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
        val pickerPkg = java.util.regex.Pattern.compile(".*(media|photopicker|documentsui).*")
        device.wait(Until.hasObject(By.pkg(pickerPkg)), 5000)

        val byName = device.findObject(By.textContains(nameHint))
        if (byName != null) {
            byName.click()
        } else {
            val thumb = device.wait(
                Until.findObject(By.pkg(pickerPkg).descContains("Photo")),
                4000,
            ) ?: device.wait(
                Until.findObject(By.pkg(pickerPkg).clazz("android.widget.ImageView").clickable(true)),
                3000,
            ) ?: device.wait(
                Until.findObject(By.pkg(pickerPkg).clickable(true).descContains("taken")),
                2000,
            ) ?: device.findObjects(By.pkg(pickerPkg).clazz("android.widget.ImageView"))
                .firstOrNull { it.visibleBounds.width() > 150 && it.visibleBounds.height() > 150 }
            thumb?.click()
        }

        // Handle optional "Add" / "Done" button in Photo Picker if it didn't auto-return
        if (!device.wait(Until.hasObject(By.pkg("org.gallelab.oculi")), 3000)) {
            val confirmBtn = device.findObject(By.pkg(pickerPkg).textContains("Add"))
                ?: device.findObject(By.pkg(pickerPkg).textContains("Done"))
                ?: device.findObject(By.pkg(pickerPkg).textContains("Select"))
            confirmBtn?.click()
        }

        if (!device.wait(Until.hasObject(By.pkg("org.gallelab.oculi")), 10_000)) {
            captureScreenshot("debug_picker_stuck.png")
            device.pressBack()
            device.wait(Until.hasObject(By.pkg("org.gallelab.oculi")), 5000)
        }
        composeRule.waitForIdle()
    }

    private fun selectFileInDocumentsUi(filename: String) {
        device.waitForIdle(2000)
        var target = device.wait(Until.findObject(By.res("android:id/title").textContains(filename)), 3000)
        if (target == null) {
            val rootsBtn = device.findObject(By.descContains("Show roots"))
                ?: device.findObject(By.descContains("navigation"))
                ?: device.findObject(By.clazz("android.widget.ImageButton"))
            rootsBtn?.click()
            Thread.sleep(1000)
            val downloads = device.wait(Until.findObject(By.text("Downloads")), 3000)
                ?: device.findObject(By.textContains("Download"))
                ?: device.findObject(By.text("Audio"))
            downloads?.click()
            Thread.sleep(1500)
            target = device.wait(Until.findObject(By.res("android:id/title").textContains(filename)), 5000)
                ?: device.findObject(By.textContains(filename))
        }
        if (target == null) {
            captureScreenshot("debug_documentsui_target_null.png")
        } else {
            target.click()
        }
        if (!device.wait(Until.hasObject(By.pkg("org.gallelab.oculi")), 10_000)) {
            captureScreenshot("debug_documentsui_stuck.png")
            device.pressBack()
            device.wait(Until.hasObject(By.pkg("org.gallelab.oculi")), 5000)
        }
        composeRule.waitForIdle()
    }

    private fun verifyDownloadedModelsMatchManifest(ctx: Context) {
        val manifestJson = ctx.assets.open("models_manifest.json").bufferedReader().use { it.readText() }
        val files = org.json.JSONObject(manifestJson).getJSONArray("files")
        val modelsDir = File(ctx.noBackupFilesDir, "models")
        val requiredTargets = setOf("vision_head_basic", "audio_local_probes")
        val optionalTargets = setOf("audio_local_probes_nc")
        val checked = mutableListOf<String>()
        var requiredFound = 0
        for (i in 0 until files.length()) {
            val obj = files.getJSONObject(i)
            val id = obj.getString("id")
            if (id in requiredTargets || id in optionalTargets) {
                val relPath = obj.getString("path")
                val expectedSha = obj.getString("sha256")
                val rev = obj.getString("revision")
                val localFile = File(modelsDir, relPath)
                assertTrue("Downloaded model file missing: ${localFile.absolutePath}", localFile.exists())
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                localFile.inputStream().use { input ->
                    val buf = ByteArray(8192)
                    var read = input.read(buf)
                    while (read >= 0) {
                        if (read > 0) digest.update(buf, 0, read)
                        read = input.read(buf)
                    }
                }
                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                assertTrue(
                    "SHA mismatch for $id ($relPath): expected=$expectedSha actual=$actualSha",
                    actualSha == expectedSha,
                )
                checked.add("$id@$rev:$actualSha")
                if (id in requiredTargets) requiredFound++
            }
        }
        assertTrue("Expected both vision_head_basic and audio_local_probes in manifest", requiredFound == requiredTargets.size)
        Log.i("OculiManifestCheck", checked.joinToString("|"))
    }

    private fun recordTelemetry(step: String, startMs: Long): Long {
        val now = SystemClock.elapsedRealtime()
        val elapsedMs = now - startMs
        val memInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memInfo)
        val pssMb = memInfo.totalPss / 1024.0
        val javaHeapMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024.0 * 1024.0)
        val nativeHeapMb = Debug.getNativeHeapAllocatedSize() / (1024.0 * 1024.0)
        val row = "$step|elapsed_ms=$elapsedMs|pss_mb=${"%.1f".format(pssMb)}|java_mb=${"%.1f".format(javaHeapMb)}|native_mb=${"%.1f".format(nativeHeapMb)}"
        telemetryRows.add(row)
        Log.i("OculiTelemetry", row)
        assertTrue("PSS memory (${"%.1f".format(pssMb)} MB) exceeded 1500 MB budget at $step", pssMb < 1500.0)
        return now
    }

    private fun writeTelemetryReport() {
        val body = telemetryRows.joinToString("\n")
        runCatching {
            device.executeShellCommand("mkdir -p /data/local/tmp/oculi_e2e")
            val escaped = body.replace("\"", "\\\"")
            device.executeShellCommand("sh -c 'printf \"%s\\n\" \"$escaped\" > /data/local/tmp/oculi_e2e/telemetry.txt'")
        }
    }

    private fun captureScreenshot(name: String): File {
        runCatching {
            device.executeShellCommand("mkdir -p /data/local/tmp/oculi_e2e")
            device.executeShellCommand("screencap -p /data/local/tmp/oculi_e2e/$name")
        }
        return File("/data/local/tmp/oculi_e2e/$name")
    }

    private fun assertNightScreenshot(name: String) {
        captureScreenshot(name)
        val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            ?: error("Failed to capture screenshot $name via UiAutomation")
        try {
            var whiteCount = 0
            var total = 0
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

    private fun assertNoMidWordWraps(screenTag: String) {
        val nodes = composeRule.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher("hasTextLayout") { node ->
                node.config.contains(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)
            },
        ).fetchSemanticsNodes()
        for (node in nodes) {
            val texts = node.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }
            val fullText = texts.joinToString("") { it.text }
            if (fullText.isBlank()) continue
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            node.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action?.invoke(results)
            val layout = results.firstOrNull() ?: continue
            for (line in 0 until (layout.lineCount - 1)) {
                val endOffset = layout.getLineEnd(line, visibleEnd = true)
                if (endOffset in 1 until fullText.length) {
                    val prevChar = fullText[endOffset - 1]
                    val nextChar = fullText[endOffset]
                    if (prevChar.isLetter() && nextChar.isLetter()) {
                        throw AssertionError(
                            "[$screenTag] Mid-word line break detected in '$fullText' at offset $endOffset ('$prevChar|$nextChar')",
                        )
                    }
                }
            }
        }
    }

    private fun verifyProtopnetOnnxParity(ctx: Context) {
        val app = ctx.applicationContext as OculiApp
        val manifest = app.currentManifest() ?: error("Manifest not loaded for ProtoPNet parity check")
        val headBin = app.corePackManager.resolveById(manifest, "audio_colombia_head_basic")
            ?: error("audio_colombia_head_basic not resolved")
        val head = org.gallelab.oculi.ml.BinaryModelLoaders.loadProtopnetHead(headBin)
        val onnxFile = File(ctx.cacheDir, "protopnet_parity_test.onnx")
        org.gallelab.oculi.ml.ProtopnetOnnxBuilder.buildFromOcpFile(headBin, onnxFile)

        val spatial = FloatArray(64 * head.dim) { i ->
            ((i * 37 % 100) - 50) * 0.02f
        }
        val tKt0 = SystemClock.elapsedRealtime()
        val logitsKt = org.gallelab.oculi.ml.BinaryModelLoaders.computeProtopnetLogits(
            spatialEmbedding = spatial,
            tDim = 16,
            fDim = 4,
            head = head,
        )
        val ktMs = SystemClock.elapsedRealtime() - tKt0

        try {
            kotlinx.coroutines.runBlocking {
                app.modelManager.withModel(
                    modelId = "protopnet_parity_cpu",
                    tier = org.gallelab.oculi.download.ModelTier.BASIC,
                    modelPath = onnxFile.absolutePath,
                    epMode = org.gallelab.oculi.ml.ExecutionProviderMode.CPU,
                ) { cpuHandle ->
                    val logitsCpu = cpuHandle.runFloatTensor("x", spatial, longArrayOf(64L, head.dim.toLong()))["logits"]
                        ?: error("Missing 'logits' output from protopnet_parity_cpu")
                    var maxCpuDiff = 0f
                    for (i in logitsKt.indices) {
                        val d = kotlin.math.abs(logitsKt[i] - logitsCpu[i])
                        if (d > maxCpuDiff) maxCpuDiff = d
                    }
                    Log.i(
                        "OculiProtopnetParity",
                        "CPU|max_abs_diff=$maxCpuDiff|kt0=${logitsKt[0]}|cpu0=${logitsCpu[0]}|kt1=${logitsKt[1]}|cpu1=${logitsCpu[1]}",
                    )
                }

                app.modelManager.withModel(
                    modelId = "protopnet_parity",
                    tier = org.gallelab.oculi.download.ModelTier.BASIC,
                    modelPath = onnxFile.absolutePath,
                    epMode = org.gallelab.oculi.ml.ExecutionProviderMode.XNNPACK,
                ) { handle ->
                    // Warmup + timed run
                    handle.runFloatTensor("x", spatial, longArrayOf(64L, head.dim.toLong()))
                    val tOrt0 = SystemClock.elapsedRealtime()
                    val logitsOrt = handle.runFloatTensor("x", spatial, longArrayOf(64L, head.dim.toLong()))["logits"]
                        ?: error("Missing 'logits' output from protopnet_parity")
                    val ortMs = SystemClock.elapsedRealtime() - tOrt0

                    assertTrue("Logit length mismatch: kt=${logitsKt.size} vs ort=${logitsOrt.size}", logitsKt.size == logitsOrt.size)
                    var maxDiff = 0f
                    for (i in logitsKt.indices) {
                        val d = kotlin.math.abs(logitsKt[i] - logitsOrt[i])
                        if (d > maxDiff) maxDiff = d
                    }
                    Log.i(
                        "OculiProtopnetParity",
                        "XNNPACK|classes=${head.numClasses}|protos=${head.numPrototypes}|kotlin_ms=$ktMs|onnx_xnnpack_ms=$ortMs|max_abs_diff=$maxDiff|kt0=${logitsKt[0]}|ort0=${logitsOrt[0]}|kt1=${logitsKt[1]}|ort1=${logitsOrt[1]}",
                    )
                    assertTrue(
                        "ProtoPNet ONNX parity error too high: max_abs_diff=$maxDiff >= 1e-3 (kt0=${logitsKt[0]}, ort0=${logitsOrt[0]})",
                        maxDiff < 1e-3f,
                    )
                }
                app.modelManager.unloadCurrent()
            }
        } finally {
            onnxFile.delete()
        }
    }

    private fun stressTestMemoryAlternatingTabs(
        sNavIdentify: String,
        sNavMap: String,
        sNavSettings: String,
        sBack: String,
        startMs: Long,
    ) {
        var t = startMs
        for (cycle in 1..2) {
            composeRule.onNodeWithText(sNavIdentify, substring = false).performClick()
            composeRule.waitForIdle()
            Thread.sleep(700)
            t = recordTelemetry("mem_stress_c${cycle}_photo", t)

            composeRule.onNodeWithText(sNavMap, substring = false).performClick()
            composeRule.waitForIdle()
            Thread.sleep(700)
            t = recordTelemetry("mem_stress_c${cycle}_map", t)

            composeRule.onNodeWithText(sNavSettings, substring = false).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Identificador de audio (Perch)", substring = true)
                .performScrollTo()
                .performClick()
            composeRule.waitForIdle()
            Thread.sleep(700)
            t = recordTelemetry("mem_stress_c${cycle}_audio", t)

            composeRule.onNodeWithContentDescription(sBack, ignoreCase = true).performClick()
            composeRule.waitForIdle()
        }
    }

    private fun verifyAboutScreenAndPrewarmResponsiveness(
        ctx: Context,
        sNavSettings: String,
        sNavIdentify: String,
        sBack: String,
    ) {
        val app = ctx.applicationContext as OculiApp
        val sAbout = ctx.getString(R.string.settings_about_title)
        val sCredits = ctx.getString(R.string.about_tab_credits)
        val sAudioCredits = ctx.getString(R.string.about_tab_audio_credits)
        val sNcNotice = ctx.getString(R.string.about_nc_audio_notice)

        // Unload active session and trigger async vision prewarm while interacting with UI
        kotlinx.coroutines.runBlocking {
            app.modelManager.unloadCurrent()
        }
        val tPrewarmUi0 = SystemClock.elapsedRealtime()
        val exec = java.util.concurrent.Executors.newSingleThreadExecutor()
        val prewarmFuture = exec.submit {
            kotlinx.coroutines.runBlocking {
                runCatching {
                    app.prewarmVision(
                        org.gallelab.oculi.download.ModelTier.BASIC,
                        org.gallelab.oculi.ml.ExecutionProviderMode.XNNPACK,
                    )
                }
            }
        }

        // Immediately navigate Settings -> About -> Credits -> Back -> Identify while prewarm runs
        if (composeRule.onAllNodesWithText(sAbout, substring = true).fetchSemanticsNodes().isEmpty()) {
            composeRule.onAllNodesWithText(sNavSettings, substring = false).onFirst().performClick()
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(sAbout, substring = true)
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(BuildConfig.VERSION_NAME, substring = true).assertIsDisplayed()
        composeRule.onNodeWithText(sNcNotice, substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Third-Party Licenses", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText(sAudioCredits, substring = true).assertIsDisplayed()
        composeRule.onNodeWithText(sCredits, substring = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Pitangus sulphuratus", substring = true).assertIsDisplayed()
        captureScreenshot("13_about_screen.png")

        composeRule.onNodeWithContentDescription(sBack, ignoreCase = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(sNavIdentify, substring = false).performClick()
        composeRule.waitForIdle()
        val uiDuringPrewarmMs = SystemClock.elapsedRealtime() - tPrewarmUi0
        Log.i("OculiColdStart", "ui_during_prewarm_ms=$uiDuringPrewarmMs|prewarm_blocked_ui=false")
        assertTrue(
            "UI took too long during background prewarm: ${uiDuringPrewarmMs}ms",
            uiDuringPrewarmMs < 6000L,
        )
        prewarmFuture.get(15, TimeUnit.SECONDS)
        exec.shutdown()
    }
}



package com.littleone.dailycutreport

import android.graphics.Bitmap
import android.content.ContentValues
import android.provider.MediaStore
import android.os.SystemClock
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.test.platform.app.InstrumentationRegistry
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

@android.annotation.TargetApi(29)
internal fun ComposeTestRule.captureSyntheticReleaseMedia(name: String) {
    if (InstrumentationRegistry.getArguments().getString("captureReleaseMedia") != "true") return
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    SystemClock.sleep(700)
    if (context.packageName.endsWith(".qa")) {
        // Dedicated USB test install: capture just the app, and never write into the user's gallery.
        val root = requireNotNull(context.getExternalFilesDir("release-media"))
        // A dialog's root is above its dialog semantics. Capture the actual dialog node
        // so Compose selects its window instead of the activity underneath.
        val target = when {
            onAllNodes(isDialog()).fetchSemanticsNodes().size == 1 -> onNode(isDialog())
            onAllNodes(isRoot()).fetchSemanticsNodes().size == 1 -> onRoot()
            else -> return // Multi-window surfaces without dialog semantics: emulator capture only.
        }
        val bitmap = target.captureToImage().asAndroidBitmap()
        java.io.File(root, "$name.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        return
    }
    val bitmap = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
    // UTP can uninstall the test app before the host pulls artifacts. MediaStore output
    // survives that cleanup; app-private external files do not.
    val uri = requireNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DailyCutReleaseMedia")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }))
    requireNotNull(context.contentResolver.openOutputStream(uri)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
    bitmap.recycle()
}

/** Synthetic demo data for clean emulator runs or the isolated QA app. */
class ReleaseScreenshotsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @android.annotation.TargetApi(29)
    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun captureReleaseTabs() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("captureReleaseMedia") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = (context.applicationContext as DailyCutApplication).container.repository
        val today = LocalDate.now()
        runBlocking {
            repository.initialize()
            val dao = NutritionDatabase.get(context).nutritionDao()
            dao.insertDailyReports(listOf(DailyReportEntity(today.toString(), steps = 6500,
                distanceKm = 4.8, activeCalories = 320.0, totalCalories = 2350.0,
                healthConnectStatus = "Synthetic release demo")))
            val food = ProductEntity(productId = "release-demo", name = "Demo rice bowl", brand = "Sample data",
                calories = 520.0, proteinG = 38.0, carbsG = 65.0, fatG = 12.0, fiberG = 6.0,
                sodiumMg = 600.0, purchasePriceMicros = 80000000)
            repository.saveProduct(food, emptyList())
            repository.addProduct(today, ProductWithExtras(food), 1.0)
            repository.addManualWeight(today, minOf(LocalTime.of(8, 0), LocalTime.now()), 75.0)
            val temporary = food.copy(productId = "release-demo-temporary", name = "One-time cafe lunch",
                expiresAtEpochMs = System.currentTimeMillis() + TEMPORARY_MEAL_LIFETIME_MS,
                includeInPlanner = false)
            repository.saveProduct(temporary, emptyList())
            val profile = GoalAssistantProfile(30, 175.0, 75.0, GoalEquationSex.MALE, GoalActivity.LIGHT)
            repository.saveBodyProfile(profile)
            val now = java.time.Instant.now()
            val forecast = BurnForecast(today, 1200.0, 2350.0, 2200.0, 2500.0,
                BurnForecastSource.HISTORICAL_REMAINDER, BurnForecastConfidence.MEDIUM, 10, now.toEpochMilli())
            dao.upsertMetadata(AppMetadataEntity(burnForecastMetadataKey(today), BurnForecastCodec.encode(forecast)))
            val internal = InternalBurnEngine.estimate(today, now, java.time.ZoneId.systemDefault(), profile, 75.0,
                InternalActivity(outsideDistanceKm = 4.8), listOf(10.0, 12.0, 11.0), "synthetic release demo weight")
            dao.upsertMetadata(AppMetadataEntity(internalBurnKey(today), internal.toJson().toString()))
        }
        fun capture(name: String) {
            compose.waitForIdle()
            compose.captureSyntheticReleaseMedia(name)
        }
        for (tab in listOf("Today", "Foods", "Health", "Settings")) {
            compose.onNode(hasText(tab) and hasClickAction() and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
            capture(tab.lowercase())
        }
        val foods = ViewModelProvider(compose.activity)[FoodsViewModel::class.java]
        val demo = runBlocking { requireNotNull(repository.getProduct("release-demo")).product }
        compose.runOnIdle { foods.addProductToCart(demo, destinationDate = today, openAfter = true) }
        capture("cart")
        compose.onNodeWithText("Close").performClick()
        compose.runOnIdle { foods.requestCopyDayToCart(today) }
        capture("copy-destination")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Food database").performClick()
        capture("food-database")
        compose.onAllNodesWithText("Edit").onFirst().performClick()
        capture("product-editor")
    }
}

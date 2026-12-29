package com.littleone.dailycutreport

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class OcrReviewFieldsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun correctionsSurviveColumnChangesAndOnlyApplyOnConfirmation() {
        val input = OcrTextDocument(OcrLanguage.ENGLISH,
            "Per serving Per 100 g\nEnergy 120 kcal 240 kcal\nProtein 3 g 6 g\nSodium 114 mg 228 mg\nFat 2 g 4 g\nSugar 1 g 2 g")
        val state = mutableStateOf(OcrReviewForm(NutritionLabelParser().parse(listOf(input))))
        var applied: OcrNutritionDraft? = null
        compose.setContent {
            DailyCutTheme {
                Surface {
                    val label = remember {
                        Bitmap.createBitmap(700, 294, Bitmap.Config.ARGB_8888).also { image ->
                            val canvas = Canvas(image)
                            canvas.drawColor(Color.WHITE)
                            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                textSize = 26f
                                typeface = android.graphics.Typeface.MONOSPACE
                            }
                            listOf("NUTRITION        Per serving   Per 100 g", "Energy              120 kcal    240 kcal",
                                "Protein                  3 g         6 g", "Sodium                114 mg      228 mg",
                                "Fat                      2 g         4 g", "Sugar                    1 g         2 g",
                                "Fiber                    4 g         8 g").forEachIndexed { i, line ->
                                canvas.drawText(line, 12f, 34f + i * 40, paint)
                            }
                        }
                    }
                    OcrReviewScreen(state.value, { state.value = it }, { applied = it }, {}) {
                        val photo = PreparedOcrImage(Uri.EMPTY, Uri.EMPTY, 0, CropRegion(), ImageQuality(700, 294, 50.0, 30.0, 0.0))
                        OcrReviewPhoto(listOf(photo, photo.copy(uri = Uri.parse("file:///synthetic")))) { _, _ -> label }
                    }
                }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Nutrition label 1, crop").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Nutrition label 1, crop").assertIsDisplayed()
        for (nutrient in OcrField.entries) compose.onNodeWithContentDescription("${nutrient.label} (${nutrient.storageUnit})").assertExists()
        if (android.os.Build.VERSION.SDK_INT >= 29) compose.captureSyntheticReleaseMedia("ocr-review")
        val field = compose.onNodeWithContentDescription("Sodium (mg)")
        val use = compose.onNodeWithText("Use selected values")
        compose.onNodeWithContentDescription("Fiber (g)").performTextReplacement("4")
        compose.onNodeWithText("Full photo").performClick()
        compose.onNodeWithContentDescription("Nutrition label 1, full photo").assertIsDisplayed()
        compose.onNodeWithText("Photo 1/2 · Next").performClick()
        compose.onNodeWithContentDescription("Nutrition label 2, full photo").assertIsDisplayed()
        field.performTextReplacement("-1")
        use.assertIsNotEnabled()
        field.performTextReplacement("1140")
        compose.onNodeWithContentDescription("Protein (g)").performTextClearance()
        compose.onNodeWithText("Per 100 g").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("228", state.value.text(OcrField.SODIUM)) }
        compose.onNodeWithText("Per serving").performScrollTo().performClick()
        compose.runOnIdle {
            assertNull(applied)
            assertEquals("1140", state.value.text(OcrField.SODIUM))
        }
        use.assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1140.0, applied!!.values.getValue(OcrField.SODIUM), 0.0)
            assertFalse(OcrField.PROTEIN in applied!!.values)
            assertEquals(4.0, applied!!.values.getValue(OcrField.FIBER), 0.0)
        }
    }
}

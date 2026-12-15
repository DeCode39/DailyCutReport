package com.littleone.dailycutreport

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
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
                    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        OcrReviewFields(state.value, { state.value = it }, { applied = it })
                    }
                }
            }
        }
        compose.waitForIdle()
        if (android.os.Build.VERSION.SDK_INT >= 29) captureSyntheticReleaseMedia("ocr-review")
        val field = compose.onNodeWithContentDescription("Sodium (mg)")
        val use = compose.onNodeWithText("Use selected values")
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
        use.performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1140.0, applied!!.values.getValue(OcrField.SODIUM), 0.0)
            assertFalse(OcrField.PROTEIN in applied!!.values)
        }
    }
}

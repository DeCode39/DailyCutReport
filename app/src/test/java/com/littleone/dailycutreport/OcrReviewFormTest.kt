package com.littleone.dailycutreport

import org.junit.Assert.*
import org.junit.Test

class OcrReviewFormTest {
    private fun review(vararg labels: String) = OcrReviewForm(NutritionLabelParser().parse(
        labels.mapIndexed { index, label -> OcrTextDocument(OcrLanguage.ENGLISH, label, sourceImage = index) }
    ))

    @Test fun editableValuesAreScopedToTheSelectedColumnAndCanBeCleared() {
        val original = review("Per serving Per 100 g\nEnergy 100 kcal 200 kcal\nProtein 2 g 4 g\nFat 6 g 12 g")
        val edited = original.edit(OcrField.CALORIES, "0").edit(OcrField.PROTEIN, 12.25.toEntryText()).edit(OcrField.FAT, "")
        val other = edited.copy(basis = OcrBasis.PER_100_G)
        assertEquals("200", other.text(OcrField.CALORIES))
        assertEquals("4", other.text(OcrField.PROTEIN))
        assertEquals("100 g", other.draft!!.servingLabel)
        val restored = other.copy(basis = OcrBasis.PER_SERVING)
        val product = ProductEditorDraft(fat = "3", name = "Cereal", brand = "Test").mergeOcr(restored.draft!!)
        assertEquals("0", product.calories)
        assertEquals(12.25.toEntryText(), product.protein)
        assertEquals("3", product.fat)
        assertEquals("Test", product.brand)
        assertEquals("100", original.text(OcrField.CALORIES))
    }

    @Test fun failedScanStillAllowsEveryFieldAndServingSizeWithoutFabricatingValues() {
        val empty = OcrReviewForm(OcrReview(warnings = listOf("No readable text")))
        assertTrue(empty.draft!!.values.isEmpty())
        val form = OcrField.entries.fold(empty) { fields, field -> fields.edit(field, field.ordinal.toString()) }
            .copy(servingLabel = "1 serving (40 g)")
        assertEquals(8, form.draft!!.values.size)
        assertEquals(0.0, form.draft.values.getValue(OcrField.CALORIES), 0.0)
        val measured = form.copy(basis = OcrBasis.PER_100_ML)
        assertEquals("100 ml", measured.draft!!.servingLabel)
        assertTrue(measured.draft.values.isEmpty())
        assertEquals("1 serving (40 g)", measured.copy(basis = OcrBasis.PER_SERVING).draft!!.servingLabel)
        assertEquals("40", ProductEditorDraft().mergeOcr(form.draft).measurePerServing)
    }

    @Test fun invalidOrPartialInputCannotSilentlyBecomeZero() {
        val original = review("Per serving\nFat 6 g")
        for (value in listOf("-1", "5.", "1..2", "bad", "NaN")) {
            val edited = original.edit(OcrField.FAT, value)
            assertEquals(value, edited.text(OcrField.FAT))
            assertNull(edited.draft)
            assertTrue(OcrField.FAT in edited.invalidFields)
        }
    }

    @Test fun conflictsAllowManualCorrectionAndReselection() {
        val input = review("Per serving\nEnergy 100 kcal", "Per serving\nEnergy 400 kcal")
        val field = OcrField.CALORIES
        assertEquals("", input.text(field))
        val manual = input.edit(field, "200")
        assertEquals(200.0, manual.draft!!.values.getValue(field), 0.0)
        val chosen = input.review.proposals.single().alternatives.getValue(input.basis).last()
        val selected = manual.select(field, chosen.candidateId)
        assertEquals(chosen.value.toEntryText(), selected.text(field))
        assertTrue(selected.select(field, null).draft!!.values.isEmpty())
        assertTrue(selected.edit(field, "201").selections.isEmpty())
    }

    @Test fun uneditedConvertedValuesKeepExactPrecision() {
        val result = review("Per serving\nEnergy 400 kJ\nSodium 200 mg").edit(OcrField.SODIUM, "0")
        assertEquals(400.0 / 4.184, result.draft!!.values.getValue(OcrField.CALORIES), 0.0)
        assertTrue(OcrField.CALORIES in result.draft.conversions)
        assertFalse(OcrField.CALORIES in result.edit(OcrField.CALORIES, "96").draft!!.conversions)
    }

    @Test fun reversedColumnsGroupedMilligramsAndUpperBoundsDoNotShiftRows() {
        val result = review("Serving size 300 ml\nPer 100 ml Per serving\nEnergy 77.5 kcal 232.5 kcal\nSodium 380 mg 1,140 mg\nSugar <0.5 g 1,5 g")
        val serving = result.copy(basis = OcrBasis.PER_SERVING).draft!!
        assertEquals(1140.0, serving.values.getValue(OcrField.SODIUM), 0.0)
        assertEquals(1.5, serving.values.getValue(OcrField.SUGAR), 0.0)
        assertEquals(232.5, serving.values.getValue(OcrField.CALORIES), 0.0)
        val measured = result.copy(basis = OcrBasis.PER_100_ML).draft!!
        assertEquals("100 ml", measured.servingLabel)
        assertFalse(OcrField.SUGAR in measured.values)
        assertTrue(result.review.warnings.any { "<0.5" in it })
        assertEquals(OcrBasis.PER_100_G, review("Per 100g\nProtein 0,2 g").basis)
    }

    @Test fun matchingVolumeScalesAndIncompatibleUnitsNeverGuessDensity() {
        val product = ProductEditorDraft(quantityMode = QuantityMode.SERVING_AND_VOLUME,
            measurePerServing = "300", servingLabel = "Bottle", protein = "5")
        val column = review("Per 100 ml\nEnergy 77.5 kcal").draft!!
        val merged = product.mergeOcr(column)
        assertEquals(232.5.toEntryText(), merged.calories)
        assertEquals("5", merged.protein)
        assertEquals("Bottle", merged.servingLabel)
        assertThrows(IllegalArgumentException::class.java) {
            product.mergeOcr(review("Per 100g\nEnergy 120 kcal").draft!!)
        }
        val new = ProductEditorDraft().mergeOcr(column)
        assertEquals("100", new.measurePerServing)
        assertEquals("100", new.purchaseMeasure)
    }
}

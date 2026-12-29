package com.littleone.dailycutreport

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

/**
 * The source and commit action stay pinned while the keyboard and field list move.
 * Never write to the product until the user explicitly accepts a column.
 */
@Composable
internal fun OcrReviewScreen(
    form: OcrReviewForm,
    onChange: (OcrReviewForm) -> Unit,
    onUse: (OcrNutritionDraft) -> Unit,
    onImages: () -> Unit,
    productDraft: ProductEditorDraft? = null,
    photo: @Composable () -> Unit
) {
    val adjustment = remember(form, productDraft) {
        runCatching { form.draft?.let { productDraft?.adjustOcrBasis(it) ?: it } }
    }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onImages) { Text("Images") }
            Button(
                enabled = adjustment.getOrNull()?.values?.isNotEmpty() == true,
                onClick = { form.draft?.let(onUse) }
            ) { Text("Use selected values") }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val body: @Composable () -> Unit = {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                    OcrReviewFields(form, onChange, adjustment)
                }
            }
            if (maxWidth >= 680.dp || (maxWidth > maxHeight && maxWidth >= 540.dp)) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) { photo() }
                    Box(Modifier.weight(1.2f)) { body() }
                }
            } else {
                val photoHeight = (maxHeight * .37f).coerceAtMost(320.dp)
                Column {
                    Box(Modifier.fillMaxWidth().height(photoHeight)) { photo() }
                    Box(Modifier.weight(1f)) { body() }
                }
            }
        }
    }
}

@Composable
internal fun OcrReviewPhoto(
    images: List<PreparedOcrImage>,
    preview: suspend (Uri, Int) -> Bitmap
) {
    var index by remember(images) { mutableIntStateOf(0) }
    var original by remember(images) { mutableStateOf(false) }
    val image = images[index]
    Column(Modifier.fillMaxSize()) {
        key(image.uri, original) {
            var bitmap by remember { mutableStateOf<Bitmap?>(null) }
            var failed by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                try {
                    bitmap = if (original) preview(image.sourceUri, image.rotationDegrees) else preview(image.uri, 0)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center) {
                val current = bitmap
                if (current != null) {
                    ZoomableLabel(current, "Nutrition label ${index + 1}, " + if (original) "full photo" else "crop")
                } else {
                    Text(if (failed) "Preview unavailable. Try the other view." else "Loading label…")
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            if (images.size > 1) {
                TextButton(onClick = { index = (index + 1) % images.size }) { Text("Photo ${index + 1}/${images.size} · Next") }
            } else Text("Pinch to zoom", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { original = !original }) { Text(if (original) "Show crop" else "Full photo") }
        }
    }
}

@Composable
internal fun ZoomableLabel(bitmap: Bitmap, description: String) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        val next = (scale * zoom).coerceIn(1f, 6f)
        val limitX = size.width * (next - 1f) / 2
        val limitY = size.height * (next - 1f) / 2
        val proposed = offset * (next / scale) + pan
        offset = Offset(proposed.x.coerceIn(-limitX, limitX), proposed.y.coerceIn(-limitY, limitY))
        scale = next
    }
    Image(bitmap.asImageBitmap(), description, modifier = Modifier.fillMaxSize()
        .onSizeChanged { size = it }.transformable(transform).graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationX = offset.x
            translationY = offset.y
        })
}

@Composable
private fun OcrReviewFields(
    form: OcrReviewForm,
    onChange: (OcrReviewForm) -> Unit,
    adjustment: Result<OcrNutritionDraft?>
) {
    val review = form.review
    val focus = rememberFormFocusCoordinator(
        *OcrField.entries.map { FormImeSpec(it.name) }.toTypedArray(),
        FormImeSpec("serving", form.basis == OcrBasis.PER_SERVING)
    )
    val bases = review.availableBases.ifEmpty { OcrBasis.entries.toSet() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        bases.forEach { basis ->
            FilterChip(selected = form.basis == basis, onClick = { onChange(form.copy(basis = basis)) },
                label = { Text(basis.label) }, modifier = Modifier.weight(1f))
        }
    }
    if (review.proposals.isEmpty()) {
        Text("No values recognized. Enter them from the photo.", style = MaterialTheme.typography.bodySmall)
    }
    OcrField.entries.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (field in pair) {
                val invalid = field in form.invalidFields
                val label = "${field.label} (${field.storageUnit})"
                OutlinedTextField(
                    value = form.text(field),
                    onValueChange = { onChange(form.edit(field, it)) },
                    modifier = Modifier.weight(1f).formImeField(field.name, focus)
                        .semantics { contentDescription = label },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                    singleLine = true, isError = invalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = focus.action(field.name)),
                    keyboardActions = focus.actions(field.name)
                )
            }
        }
    }
    if (form.invalidFields.isNotEmpty()) {
        Text("Enter a number of 0 or more, or clear the field.", color = MaterialTheme.colorScheme.error)
    }
    if (form.basis == OcrBasis.PER_SERVING) {
        OutlinedTextField(
            value = form.servingLabel,
            onValueChange = { onChange(form.copy(servingLabel = it)) },
            label = { Text("Serving label") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().formImeField("serving", focus),
            keyboardOptions = KeyboardOptions(imeAction = focus.action("serving")),
            keyboardActions = focus.actions("serving")
        )
    }
    Text("Leave a field blank to keep your product’s value.", style = MaterialTheme.typography.bodySmall)
    review.servingsPerContainer?.let { Text("Servings per container: ${formatDecimal(it)}") }
    adjustment.exceptionOrNull()?.let { Text(it.message.orEmpty(), color = MaterialTheme.colorScheme.error) }
    adjustment.getOrNull()?.takeIf { it !== form.draft }?.let { scaled ->
        val calories = scaled.values[OcrField.CALORIES]?.let { " · ${formatDecimal(it)} kcal" }.orEmpty()
        Text("Values will be scaled to ${scaled.servingLabel}$calories", color = MaterialTheme.colorScheme.primary)
    }
    OcrSourceRows(form, onChange)
}

@Composable
private fun OcrSourceRows(form: OcrReviewForm, onChange: (OcrReviewForm) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val proposals = form.review.proposals
    for (proposal in proposals) {
        val choices = proposal.alternatives[form.basis].orEmpty()
        if (choices.size <= 1) continue
        val field = proposal.field
        Text("${field.label}: choose a reading or type your own.")
        for (candidate in choices) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = form.selections[OcrSelectionKey(field, form.basis)] == candidate.candidateId,
                    onClick = { onChange(form.select(field, candidate.candidateId)) }
                )
                Text("${candidate.value.toEntryText()} ${candidate.unit} · Photo ${candidate.sourceImage + 1}: ${candidate.sourceText}")
            }
        }
    }
    form.review.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    val candidates = proposals.mapNotNull { it.candidates[form.basis] }
    if (candidates.any { it.converted }) {
        Text("Converted: " + candidates.filter { it.converted }.joinToString { it.field.label })
    }
    if (candidates.isNotEmpty()) {
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide source rows" else "Show source rows") }
        if (expanded) candidates.forEach {
            Text("${it.field.label} · Photo ${it.sourceImage + 1}: ${it.sourceText}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

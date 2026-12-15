package com.littleone.dailycutreport

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.testTag

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun DateHeader(
    date: LocalDate,
    dateViewModel: ReportDateViewModel
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
            IconButton(modifier = Modifier.semantics { contentDescription = "Previous date" }, onClick = dateViewModel::previous) { Text("‹") }
            TextButton(
                modifier = Modifier.weight(1f),
                onClick = {
                    DatePickerDialog(
                        context,
                        { _, year, month, day -> dateViewModel.select(LocalDate.of(year, month + 1, day)) },
                        date.year, date.monthValue - 1, date.dayOfMonth
                    ).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
                }
            ) {
                Text(date.format(DateTimeFormatter.ofPattern("EEE, dd MMM yyyy")))
            }
            IconButton(modifier = Modifier.semantics { contentDescription = "Next date" }, onClick = dateViewModel::next, enabled = date < LocalDate.now()) { Text("›") }
    }
}

@Composable
internal fun TodayScreen(
    selectedDate: LocalDate,
    dateViewModel: ReportDateViewModel,
    viewModel: TodayViewModel,
    onScan: () -> Unit,
    cart: @Composable () -> Unit,
    onEditLog: (FoodLogSnapshot) -> Unit,
    onDeleteLog: (Long) -> Unit,
    onDeleteGroup: (String) -> Unit,
    onMessage: (String) -> Unit,
    onCopyDay: () -> Unit,
    onCopyGroup: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var expandedTargets by rememberSaveable { mutableStateOf(false) }
    var copyingReport by remember { mutableStateOf(false) }
    val copyScope = rememberCoroutineScope()
    val weeklyFile by viewModel.weeklyFile.collectAsStateWithLifecycle()
    val saveWeek = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val payload = viewModel.weeklyFile.value?.second
            if (payload == null) onMessage("Report expired. Hold Copy again to prepare it.")
            else copyScope.launch {
                try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter(Charsets.UTF_8).use { it.write(payload) }
                    }
                    viewModel.weeklyFile.value = null
                    onMessage("Full seven-day JSON saved.")
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { onMessage("Could not save the file. Please retry.") }
            }
        }
    }
    fun copyReport(weekly: Boolean) {
        if (copyingReport) return
        val date = selectedDate
        if (weekly) viewModel.weeklyFile.value = null
        copyingReport = true
        copyScope.launch {
            try {
                val json = viewModel.reportJson(date, weekly)
                if (weekly) viewModel.weeklyFile.value = date to json
                val label = if (weekly) "DailyCutReport ${date.minusDays(6)} to $date" else "DailyCutReport $date"
                val clip = ClipData.newPlainText(label, json)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                }
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                onMessage(if (weekly) "7 days copied: ${date.minusDays(6)} to $date. If pasting cuts it off, use Save weekly JSON." else "Daily report JSON copied.")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onMessage(if (weekly && viewModel.weeklyFile.value != null) "Could not copy the week. Use Save weekly JSON instead." else "Could not copy report JSON. Please try again.")
            } finally {
                copyingReport = false
            }
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let { onMessage(it); viewModel.clearMessage() }
    }

    Scaffold(
        bottomBar = { LedgerActions("Scan", R.drawable.ic_barcode_scan, onScan, cart) }
    ) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
        item {
            LedgerTitle("Today") {
                IconButton(
                    modifier = Modifier.size(48.dp),
                    enabled = !state.refreshing,
                    onClick = viewModel::refreshHealth
                ) {
                    if (state.refreshing) androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else Icon(painterResource(R.drawable.ic_refresh), contentDescription = "Refresh last 28 days")
                }
                ReportCopyButton(copyingReport || state.refreshing, onCopyDay = { copyReport(false) }, onCopyWeek = { copyReport(true) })
            }
            DateHeader(selectedDate, dateViewModel)
        }
        weeklyFile?.let { (end, _) ->
            item { Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { saveWeek.launch("DailyCutReport_${end.minusDays(6)}_${end}.json") }) {
                    Text("Save weekly JSON · $end")
                }
                TextButton(onClick = { viewModel.weeklyFile.value = null }) { Text("Dismiss") }
            } }
        }
        item { LedgerBalance(state) }
        item {
            NutritionTargetsCard(
                state.report.effectiveNutrition, state.targets, expandedTargets,
                title = if (state.goals.mode == GoalMode.DEFICIT) {
                    "Dynamic deficit goal"
                } else "Nutrition targets",
                subtitle = if (state.goals.mode == GoalMode.DEFICIT) {
                    state.calorieAllowance?.let { allowance ->
                        "${state.report.projectedBurnCalories?.roundToInt()} estimated final burn − " +
                            "${state.goals.desiredDeficitCalories.roundToInt()} deficit = ${allowance.roundToInt()} kcal allowance"
                    } ?: "Refresh Health Connect to load a projected burn allowance."
                } else null,
                healthFallback = state.report.nutrition.entries == 0 && state.report.health.nutritionRecords > 0
            ) { expandedTargets = !expandedTargets }
        }
        item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Food log", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            LedgerLabel(if (state.logs.size == 1) "1 item" else "${state.logs.size} items")
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(painterResource(R.drawable.ic_more), contentDescription = "Food log actions") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("Copy previous day to cart") }, onClick = { menu = false; onCopyDay() })
                }
            }
        } }
        if (state.logs.isEmpty()) item { Text("No food entries for this date.") }
        items(state.logs.groupForDisplay(), key = FoodLogGroup::key) { group ->
            when (group) {
                is FoodLogGroup.Single -> FoodLogCard(
                    group.log, state.goals.currencyCode,
                    onEdit = { onEditLog(group.log) },
                    onDelete = { onDeleteLog(group.log.id) }
                )
                is FoodLogGroup.Bulk -> BulkFoodLogCard(
                    group, state.goals.currencyCode, onEditLog, onDeleteLog,
                    onDeleteGroup = { onDeleteGroup(group.mealId) },
                    onCopy = { onCopyGroup(group.mealId) }
                )
            }
        }
        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Daily spending", style = MaterialTheme.typography.titleLarge)
                    MetricRow("Known spending", formatMoney(state.spending.knownTotalMicros, state.goals.currencyCode))
                    MetricRow("Catalog estimate", formatMoney(state.spending.catalogEstimatedMicros, state.goals.currencyCode))
                    if (state.spending.actualPaidEntries > 0) MetricRow(
                        "Actual paid overrides",
                        formatMoney(state.spending.actualPaidMicros, state.goals.currencyCode)
                    )
                    MetricRow("Budget", formatMoney(state.goals.dailyBudgetMicros, state.goals.currencyCode))
                    if (!state.spending.isComplete) Text(
                        "${state.spending.unknownEntries} entr${if (state.spending.unknownEntries == 1) "y has" else "ies have"} unknown cost.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = viewModel::planRemainingDay,
                        enabled = !state.planning && state.goals.dailyBudgetMicros > 0L && state.planningAvailable,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (state.planning) "Planning…" else if (state.planningAvailable) "Plan remaining day" else "Projected burn required") }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Activity", style = MaterialTheme.typography.titleLarge)
                    MetricRow("Steps", formatInteger(state.report.health.steps))
                    MetricRow("Distance", "${formatDecimal(state.report.health.distanceKm)} km")
                    MetricRow("Active burn", "${formatCalories(state.report.health.activeCalories)} kcal")
                    MetricRow(
                        if (state.burnForecast?.isEstimate == true) "Estimated final burn" else "Total burn",
                        "${formatCalories(state.report.health.totalCalories)} kcal"
                    )
                    state.burnForecast?.takeIf { it.isEstimate }?.let { forecast ->
                        forecast.liveBurnCalories?.let { MetricRow("Recorded so far", "${formatCalories(it)} kcal") }
                        if (forecast.lowerBoundCalories != null && forecast.upperBoundCalories != null) {
                            MetricRow("Estimate range", "${formatCalories(forecast.lowerBoundCalories)}–${formatCalories(forecast.upperBoundCalories)} kcal")
                        }
                    }
                    Text(state.report.health.healthConnectStatus, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    state.recommendations?.let { RecommendationDialog(it, state.goals.currencyCode, viewModel::clearRecommendations) }
}

@Composable
private fun NutritionTargetsCard(
    nutrition: NutritionSummary,
    targets: DailyNutritionTargets,
    expanded: Boolean,
    title: String = "Nutrition targets",
    subtitle: String? = null,
    healthFallback: Boolean = false,
    onToggle: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (healthFallback) Text("Calories, protein and sodium from Health Connect", style = MaterialTheme.typography.bodySmall)
            TargetRow("Calories", nutrition.calories, targets.calories, "kcal")
            TargetRow("Protein", nutrition.proteinG, targets.proteinG, "g")
            if (expanded) {
                TargetRow("Sodium", nutrition.sodiumMg, targets.sodiumMg, "mg")
                if (!healthFallback) {
                    TargetRow("Carbs", nutrition.carbsG, targets.carbsG, "g")
                    TargetRow("Fat", nutrition.fatG, targets.fatG, "g")
                    TargetRow("Sugar", nutrition.sugarG, targets.sugarG, "g")
                    TargetRow("Fiber", nutrition.fiberG, targets.fiberG, "g")
                    TargetRow("Saturated fat", nutrition.saturatedFatG, targets.saturatedFatG, "g")
                }
            }
            TextButton(onClick = onToggle) { Text(if (expanded) "Show less" else "More nutrients") }
    }
}

@Composable
private fun TargetRow(label: String, value: Double, target: Double, unit: String) {
    val safeValue = value.takeIf(Double::isFinite)?.coerceAtLeast(0.0) ?: 0.0
    val hasTarget = target.isFinite() && target > 0.0
    val progress = targetProgress(safeValue, target)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label)
            Text(
                if (hasTarget) "${if (unit == "kcal") formatCalories(safeValue) else formatDecimal(safeValue)} / " +
                    "${if (unit == "kcal") formatCalories(target) else formatDecimal(target)} $unit"
                else "${if (unit == "kcal") formatCalories(safeValue) else formatDecimal(safeValue)} $unit · no target",
                fontWeight = FontWeight.Bold
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(3.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FoodsScreen(
    selectedDate: LocalDate,
    dateViewModel: ReportDateViewModel,
    viewModel: FoodsViewModel,
    cart: @Composable () -> Unit,
    onCreateProduct: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val temporaryMeals by viewModel.temporaryMeals.collectAsStateWithLifecycle()
    var showTemporaryMeals by rememberSaveable { mutableStateOf(false) }

    Scaffold(bottomBar = { LedgerActions("New food", R.drawable.ic_add_circle, onCreateProduct, cart) }) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                LedgerTitle("Foods") { LedgerLabel("Catalog") }
                DateHeader(selectedDate, dateViewModel)
            }
            state.recoverableDraft?.let { pending ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Unfinished product", fontWeight = FontWeight.Bold)
                            Text(
                                pending.draft.name.ifBlank { pending.draft.barcode.ifBlank { "New product" } } +
                                    " · ${pending.destinationDate}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = viewModel::resumePendingProductDraft) { Text("Resume") }
                                TextButton(onClick = viewModel::discardPendingProductDraft) { Text("Discard") }
                            }
                        }
                    }
                }
            }
            item {
                ProductSearchField(state.query, viewModel::setQuery)
                Text("Tap a product to add one purchase unit. Hold to edit.", style = MaterialTheme.typography.bodySmall)
            }
            if (state.query.isBlank()) {
                if (temporaryMeals.isNotEmpty()) {
                    item {
                        TextButton(onClick = { showTemporaryMeals = !showTemporaryMeals }) {
                            Text("Recent one-time meals (${temporaryMeals.size}) · ${if (showTemporaryMeals) "Hide" else "Show"}")
                        }
                    }
                    if (showTemporaryMeals) items(temporaryMeals, key = { "temporary-${it.productId}" }) {
                        ProductCatalogRow(it, state.goals.currencyCode, viewModel)
                    }
                }
                val favoriteIds = state.favoriteProducts.map(ProductEntity::productId).toSet()
                if (state.favoriteProducts.isNotEmpty()) {
                    item { Text("Favorites", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                    items(state.favoriteProducts, key = { "favorite-${it.productId}" }) { product ->
                        ProductCatalogRow(product, state.goals.currencyCode, viewModel)
                    }
                }
                val recent = state.recentProducts.filterNot { it.productId in favoriteIds }.take(5)
                item { Text("Recently used", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                if (recent.isEmpty()) {
                    item { Text("Search the catalog to add your first food.", style = MaterialTheme.typography.bodySmall) }
                } else items(recent, key = { "recent-${it.productId}" }) { product ->
                    ProductCatalogRow(product, state.goals.currencyCode, viewModel)
                }
            } else {
                item { Text("Search results", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                if (state.products.isEmpty()) {
                    item { Text("No matching products.", style = MaterialTheme.typography.bodySmall) }
                } else items(state.products, key = { it.productId }) { product ->
                    ProductCatalogRow(product, state.goals.currencyCode, viewModel)
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FoodWorkflowDialogs(
    viewModel: FoodsViewModel
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val submitting by androidx.compose.runtime.rememberUpdatedState(state.cartSubmitting)
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var confirmDiscardCart by remember { mutableStateOf(false) }
    if (state.cartVisible) {
        val maximumCartHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
        val cartScrollState = rememberScrollState()
        val sheetState = androidx.compose.material3.rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { !submitting || it != androidx.compose.material3.SheetValue.Hidden }
        )
        ModalBottomSheet(onDismissRequest = viewModel::closeCart, sheetState = sheetState) {
            Column(
                Modifier.fillMaxWidth().height(maximumCartHeight).imePadding().navigationBarsPadding()
            ) {
                CartSheetHeader(
                    draft = state.bulkDraft,
                    submitting = state.cartSubmitting,
                    onClose = viewModel::closeCart,
                    onDateChange = { viewModel.changeCartDate(it) },
                    onCommit = {
                            focusManager.clearFocus(force = true)
                            keyboard?.hide()
                            viewModel.confirmBulkPurchase()
                    }
                )
                Column(
                    Modifier.weight(1f).verticalScroll(cartScrollState)
                        .padding(horizontal = 16.dp)
                ) {
                    BulkDraftCard(state.bulkDraft, state.goals.currencyCode, viewModel) { confirmDiscardCart = true }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
    if (confirmDiscardCart) {
        AlertDialog(
            onDismissRequest = { confirmDiscardCart = false },
            title = { Text("Discard cart?") },
            text = { Text("All ${state.bulkDraft.items.size} pending item(s) and checkout details will be removed.") },
            confirmButton = {
                Button(onClick = { confirmDiscardCart = false; viewModel.discardBulkDraft() }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { confirmDiscardCart = false }) { Text("Keep cart") } }
        )
    }
    if (state.draftReplacementPending) {
        AlertDialog(
            onDismissRequest = { viewModel.resolveDraftReplacement(null) },
            title = { Text("Unfinished product") },
            text = { Text("Resume the saved product draft, or discard it before starting this product.") },
            confirmButton = { Button(onClick = { viewModel.resolveDraftReplacement(false) }) { Text("Resume") } },
            dismissButton = {
                Column {
                    TextButton(onClick = { viewModel.resolveDraftReplacement(true) }) { Text("Discard & continue") }
                    TextButton(onClick = { viewModel.resolveDraftReplacement(null) }) { Text("Cancel") }
                }
            }
        )
    }
    state.cartDateConflict?.let { conflict ->
        AlertDialog(
            onDismissRequest = { viewModel.resolveCartDateConflict(null) },
            title = { Text("Cart date conflict") },
            text = {
                Text(
                    "Your cart is for ${conflict.existingDate}. ${conflict.pendingItemCount} pending item(s) target " +
                        "${conflict.requestedDate}. Keeping the existing date merges them; starting the new date discards the old cart. Cancel leaves it unchanged."
                )
            },
            confirmButton = {
                Button(onClick = { viewModel.resolveCartDateConflict(true) }) { Text("Start ${conflict.requestedDate}") }
            },
            dismissButton = {
                Column {
                    TextButton(onClick = { viewModel.resolveCartDateConflict(false) }) { Text("Keep ${conflict.existingDate}") }
                    TextButton(onClick = { viewModel.resolveCartDateConflict(null) }) { Text("Cancel") }
                }
            }
        )
    }
    when (val workflow = state.workflow) {
        FoodWorkflowState.Idle -> Unit
        is FoodWorkflowState.CopyDestination -> CopyDestinationDialog(
            sourceDate = workflow.sourceDate,
            onDismiss = viewModel::cancelDialogs,
            onCopy = { viewModel.copyDayToCart(workflow.sourceDate, workflow.mealId, it) }
        )
        is FoodWorkflowState.DeleteProduct -> AlertDialog(
            onDismissRequest = viewModel::cancelDialogs,
            title = { Text("Delete ${workflow.product.name}?") },
            text = { Text("Used in ${workflow.usage.entries} logged entries across ${workflow.usage.dates} days. " +
                "Historical nutrition and spending will stay unchanged; those entries will no longer follow product corrections." +
                if (workflow.inCart) " This food will also be removed from the pending cart." else "") },
            confirmButton = { TextButton(onClick = viewModel::confirmDeleteProduct) { Text("Delete food") } },
            dismissButton = { TextButton(onClick = viewModel::cancelDialogs) { Text("Cancel") } }
        )
        is FoodWorkflowState.ConfirmQuantity -> QuantityDialog(
            workflow.product,
            state.goals.currencyCode,
            onDismiss = viewModel::cancelDialogs,
            onConfirm = viewModel::confirmAdd
        )
        is FoodWorkflowState.EditProduct -> Unit
        is FoodWorkflowState.EditQuantity -> FoodLogEditDialog(
            workflow.log,
            state.goals.currencyCode,
            onDismiss = viewModel::cancelDialogs,
            onSave = viewModel::saveLogEdit
        )
        is FoodWorkflowState.ReviewMultiScan -> MultiScanReviewDialog(
            workflow.items,
            currencyCode = state.goals.currencyCode,
            onDismiss = viewModel::cancelDialogs,
            onQuantity = viewModel::updateMultiScanQuantity,
            onActualPaid = viewModel::updateMultiScanActualPaid,
            onBudgetExclusion = viewModel::updateMultiScanBudgetExclusion,
            onConfirm = viewModel::confirmMultiScan
        )
    }
}

@Composable
private fun MultiScanReviewDialog(
    items: List<MultiScanItem>,
    currencyCode: String,
    onDismiss: () -> Unit,
    onQuantity: (String, QuantityUnit, String) -> Unit,
    onActualPaid: (String, String) -> Unit,
    onBudgetExclusion: (String, Boolean) -> Unit,
    onConfirm: () -> Unit
) {
    val formSpecs = buildList {
        items.forEach { item ->
            add(FormImeSpec("multi-${item.product.productId}-servings", item.quantityInput.spec.servingAvailable))
            add(FormImeSpec("multi-${item.product.productId}-measure", item.quantityInput.spec.measureAvailable))
            add(FormImeSpec("multi-${item.product.productId}-paid"))
        }
    }
    val formFocus = rememberFormFocusCoordinator(*formSpecs.toTypedArray())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Review scanned items") },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items.forEach { item ->
                    Text(item.product.name, fontWeight = FontWeight.Bold)
                    QuantityInputFields(
                        state = item.quantityInput,
                        onChange = { unit, value -> onQuantity(item.product.productId, unit, value) },
                        onPurchaseUnit = {
                            onQuantity(item.product.productId, QuantityUnit.SERVINGS, item.product.purchaseUnitServings.toEntryText())
                        },
                        coordinator = formFocus,
                        fieldKeyPrefix = "multi-${item.product.productId}"
                    )
                    item.quantity?.let { servings ->
                        Text(
                            "${formatCalories(item.product.calories * servings)} kcal · ${formatDecimal(item.product.proteinG * servings)} g protein",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    DecimalField(
                        "Actual paid total ($currencyCode, optional)", item.actualPaidText,
                        formFocus, "multi-${item.product.productId}-paid"
                    ) {
                        onActualPaid(item.product.productId, it)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = item.excludeCostFromBudget,
                            onCheckedChange = { onBudgetExclusion(item.product.productId, it) }
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Ignore price in daily budget")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = items.isNotEmpty() && items.all { it.quantity != null && it.actualPaidValid },
                onClick = onConfirm
            ) {
                Text("Log ${items.size} products")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun FoodLogCard(log: FoodLogSnapshot, currencyCode: String, onEdit: () -> Unit, onDelete: () -> Unit) {
    var menuExpanded by remember { mutableStateOf(false) }
    var details by rememberSaveable(log.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable { details = !details }.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(log.productName, fontWeight = FontWeight.Bold)
                Text(log.loggedQuantity().displayParts().joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
            Text("${formatCalories(log.calories)} kcal", style = MaterialTheme.typography.labelLarge)
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(painterResource(R.drawable.ic_more), contentDescription = "Food entry actions")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(text = { Text("Edit amount") }, onClick = { menuExpanded = false; onEdit() })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menuExpanded = false; onDelete() })
                }
            }
        }
        if (details) {
            Text("${formatDecimal(log.proteinG)} g protein · ${formatDecimal(log.sodiumMg)} mg sodium · ${formatDecimal(log.carbsG)} g carbs",
                style = MaterialTheme.typography.bodySmall)
            Text((log.recordedCostMicros?.let { formatMoney(it, currencyCode) } ?: "Cost unknown") +
                if (log.excludeCostFromBudget) " · ignored in budget" else "", style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()
    }
}

@Composable
private fun BulkFoodLogCard(
    group: FoodLogGroup.Bulk,
    currencyCode: String,
    onEdit: (FoodLogSnapshot) -> Unit,
    onDelete: (Long) -> Unit,
    onDeleteGroup: () -> Unit,
    onCopy: () -> Unit
) {
    var expanded by remember(group.mealId) { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider()
        Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(group.label, fontWeight = FontWeight.Bold)
                    Text(
                        "${group.logs.size} items · ${formatCalories(group.calories)} kcal · ${formatDecimal(group.proteinG)} g protein",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        group.recordedCostMicros?.let { formatMoney(it, currencyCode) } ?: "Cost incomplete",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Collapse" else "Details") }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(painterResource(R.drawable.ic_more), contentDescription = "Bulk order actions")
                    }
                    DropdownMenu(menuExpanded, { menuExpanded = false }) {
                        DropdownMenuItem(text = { Text("Copy to cart") }, onClick = { menuExpanded = false; onCopy() })
                        DropdownMenuItem(
                            text = { Text("Delete entire order") },
                            onClick = { menuExpanded = false; onDeleteGroup() }
                        )
                    }
                }
            }
            if (expanded) group.logs.forEach { log ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(log.productName, fontWeight = FontWeight.SemiBold)
                        Text(log.loggedQuantity().displayParts().joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        Text(
                            "${formatCalories(log.calories)} kcal · ${log.recordedCostMicros?.let { formatMoney(it, currencyCode) } ?: "unknown cost"}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    TextButton(onClick = { onEdit(log) }) { Text("Edit") }
                    TextButton(onClick = { onDelete(log.id) }) { Text("Delete") }
                }
            }
        }
    }
}

@Composable
internal fun OcrCaptureScreen(
    viewModel: OcrViewModel,
    productDraft: ProductEditorDraft?,
    onCancel: () -> Unit,
    onUse: (OcrNutritionDraft) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val capturedFiles = remember { mutableListOf<File>() }
    var pendingFile by remember { mutableStateOf<File?>(null) }
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var cropSource by remember { mutableStateOf<Uri?>(null) }
    var cropSourceFile by remember { mutableStateOf<File?>(null) }
    var cropRegion by remember { mutableStateOf(CropRegion()) }
    var cropRotation by remember { mutableStateOf(0) }
    var cropPreview by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    val scope = rememberCoroutineScope()
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = pendingFile
        val uri = pendingUri
        if (success && file != null && uri != null) {
            capturedFiles += file
            cropSource = uri
            cropSourceFile = file
            cropRegion = CropRegion()
            cropRotation = 0
        } else file?.delete()
        pendingFile = null
        pendingUri = null
    }
    val openImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            cropSource = it
            cropSourceFile = null
            cropRegion = CropRegion()
            cropRotation = 0
        }
    }
    LaunchedEffect(Unit) {
        viewModel.reset()
        File(context.cacheDir, "ocr_captures").listFiles()?.forEach(File::delete)
    }
    DisposableEffect(Unit) {
        onDispose {
            capturedFiles.forEach(File::delete)
            viewModel.reset()
        }
    }
    LaunchedEffect(cropSource, cropRotation) {
        cropPreview = cropSource?.let { source ->
            runCatching { viewModel.preview(source, cropRotation) }.getOrNull()
        }
    }

    cropSource?.let { source ->
        OcrImagePreparation(
            preview = cropPreview,
            crop = cropRegion,
            rotationDegrees = cropRotation,
            preparing = state.preparing,
            onCropChange = { cropRegion = it.normalized() },
            onRotate = { cropRotation = (cropRotation + 90) % 360 },
            onCancel = {
                cropSourceFile?.let { file -> capturedFiles.remove(file); file.delete() }
                cropSource = null
                cropSourceFile = null
                cropPreview = null
            },
            onPrepare = {
                scope.launch {
                    if (viewModel.prepareImage(source, cropRegion, cropRotation)) {
                        cropSourceFile?.let { file -> capturedFiles.remove(file); file.delete() }
                        cropSource = null
                        cropSourceFile = null
                        cropPreview = null
                    }
                }
            }
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().imePadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Nutrition label OCR", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Images are processed on-device and discarded when you leave this screen.")
            Text(
                "For cans and bottles, fill the frame with the label and take two overlapping photos so each column is close to the center.",
                style = MaterialTheme.typography.bodySmall
            )
        }
        item {
            Text("Recognition language", fontWeight = FontWeight.Bold)
            OcrLanguage.entries.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { language ->
                        val selected = state.language == language
                        if (selected) Button(onClick = { viewModel.setLanguage(language) }, modifier = Modifier.weight(1f)) {
                            Text(language.label)
                        } else OutlinedButton(onClick = { viewModel.setLanguage(language) }, modifier = Modifier.weight(1f)) {
                            Text(language.label)
                        }
                    }
                }
            }
        }
        item {
            Text("Images ${state.images.size}/3", fontWeight = FontWeight.Bold)
            state.images.forEachIndexed { index, image ->
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Label crop ${index + 1}")
                        TextButton(onClick = { viewModel.removeImage(image) }) { Text("Remove") }
                    }
                    image.quality.warnings.forEach { warning ->
                        Text(warning, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    if (image.quality.warnings.isEmpty()) {
                        Text("Image quality looks suitable.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = state.images.size < 3,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val directory = File(context.cacheDir, "ocr_captures").apply { mkdirs() }
                        val file = File.createTempFile("label_", ".jpg", directory)
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        pendingFile = file
                        pendingUri = uri
                        takePicture.launch(uri)
                    }
                ) { Text("Camera") }
                OutlinedButton(
                    enabled = state.images.size < 3,
                    modifier = Modifier.weight(1f),
                    onClick = { openImage.launch(arrayOf("image/*")) }
                ) { Text("Gallery") }
            }
        }
        item {
            Button(
                enabled = state.images.isNotEmpty() && !state.processing,
                modifier = Modifier.fillMaxWidth(),
                onClick = viewModel::extract
            ) { Text(if (state.processing) "Reading labels…" else "Extract nutrition") }
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        state.review?.let { form ->
            item { OcrReviewFields(form, viewModel::updateReview, onUse, productDraft) }
        }
        item { OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") } }
    }
}

@Composable
internal fun OcrReviewFields(
    form: OcrReviewForm,
    onChange: (OcrReviewForm) -> Unit,
    onUse: (OcrNutritionDraft) -> Unit,
    productDraft: ProductEditorDraft? = null
) {
    val review = form.review
    val adjustment = remember(form, productDraft) {
        runCatching { form.draft?.let { productDraft?.adjustOcrBasis(it) ?: it } }
    }
    val focus = rememberFormFocusCoordinator(*review.proposals.map { FormImeSpec(it.field.name) }.toTypedArray())
    Column(Modifier.fillMaxWidth()) {
        Text("Review extracted values", style = MaterialTheme.typography.titleLarge)
        Text("Choose a column and edit values as needed. Clear a field to skip it.")
        review.availableBases.forEach { basis ->
            val choose = { onChange(form.copy(basis = basis)) }
            if (form.basis == basis) Button(onClick = choose, modifier = Modifier.fillMaxWidth()) {
                Text(basis.label)
            } else OutlinedButton(onClick = choose, modifier = Modifier.fillMaxWidth()) {
                Text(basis.label)
            }
        }
        review.proposals.forEach { proposal ->
            val field = proposal.field
            val options = proposal.alternatives[form.basis].orEmpty()
            val selectedId = form.selections[OcrSelectionKey(field, form.basis)]
            val invalid = field in form.invalidFields
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(field.label, Modifier.weight(1f))
                OutlinedTextField(
                    value = form.text(field),
                    onValueChange = { onChange(form.edit(field, it)) },
                    modifier = Modifier.weight(1f).formImeField(field.name, focus)
                        .semantics { contentDescription = "${field.label} (${field.storageUnit})" },
                    suffix = { Text(field.storageUnit) },
                    singleLine = true,
                    isError = invalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = focus.action(field.name)),
                    keyboardActions = focus.actions(field.name)
                )
            }
            if (invalid) Text("Enter a number of 0 or more, or clear the field.",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (options.size <= 1) {
                (options.firstOrNull() ?: proposal.candidates[form.basis])?.let {
                    val conversion = if (it.converted) " (converted)" else ""
                    Text("${it.engine.label}$conversion: ${it.sourceText}", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                options.forEach { candidate ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = selectedId == candidate.candidateId,
                            onClick = { onChange(form.select(field, candidate.candidateId)) }
                        )
                        Column(Modifier.weight(1f)) {
                            Text("${candidate.value.toReviewInput()} ${candidate.unit} · ${candidate.engine.label}")
                            Text(candidate.sourceText, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = form.text(field).isBlank(),
                        onClick = { onChange(form.select(field, null)) }
                    )
                    Text("Leave blank")
                }
            }
        }
        review.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        adjustment.exceptionOrNull()?.let { Text(it.message.orEmpty(), color = MaterialTheme.colorScheme.error) }
        adjustment.getOrNull()?.takeIf { it !== form.draft }?.let { scaled ->
            val calories = scaled.values[OcrField.CALORIES]?.let { " · ${formatDecimal(it)} kcal" }.orEmpty()
            val size = productDraft?.quantityMode?.measureUnit?.let { "${productDraft.measurePerServing} ${it.shortLabel}" }
                ?: scaled.servingLabel
            Text("Values will be scaled to $size$calories", color = MaterialTheme.colorScheme.primary)
        }
        Button(
            modifier = Modifier.fillMaxWidth(),
            enabled = adjustment.getOrNull()?.values?.isNotEmpty() == true,
            onClick = { form.draft?.let(onUse) }
        ) { Text("Use selected values") }
    }
}

@Composable
private fun OcrImagePreparation(
    preview: android.graphics.Bitmap?,
    crop: CropRegion,
    rotationDegrees: Int,
    preparing: Boolean,
    onCropChange: (CropRegion) -> Unit,
    onRotate: () -> Unit,
    onCancel: () -> Unit,
    onPrepare: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Crop nutrition table", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Keep only one product in this OCR session. Crop tightly around the table; use another overlapping crop for the curved edge of a bottle.")
        if (preview == null) {
            Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) { Text("Loading image…") }
        } else {
            val ratio = preview.width.toFloat() / preview.height.coerceAtLeast(1)
            val borderColor = MaterialTheme.colorScheme.primary
            Box(Modifier.fillMaxWidth().aspectRatio(ratio)) {
                Image(preview.asImageBitmap(), null, Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize()) {
                    val left = size.width * crop.left
                    val top = size.height * crop.top
                    val right = size.width * crop.right
                    val bottom = size.height * crop.bottom
                    val shade = Color.Black.copy(alpha = 0.45f)
                    drawRect(shade, size = androidx.compose.ui.geometry.Size(size.width, top))
                    drawRect(shade, topLeft = androidx.compose.ui.geometry.Offset(0f, bottom), size = androidx.compose.ui.geometry.Size(size.width, size.height - bottom))
                    drawRect(shade, topLeft = androidx.compose.ui.geometry.Offset(0f, top), size = androidx.compose.ui.geometry.Size(left, bottom - top))
                    drawRect(shade, topLeft = androidx.compose.ui.geometry.Offset(right, top), size = androidx.compose.ui.geometry.Size(size.width - right, bottom - top))
                    drawRect(
                        borderColor,
                        topLeft = androidx.compose.ui.geometry.Offset(left, top),
                        size = androidx.compose.ui.geometry.Size(right - left, bottom - top),
                        style = Stroke(width = 5f)
                    )
                }
            }
        }
        CropSlider("Left", crop.left, 0f..(crop.right - 0.1f).coerceAtLeast(0f)) {
            onCropChange(crop.copy(left = it))
        }
        CropSlider("Right", crop.right, (crop.left + 0.1f).coerceAtMost(1f)..1f) {
            onCropChange(crop.copy(right = it))
        }
        CropSlider("Top", crop.top, 0f..(crop.bottom - 0.1f).coerceAtLeast(0f)) {
            onCropChange(crop.copy(top = it))
        }
        CropSlider("Bottom", crop.bottom, (crop.top + 0.1f).coerceAtMost(1f)..1f) {
            onCropChange(crop.copy(bottom = it))
        }
        OutlinedButton(onClick = onRotate, modifier = Modifier.fillMaxWidth()) { Text("Rotate 90° ($rotationDegrees°)") }
        Button(enabled = preview != null && !preparing, onClick = onPrepare, modifier = Modifier.fillMaxWidth()) {
            Text(if (preparing) "Preparing…" else "Use this crop")
        }
        OutlinedButton(enabled = !preparing, onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel crop") }
    }
}

@Composable
private fun CropSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Text("$label ${(value * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range)
    }
}

@Composable
internal fun HealthScreen(
    selectedDate: LocalDate,
    dateViewModel: ReportDateViewModel,
    viewModel: HealthViewModel,
    cart: @Composable () -> Unit,
    onMessage: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val internalBurn by viewModel.internalBurn.collectAsStateWithLifecycle()
    val dashboard = state.dashboard
    var showWeightEntry by remember { mutableStateOf(false) }
    var showWeightManager by remember { mutableStateOf(false) }
    var explanationExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(state.message) {
        state.message?.let { onMessage(it); viewModel.clearMessage() }
    }
    Scaffold(
        bottomBar = { LedgerActions("Weight", R.drawable.ic_health, { showWeightEntry = true }, cart) }
    ) { inner ->
        LazyColumn(
            Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
        item {
            LedgerTitle("Health") { LedgerLabel("28 days") }
            DateHeader(selectedDate, dateViewModel)
        }
        if (dashboard == null) {
            item { Text("Loading local health history…") }
        } else {
            item { WeightAndProjectionCard(dashboard, onManage = { showWeightManager = true }) }
            item {
                Column(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("28-day trend", style = MaterialTheme.typography.titleLarge)
                        HealthTrendChart(dashboard.trends, dashboard.profile.weightUnit)
                        Text("Each series uses its own scale so calorie and weight changes remain readable.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item { DeficitSummaryCard(dashboard) }
            item { WalkingGuidanceCard(dashboard) }
            item { BurnComparisonCard(internalBurn, dashboard.burnForecast, dashboard.intakeCalories) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Data quality: ${dashboard.projection.quality.name.lowercase()}", style = MaterialTheme.typography.titleMedium)
                        Text("${dashboard.projection.validDeficitDays} valid deficit days · ${dashboard.projection.weightDays} weight days")
                        dashboard.historyLastSynced?.let { Text("History synced $it", style = MaterialTheme.typography.bodySmall) }
                        Button(
                            onClick = viewModel::refreshHistory,
                            enabled = !state.refreshing,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (state.refreshing) "Refreshing…" else "Refresh last 28 days") }
                        TextButton(onClick = { explanationExpanded = !explanationExpanded }) {
                            Text(if (explanationExpanded) "Hide calculation" else "How this is calculated")
                        }
                        if (explanationExpanded) Text(
                            "Energy estimates blend your desired deficit with valid recent burn and nutrition days. " +
                                "Weight trends use a robust slope and are limited to 35% of the estimate. Ranges widen for variable or conflicting data. " +
                                "Walking guidance uses plausible personal sessions when available, otherwise body-weight-based estimates. These are planning estimates, not medical predictions.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    if (showWeightEntry && dashboard != null) {
        WeightEntryDialog(
            selectedDate = selectedDate,
            dashboard = dashboard,
            onDismiss = { showWeightEntry = false },
            onSave = {
                viewModel.saveManualWeight(it.first, it.second)
                showWeightEntry = false
            }
        )
    }
    if (showWeightManager && dashboard != null) {
        WeightRecordingsDialog(
            dashboard,
            onDismiss = { showWeightManager = false },
            onDelete = viewModel::deleteManualWeight
        )
    }
}

@Composable
private fun WeightEntryDialog(
    selectedDate: LocalDate,
    dashboard: HealthDashboard,
    onDismiss: () -> Unit,
    onSave: (Pair<Double, LocalTime>) -> Unit
) {
    val context = LocalContext.current
    var weightInput by remember(selectedDate, dashboard.profile.weightUnit) { mutableStateOf("") }
    var time by remember(selectedDate) { mutableStateOf(if (selectedDate == LocalDate.now()) LocalTime.now() else LocalTime.NOON) }
    val parsed = weightInput.numberOrNull()?.takeIf { it > 0.0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Weight for $selectedDate") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DecimalField("Weight (${dashboard.profile.weightUnit.label})", weightInput) { weightInput = it }
                OutlinedButton(
                    onClick = {
                        TimePickerDialog(context, { _, hour, minute -> time = LocalTime.of(hour, minute) }, time.hour, time.minute, true).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Recorded at ${time.format(DateTimeFormatter.ofPattern("HH:mm"))}") }
                Text("Multiple measurements are combined using the daily median for trends.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(enabled = parsed != null, onClick = { parsed?.let { onSave(it to time) } }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun DeficitSummaryCard(dashboard: HealthDashboard) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Projected deficit", style = MaterialTheme.typography.titleLarge)
            val deficit = dashboard.projectedDeficitCalories
            Text(
                when {
                    deficit == null -> "Unavailable"
                    deficit >= 0.0 -> "${formatCalories(deficit)} kcal deficit"
                    else -> "${formatCalories(-deficit)} kcal surplus"
                },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            MetricRow("Estimated final burn", dashboard.projectedBurnCalories?.let { "${formatCalories(it)} kcal" } ?: "Unavailable")
            dashboard.burnForecast?.takeIf { it.isEstimate }?.let { forecast ->
                forecast.liveBurnCalories?.let { MetricRow("Recorded so far", "${formatCalories(it)} kcal") }
                if (forecast.lowerBoundCalories != null && forecast.upperBoundCalories != null) {
                    MetricRow("Estimate range", "${formatCalories(forecast.lowerBoundCalories)}–${formatCalories(forecast.upperBoundCalories)} kcal")
                }
                Text(
                    "${forecast.confidence.name.lowercase().replaceFirstChar(Char::uppercaseChar)} confidence" +
                        (if (forecast.sampleDays > 0) " · ${forecast.sampleDays} completed days" else " · provider fallback") +
                        " · refreshed " + Instant.ofEpochMilli(forecast.refreshedAtEpochMs)
                            .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd MMM, HH:mm")),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            MetricRow("Logged intake", if (dashboard.intakePresent) "${formatCalories(dashboard.intakeCalories)} kcal" else "Unavailable")
            MetricRow("Desired deficit", "${formatCalories(dashboard.desiredDeficitCalories)} kcal")
            MetricRow("Remaining gap", dashboard.remainingDeficitGap?.let { "${formatCalories(it)} kcal" } ?: "Unavailable")
        }
    }
}

@Composable
private fun WeightAndProjectionCard(dashboard: HealthDashboard, onManage: () -> Unit) {
    val projection = dashboard.projection
    val unit = dashboard.profile.weightUnit
    fun weight(kg: Double) = "${formatDecimal(unit.fromKg(kg))} ${unit.label}"
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val latest = dashboard.latestWeight
        LedgerLabel("Latest weight")
        LedgerNumber(latest?.let { formatDecimal(unit.fromKg(it.weightKg)) }, unit.label)
        if (latest == null) {
            Text("No recording for this date. Use Weight to add one.", style = MaterialTheme.typography.bodySmall)
        } else {
            val time = Instant.ofEpochMilli(latest.recordedAtEpochMs).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("HH:mm"))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("$time · ${latest.source.name.lowercase().replace('_', ' ')}", style = MaterialTheme.typography.bodySmall)
                    if (dashboard.selectedDateWeights.size > 1) dashboard.selectedDateMedianKg?.let {
                        Text("${dashboard.selectedDateWeights.size} recordings · median ${weight(it)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                TextButton(onClick = onManage) { Text("Manage recordings") }
            }
        }
        LedgerStrip("Weekly estimate", projection.weeklyChangeKg?.let {
            when { it > 0 -> "${weight(it)} loss"; it < 0 -> "${weight(-it)} gain"; else -> "Stable" }
        } ?: "Unavailable", "Goal weight", dashboard.profile.targetWeightKg?.let(::weight) ?: "Not set")
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide projection" else "Projection details") }
        if (expanded) {
            if (projection.weeklyChangeKg == null) {
                Text("More valid burn, intake, or weight history is needed.")
            } else {
                fun displayKg(value: Double) = "${formatDecimal(dashboard.profile.weightUnit.fromKg(value))} ${dashboard.profile.weightUnit.label}"
                fun change(value: Double) = when {
                    value > 0.0 -> "${displayKg(value)} loss"
                    value < 0.0 -> "${displayKg(-value)} gain"
                    else -> "No expected change"
                }
                MetricRow("Per week", change(projection.weeklyChangeKg))
                MetricRow("Weekly range", "${displayKg(projection.weeklyLowKg ?: 0.0)} to ${displayKg(projection.weeklyHighKg ?: 0.0)}")
                MetricRow("Four weeks", change(projection.fourWeekChangeKg ?: 0.0))
                MetricRow("Four-week range", "${displayKg(projection.fourWeekLowKg ?: 0.0)} to ${displayKg(projection.fourWeekHighKg ?: 0.0)}")
                Text("Range values use positive numbers for loss and negative numbers for gain.", style = MaterialTheme.typography.bodySmall)
                when {
                    projection.targetReached -> Text("Target weight reached.", color = MaterialTheme.colorScheme.primary)
                    projection.targetDateEarly != null -> Text(
                        "Estimated target range: ${projection.targetDateEarly}" +
                            (projection.targetDateLate?.let { " to $it" } ?: " or later")
                    )
                }
            }
        }
    }
}

@Composable
private fun WeightRecordingsDialog(
    dashboard: HealthDashboard,
    onDismiss: () -> Unit,
    onDelete: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Weight recordings") },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                dashboard.selectedDateWeights.forEach { entry ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${formatDecimal(dashboard.profile.weightUnit.fromKg(entry.weightKg))} ${dashboard.profile.weightUnit.label}")
                            Text(
                                "${Instant.ofEpochMilli(entry.recordedAtEpochMs).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))} · " +
                                    entry.source.name.lowercase().replace('_', ' '),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (entry.source == WeightSource.MANUAL) {
                            TextButton(onClick = { onDelete(entry.entryId) }) { Text("Delete") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
private fun WalkingGuidanceCard(dashboard: HealthDashboard) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Close today’s gap", style = MaterialTheme.typography.titleLarge)
            when {
                dashboard.selectedDate != LocalDate.now() -> Text("Walking guidance is available only for today.")
                dashboard.remainingDeficitGap == null -> Text("Burn and intake data are needed before estimating a walk.")
                dashboard.remainingDeficitGap <= 0.0 -> Text("Your desired deficit is already met. No additional walk suggested.")
                dashboard.walkingEstimate == null -> Text("Add a body weight or at least three complete walking sessions to estimate a walk.")
                else -> with(dashboard.walkingEstimate) {
                    Text("Walk ${formatDecimal(distanceKm)} km", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    MetricRow("Time", "${minutes.roundToInt()} min")
                    MetricRow("Steps", formatInteger(steps))
                    MetricRow("Estimated burn", "${formatCalories(estimatedBurn)} kcal")
                    if (capped && remainingGap > 0.0) Text("Capped at 90 minutes; about ${formatCalories(remainingGap)} kcal would remain.")
                    Text("Estimate source: ${source.name.lowercase().replace('_', ' ')}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun HealthTrendChart(points: List<HealthTrendPoint>, weightUnit: WeightUnit) {
    val validDeficits = points.mapNotNull(HealthTrendPoint::deficitCalories)
    val validWeights = points.mapNotNull(HealthTrendPoint::weightKg).map(weightUnit::fromKg)
    if (points.size < 2 || validDeficits.isEmpty() && validWeights.isEmpty()) {
        Text("More history is needed to draw a trend.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val gridColor = MaterialTheme.colorScheme.onSurface
    val deficitColor = MaterialTheme.colorScheme.primary
    val surplusColor = MaterialTheme.colorScheme.error
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (validWeights.isNotEmpty()) {
            val minWeight = validWeights.minOrNull() ?: 0.0
            val maxWeight = validWeights.maxOrNull() ?: minWeight
            val range = (maxWeight - minWeight).coerceAtLeast(0.5)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Smoothed weight", fontWeight = FontWeight.Bold)
                Text("${formatDecimal(minWeight)}–${formatDecimal(maxWeight)} ${weightUnit.label}", style = MaterialTheme.typography.bodySmall)
            }
            val axisMin = minWeight - range * 0.125
            val axisMax = maxWeight + range * 0.125
            Row(Modifier.fillMaxWidth().height(112.dp)) {
                Column(
                    Modifier.width(48.dp).height(112.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    Text(formatDecimal(axisMax), style = MaterialTheme.typography.labelSmall)
                    Text(formatDecimal(axisMin), style = MaterialTheme.typography.labelSmall)
                }
                Canvas(Modifier.weight(1f).height(112.dp).padding(start = 6.dp)) {
                    val xStep = size.width / (points.size - 1).coerceAtLeast(1)
                    repeat(2) { line ->
                        val y = size.height * line
                        drawLine(gridColor.copy(alpha = 0.12f),
                            androidx.compose.ui.geometry.Offset(0f, y),
                            androidx.compose.ui.geometry.Offset(size.width, y), 1.dp.toPx())
                    }
                    var previous: androidx.compose.ui.geometry.Offset? = null
                    points.forEachIndexed { index, point ->
                        point.weightKg?.let(weightUnit::fromKg)?.let { value ->
                            val current = androidx.compose.ui.geometry.Offset(
                                index * xStep,
                                size.height - ((value - axisMin) / (axisMax - axisMin) * size.height).toFloat()
                            )
                            previous?.let { drawLine(deficitColor, it, current, 3.dp.toPx()) }
                            drawCircle(deficitColor, 2.5.dp.toPx(), current)
                            previous = current
                        } ?: run { previous = null }
                    }
                }
            }
        }
        if (validDeficits.isNotEmpty()) {
            val maxDeficit = validDeficits.maxOfOrNull { abs(it) }?.coerceAtLeast(1.0) ?: 1.0
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Daily deficit / surplus", fontWeight = FontWeight.Bold)
                Text("±${formatCalories(maxDeficit)} kcal", style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth().height(112.dp)) {
                Column(
                    Modifier.width(48.dp).height(112.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    listOf(maxDeficit, 0.0, -maxDeficit).forEach {
                        Text(formatCalories(it), style = MaterialTheme.typography.labelSmall)
                    }
                }
                Canvas(Modifier.weight(1f).height(112.dp).padding(start = 6.dp)) {
                    val middle = size.height / 2f
                    repeat(3) { tick ->
                        val y = size.height * tick / 2f
                        drawLine(gridColor.copy(alpha = if (tick == 1) 0.35f else 0.12f),
                            androidx.compose.ui.geometry.Offset(0f, y),
                            androidx.compose.ui.geometry.Offset(size.width, y), 1.dp.toPx())
                    }
                    val slot = size.width / points.size.coerceAtLeast(1)
                    val barWidth = (slot * 0.58f).coerceAtLeast(2.dp.toPx())
                    points.forEachIndexed { index, point ->
                        point.deficitCalories?.let { value ->
                            val height = (abs(value) / maxDeficit * middle * 0.88).toFloat().coerceAtLeast(1.dp.toPx())
                            val top = if (value >= 0.0) middle - height else middle
                            drawRect(
                                color = if (value >= 0.0) deficitColor else surplusColor,
                                topLeft = androidx.compose.ui.geometry.Offset(index * slot + (slot - barWidth) / 2f, top),
                                size = androidx.compose.ui.geometry.Size(barWidth, height)
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Deficit", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                Text("Surplus", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(points.first().date.format(DateTimeFormatter.ofPattern("dd MMM")), style = MaterialTheme.typography.labelSmall)
            Text(points.last().date.format(DateTimeFormatter.ofPattern("dd MMM")), style = MaterialTheme.typography.labelSmall)
        }
    }
}

internal enum class SettingsPage(val route: String, val title: String, val summary: String) {
    GOALS("settings/goals", "Goals & budget", "Calories, deficit, macros, currency, and weight target"),
    GOAL_ASSISTANT("settings/goal-assistant", "Body profile & goals", "Internal burn comparison and optional nutrition suggestions"),
    PLANNER("settings/planner", "Food database", "Edit foods and manage planning preferences"),
    HEALTH_CONNECT("settings/health-connect", "Health Connect", "Permissions, refresh, bootstrap, and nutrition sync"),
    PRODUCT_JSON("settings/product-json", "Product JSON", "Copy the schema for fast AI-assisted product entry"),
    BACKUP("settings/backup", "Backup & restore", "Encrypted local export and device migration"),
    PRIVACY("settings/privacy", "Privacy & offline", "Offline guarantees and local data handling"),
    ABOUT("settings/about", "About", "Version and database information")
}

@Composable
internal fun SettingsScreen(
    selectedDate: LocalDate,
    viewModel: SettingsViewModel,
    page: SettingsPage?,
    onNavigate: (SettingsPage) -> Unit,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onGrantCorePermissions: () -> Unit,
    onGrantNutritionPermission: () -> Unit,
    onGrantNutritionWritePermission: () -> Unit,
    onGrantWeightPermission: () -> Unit,
    onGrantWeightWritePermission: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val packageInfo = remember {
        context.packageManager.getPackageInfo(context.packageName, 0)
    }
    var pendingBackupAction by remember { mutableStateOf<Pair<Uri, Boolean>?>(null) }
    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let { pendingBackupAction = it to true }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { pendingBackupAction = it to false }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.refresh() }
    LaunchedEffect(state.message) {
        state.message?.let { onMessage(it); viewModel.clearMessage() }
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (page == null) {
            item { LedgerTitle("Settings") { LedgerLabel("Preferences") } }
            val planning = listOf(SettingsPage.GOALS, SettingsPage.GOAL_ASSISTANT, SettingsPage.PLANNER)
            listOf("Planning" to planning, "Data & privacy" to SettingsPage.entries.filterNot { it in planning }).forEach { (label, pages) ->
                item { LedgerLabel(label) }
                items(pages, key = { it.route }) { destination ->
                    SettingsMenuButton(destination.title, destination.summary) { onNavigate(destination) }
                }
            }
        } else {
            item { SettingsPageHeader(page.title, onBack) }
        }
        when (page) {
            null -> Unit
            SettingsPage.GOALS -> item {
                GoalsSettingsCard(state.goals, state.healthProfile, viewModel::saveGoalsAndProfile)
            }
            SettingsPage.GOAL_ASSISTANT -> item { GoalAssistantScreen(viewModel) }
            SettingsPage.PLANNER -> Unit
            SettingsPage.HEALTH_CONNECT -> item {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (state.healthAvailable) "Available" else "Unavailable")
                    Text(if (state.corePermissionsGranted) "Activity permissions granted" else "Activity permissions required")
                    Button(
                        onClick = onGrantCorePermissions,
                        enabled = state.healthAvailable && !state.corePermissionsGranted,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (state.corePermissionsGranted) "Activity permissions granted" else "Grant activity permissions") }
                    OutlinedButton(
                        onClick = viewModel::refreshHealth,
                        enabled = state.healthAvailable && state.corePermissionsGranted && !state.isRefreshingHealth,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (state.isRefreshingHealth) "Refreshing…" else "Refresh last 28 days") }
                    Text(if (state.nutritionPermissionGranted) "Optional nutrition read permission granted" else "Optional nutrition read permission not granted")
                    OutlinedButton(
                        onClick = onGrantNutritionPermission,
                        enabled = state.healthAvailable && !state.nutritionPermissionGranted,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (state.nutritionPermissionGranted) "Nutrition fallback enabled" else "Enable nutrition fallback") }
                    Text(if (state.nutritionWritePermissionGranted) "Optional nutrition write permission granted" else "Optional nutrition write permission not granted")
                    OutlinedButton(
                        onClick = onGrantNutritionWritePermission,
                        enabled = state.healthAvailable && !state.nutritionWritePermissionGranted,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (state.nutritionWritePermissionGranted) "Automatic nutrition sync enabled" else "Enable automatic nutrition sync") }
                    state.nutritionSyncStatus?.let { Text("Nutrition sync: $it", style = MaterialTheme.typography.bodySmall) }
                    Text(if (state.weightPermissionGranted) "Optional weight permission granted" else "Optional weight permission not granted")
                    OutlinedButton(
                        onClick = onGrantWeightPermission,
                        enabled = state.healthAvailable && !state.weightPermissionGranted,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (state.weightPermissionGranted) "Weight import enabled" else "Enable weight import") }
                    OutlinedButton(
                        onClick = onGrantWeightWritePermission,
                        enabled = state.healthAvailable && !state.weightWritePermissionGranted,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (state.weightWritePermissionGranted) "Manual weight export enabled" else "Enable manual weight export") }
                    Text("Exports all manual recordings and their deletions. Imported weights stay read-only.", style = MaterialTheme.typography.bodySmall)
                    state.weightSyncStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    state.healthHistoryStatus?.let { Text("28-day history: $it", style = MaterialTheme.typography.bodySmall) }
                }
            }
            SettingsPage.PRODUCT_JSON -> item {
            val clipboard = LocalClipboardManager.current
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Copy this schema when asking an AI tool to estimate nutrition from a photo, then import its response in the manual product editor.")
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(PRODUCT_JSON_TEMPLATE))
                            onMessage("Product JSON schema copied.")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Copy product JSON schema") }
                }
            }
            SettingsPage.BACKUP -> item {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("System cloud backup is disabled. Export a password-protected file for device migration.")
                    Button(
                        onClick = { createBackup.launch("DailyCutReport_${LocalDate.now()}.dcrbackup") },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Export full backup") }
                    OutlinedButton(
                        onClick = { openBackup.launch(arrayOf("application/octet-stream", "*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Restore full backup") }
                }
            }
            SettingsPage.PRIVACY -> item {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("The packaged app has no Internet or network-state permission. Barcode recognition runs from the bundled on-device model.")
                    Text("Food data and reports stay in the app's local Room database. Android cloud backup is disabled.")
                    Text("Chinese, English, and Japanese label OCR uses bundled on-device models.")
                    Text("Nutrition-label OCR remains assistive; review recognized values before saving.")
                    Text("The Today summary widget shows local progress and opens the same offline scanner directly.")
                }
            }
            SettingsPage.ABOUT -> item {
                Column(Modifier.padding(18.dp)) {
                    Text("DailyCutReport ${packageInfo.versionName}", fontWeight = FontWeight.Bold)
                    Text("Database schema 10 · Backup schema 8 · Build ${packageInfo.longVersionCode}")
                }
            }
        }
    }
    pendingBackupAction?.let { (uri, exporting) ->
        BackupPasswordDialog(
            exporting = exporting,
            onDismiss = { pendingBackupAction = null },
            onConfirm = { password ->
                if (exporting) viewModel.exportBackup(uri, password) else viewModel.restoreBackup(uri, password)
                pendingBackupAction = null
            }
        )
    }
}

@Composable
private fun SettingsMenuButton(title: String, summary: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
        .heightIn(min = 52.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("›", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
    }
    HorizontalDivider()
}

@Composable
private fun SettingsPageHeader(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text("‹ Back") }
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun PlannerSettingsScreen(
    viewModel: PlannerSettingsViewModel,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onEdit: (ProductEntity) -> Unit,
    onDelete: (ProductEntity) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var reviewOnly by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf(TextFieldValue(state.query)) }
    val searchFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { viewModel.events.collect(onMessage) }
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SettingsPageHeader(SettingsPage.PLANNER.title, onBack) }
        item {
            ToggleRow("Review possible nutrition issues", reviewOnly) { reviewOnly = it }
            OutlinedTextField(
                value = search,
                onValueChange = { search = it; viewModel.setQuery(it.text) },
                label = { Text("Search food database") },
                trailingIcon = if (search.text.isNotEmpty()) ({ IconButton(onClick = {
                    search = TextFieldValue(""); viewModel.setQuery(""); searchFocus.requestFocus(); keyboard?.show()
                }) {
                    Icon(painterResource(R.drawable.ic_clear), contentDescription = "Clear database search")
                } }) else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus(); keyboard?.hide() }),
                modifier = Modifier.fillMaxWidth().focusRequester(searchFocus)
            )
            Text(
                "${state.visibleProducts.size} product${if (state.visibleProducts.size == 1) "" else "s"}",
                style = MaterialTheme.typography.bodySmall
            )
        }
        items(state.visibleProducts.filter { !reviewOnly || NutritionVerifier.review(it).let { r -> r.errors.isNotEmpty() || r.warnings.isNotEmpty() } }, key = ProductEntity::productId) { product ->
            val itemType = PlannerItemType.entries.firstOrNull { it.name == product.plannerItemType }
                ?: PlannerItemType.FOOD
            val fixedText = state.amountDrafts[product.productId] ?: product.fixedPurchaseUnits.toString()
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(product.name, fontWeight = FontWeight.Bold)
                    Row {
                        TextButton(onClick = { onEdit(product) }) { Text("Edit") }
                        TextButton(onClick = { onDelete(product) }) { Text("Delete") }
                    }
                    product.brand.takeIf(String::isNotBlank)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        "One purchase unit = ${product.purchaseUnitServings.toDisplay()} serving(s)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (product.expiresAtEpochMs != null) Text("One-time meal · not used in planning", style = MaterialTheme.typography.bodySmall)
                    ToggleRow("Include in planning", product.includeInPlanner, enabled = product.expiresAtEpochMs == null) {
                        viewModel.setIncluded(product, it)
                    }
                    Text("Item type", style = MaterialTheme.typography.labelLarge)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = itemType == PlannerItemType.FOOD,
                            onClick = { viewModel.setItemType(product, PlannerItemType.FOOD) },
                            enabled = product.expiresAtEpochMs == null
                        )
                        Text("Food", Modifier.weight(1f))
                        RadioButton(
                            selected = itemType == PlannerItemType.DRINK,
                            onClick = { viewModel.setItemType(product, PlannerItemType.DRINK) },
                            enabled = product.expiresAtEpochMs == null
                        )
                        Text("Drink")
                    }
                    ToggleRow(
                        "Fixed in strict plans",
                        product.alwaysIncludeInPlanner,
                        enabled = product.includeInPlanner && product.expiresAtEpochMs == null
                    ) { viewModel.setFixed(product, it) }
                    if (product.alwaysIncludeInPlanner) {
                        DecimalField("Fixed purchase units (1–6)", fixedText) {
                            viewModel.setFixedUnitsText(product, it)
                        }
                        state.errors[product.productId]?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }
}

@Composable
private fun GoalsSettingsCard(
    goals: UserGoals,
    profile: HealthProfile,
    onSave: (UserGoals, HealthProfile) -> Unit
) {
    var mode by remember(goals) { mutableStateOf(goals.mode) }
    var calories by remember(goals) { mutableStateOf(goals.calories.toInput()) }
    var deficit by remember(goals) { mutableStateOf(goals.desiredDeficitCalories.toInput()) }
    var protein by remember(goals) { mutableStateOf(goals.proteinG.toInput()) }
    var sodium by remember(goals) { mutableStateOf(goals.sodiumMg.toInput()) }
    var carbs by remember(goals) { mutableStateOf(goals.carbsG.toInput()) }
    var fat by remember(goals) { mutableStateOf(goals.fatG.toInput()) }
    var sugar by remember(goals) { mutableStateOf(goals.sugarG.toInput()) }
    var fiber by remember(goals) { mutableStateOf(goals.fiberG.toInput()) }
    var saturated by remember(goals) { mutableStateOf(goals.saturatedFatG.toInput()) }
    var currency by remember(goals) { mutableStateOf(goals.currencyCode) }
    var budget by remember(goals) { mutableStateOf(goals.dailyBudgetMicros.toMoneyInput()) }
    var weightUnit by remember(profile) { mutableStateOf(profile.weightUnit) }
    var targetWeight by remember(profile) {
        mutableStateOf(profile.targetWeightKg?.let(profile.weightUnit::fromKg)?.toEntryText().orEmpty())
    }
    val formFocus = rememberFormFocusCoordinator(
        FormImeSpec("calories", mode == GoalMode.CALORIE),
        FormImeSpec("deficit", mode == GoalMode.DEFICIT),
        FormImeSpec("protein"), FormImeSpec("sodium"), FormImeSpec("carbs"),
        FormImeSpec("fat"), FormImeSpec("sugar"), FormImeSpec("fiber"),
        FormImeSpec("saturated"), FormImeSpec("target-weight"),
        FormImeSpec("currency"), FormImeSpec("budget")
    )
    val numbers = listOf(calories, deficit, protein, sodium, carbs, fat, sugar, fiber, saturated)
    val budgetMicros = runCatching { parseMoneyMicros(budget) }.getOrNull()
    val candidate = runCatching {
        UserGoals(
            mode = mode,
            calories = calories.numberOrNull() ?: error("Enter calories"),
            expectedBurnCalories = goals.expectedBurnCalories,
            desiredDeficitCalories = deficit.numberOrNull() ?: error("Enter deficit"),
            proteinG = protein.numberOrNull() ?: error("Enter protein"),
            sodiumMg = sodium.numberOrNull() ?: error("Enter sodium"),
            carbsG = carbs.numberOrNull() ?: error("Enter carbs"),
            fatG = fat.numberOrNull() ?: error("Enter fat"),
            sugarG = sugar.numberOrNull() ?: error("Enter sugar"),
            fiberG = fiber.numberOrNull() ?: error("Enter fiber"),
            saturatedFatG = saturated.numberOrNull() ?: error("Enter saturated fat"),
            currencyCode = currency.trim().uppercase(),
            dailyBudgetMicros = budgetMicros ?: error("Enter budget")
        ).requireValid()
    }.getOrNull()
    val targetWeightValue = targetWeight.numberOrNull()
    val targetWeightValid = targetWeight.isBlank() || targetWeightValue?.let { it > 0.0 } == true
    val profileCandidate = if (targetWeightValid) {
        HealthProfile(weightUnit, targetWeightValue?.let(weightUnit::toKg))
    } else null
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Goals and daily budget", style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = mode == GoalMode.CALORIE, onClick = { mode = GoalMode.CALORIE })
                Text("Calorie goal")
                RadioButton(selected = mode == GoalMode.DEFICIT, onClick = { mode = GoalMode.DEFICIT })
                Text("Deficit goal")
            }
            if (mode == GoalMode.CALORIE) DecimalField("Calories kcal", calories, formFocus, "calories") { calories = it }
            else {
                DecimalField("Desired deficit kcal", deficit, formFocus, "deficit") { deficit = it }
                Text(
                    "Daily allowance is calculated automatically from Health Connect projected burn minus this deficit.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            DecimalField("Protein minimum g", protein, formFocus, "protein") { protein = it }
            DecimalField("Sodium maximum mg", sodium, formFocus, "sodium") { sodium = it }
            DecimalField("Carbs maximum g", carbs, formFocus, "carbs") { carbs = it }
            DecimalField("Fat maximum g", fat, formFocus, "fat") { fat = it }
            DecimalField("Sugar maximum g", sugar, formFocus, "sugar") { sugar = it }
            DecimalField("Fiber minimum g", fiber, formFocus, "fiber") { fiber = it }
            DecimalField("Saturated fat maximum g", saturated, formFocus, "saturated") { saturated = it }
            Text("Weight goal", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                WeightUnit.entries.forEach { unit ->
                    RadioButton(
                        selected = weightUnit == unit,
                        onClick = {
                            if (weightUnit != unit) {
                                targetWeight.numberOrNull()?.let { value ->
                                    targetWeight = unit.fromKg(weightUnit.toKg(value)).toEntryText()
                                }
                                weightUnit = unit
                            }
                        }
                    )
                    Text(unit.label, Modifier.padding(end = 12.dp))
                }
            }
            DecimalField("Target weight (${weightUnit.label}, optional)", targetWeight, formFocus, "target-weight") { targetWeight = it }
            OutlinedTextField(
                value = currency,
                onValueChange = { currency = it.take(3).uppercase() },
                label = { Text("Currency code") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = formFocus.action("currency")),
                keyboardActions = formFocus.actions("currency"),
                modifier = Modifier.fillMaxWidth().formImeField("currency", formFocus)
            )
            DecimalField("Daily budget", budget, formFocus, "budget") { budget = it }
            Text("Targets allow 10% planning tolerance; plans up to 10% over budget rank lower.", style = MaterialTheme.typography.bodySmall)
            Button(
                enabled = candidate != null && profileCandidate != null && numbers.all { it.isNotBlank() },
                onClick = { candidate?.let { goalsValue -> profileCandidate?.let { onSave(goalsValue, it) } } },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save goals")
            }
        }
    }
}

@Composable
private fun BackupPasswordDialog(exporting: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val valid = password.length >= 8 && (!exporting || password == confirmation)
    val formFocus = rememberFormFocusCoordinator(
        FormImeSpec("password"), FormImeSpec("confirmation", exporting)
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (exporting) "Protect backup" else "Restore backup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!exporting) Text("Restoring replaces all current products, reports, and food logs after validation.")
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = formFocus.action("password")),
                    keyboardActions = formFocus.actions("password"),
                    modifier = Modifier.fillMaxWidth().formImeField("password", formFocus)
                )
                if (exporting) OutlinedTextField(
                    value = confirmation,
                    onValueChange = { confirmation = it },
                    label = { Text("Confirm password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = formFocus.action("confirmation")),
                    keyboardActions = formFocus.actions("confirmation"),
                    modifier = Modifier.fillMaxWidth().formImeField("confirmation", formFocus)
                )
                Text(if (exporting) "Use at least 8 characters. The password cannot be recovered." else "Enter the password used when this backup was created.")
            }
        },
        confirmButton = { Button(enabled = valid, onClick = { onConfirm(password) }) { Text(if (exporting) "Export" else "Replace and restore") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable internal fun MetricRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label)
        Text(value, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun QuantityDialog(
    product: ProductWithExtras,
    currencyCode: String,
    onDismiss: () -> Unit,
    onConfirm: (LoggedQuantity, Long?, Boolean) -> Unit
) {
    var quantity by remember(product.product.productId) {
        mutableStateOf(QuantityInputState.forProduct(product.product))
    }
    var actualPaid by remember { mutableStateOf("") }
    var excludeCostFromBudget by remember { mutableStateOf(false) }
    val parsedQuantity = quantity.servings
    val parsedPaid = runCatching { parseMoneyMicros(actualPaid) }.getOrNull()
    val priceValid = actualPaid.isBlank() || parsedPaid != null
    val estimated = product.product.purchasePriceMicros?.let { price ->
        parsedQuantity?.let { (price / product.product.purchaseUnitServings * it).toLong() }
    }
    val formFocus = rememberFormFocusCoordinator(
        FormImeSpec("add-servings", quantity.spec.servingAvailable),
        FormImeSpec("add-measure", quantity.spec.measureAvailable),
        FormImeSpec("add-paid")
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(product.product.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(product.product.servingLabel)
                QuantityInputFields(
                    state = quantity,
                    onChange = { unit, value -> quantity = quantity.edit(unit, value) },
                    onPurchaseUnit = { quantity = quantity.withServings(product.product.purchaseUnitServings) },
                    coordinator = formFocus,
                    fieldKeyPrefix = "add"
                )
                parsedQuantity?.let { servings ->
                    Text(
                        "${formatCalories(product.product.calories * servings)} kcal · ${formatDecimal(product.product.proteinG * servings)} g protein",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                estimated?.let { Text("Catalog estimate: ${formatMoney(it, currencyCode)}", style = MaterialTheme.typography.bodySmall) }
                DecimalField("Actual paid total (optional)", actualPaid, formFocus, "add-paid") { actualPaid = it }
                Text("Leave blank for the catalog estimate. Enter 0 for a free item.", style = MaterialTheme.typography.bodySmall)
                ToggleRow("Ignore this price in budget calculations", excludeCostFromBudget) { excludeCostFromBudget = it }
            }
        },
        confirmButton = { Button(enabled = quantity.valid && priceValid, onClick = {
            val servings = parsedQuantity
            val entered = quantity.enteredAmount
            if (servings != null && entered != null) {
                onConfirm(LoggedQuantity(servings, quantity.activeUnit, entered, quantity.spec), parsedPaid, excludeCostFromBudget)
            }
        }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProductEditorScreen(
    draft: ProductEditorDraft,
    currencyCode: String,
    onDraftChange: (ProductEditorDraft) -> Unit,
    onScanBarcode: () -> Unit,
    onScanNutrition: () -> Unit,
    onDismiss: () -> Unit,
    onBack: () -> Unit = onDismiss,
    linkedUsage: ProductUsage = ProductUsage(),
    onSave: (ProductEntity, List<ProductExtraNutrientEntity>, Double) -> Unit
) {
    val product = draft.existing?.product
    val initialDraft = remember(product?.productId) {
        if (product == null) draft.copy(ocrDraft = null)
        else ProductEditorDraft.create(product.barcode.orEmpty(), draft.existing, draft.saveTarget)
    }
    var showDiscardEdit by remember { mutableStateOf(false) }
    val requestBack = {
        if (product != null && draft.copy(ocrDraft = null) != initialDraft) showDiscardEdit = true
        else onBack()
    }
    BackHandler(onBack = requestBack)
    if (showDiscardEdit) AlertDialog(
        onDismissRequest = { showDiscardEdit = false },
        title = { Text("Discard changes?") },
        text = { Text("Your saved food has not changed.") },
        confirmButton = { TextButton(onClick = { showDiscardEdit = false; onDismiss() }) { Text("Discard changes") } },
        dismissButton = { TextButton(onClick = { showDiscardEdit = false }) { Text("Keep editing") } }
    )
    var pendingReview by remember { mutableStateOf<Pair<ProductEntity, List<ProductExtraNutrientEntity>>?>(null) }
    pendingReview?.let { pending ->
        val warnings = NutritionVerifier.review(pending.first, pending.second).warnings
        val changes = draft.existing?.nutritionChanges(pending.first, pending.second).orEmpty()
        AlertDialog(
            onDismissRequest = { pendingReview = null },
            title = { Text("Review nutrition") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                warnings.forEach { Text(it) }
                if (changes.isNotEmpty() && linkedUsage.entries > 0) {
                    Text("Updates ${linkedUsage.entries} linked entries across ${linkedUsage.dates} days. Prices stay unchanged.")
                    changes.forEach { Text(it) }
                }
            } },
            confirmButton = { TextButton(onClick = { pendingReview = null; onSave(pending.first, pending.second, 1.0) }) {
                Text(if (warnings.isEmpty()) "Save changes" else "Save anyway")
            } },
            dismissButton = { TextButton(onClick = { pendingReview = null }) { Text("Review values") } }
        )
    }
    var showJsonImport by remember { mutableStateOf(false) }
    var quantityModeExpanded by remember { mutableStateOf(false) }
    var jsonInput by remember { mutableStateOf("") }
    var jsonError by remember { mutableStateOf<String?>(null) }
    var validationError by remember { mutableStateOf<String?>(null) }
    val nutrientInputs = listOf(draft.calories, draft.protein, draft.sodium, draft.carbs, draft.fat, draft.sugar, draft.fiber, draft.saturatedFat)
    val parsedPrice = runCatching { parseMoneyMicros(draft.purchasePrice) }.getOrNull()
    val parsedPurchaseServings = draft.purchaseServings.numberOrNull()?.takeIf { it > 0.0 }
    val parsedMeasure = draft.measurePerServing.numberOrNull()?.takeIf { it > 0.0 }
    val parsedFixedUnits = draft.fixedPurchaseUnits.toIntOrNull()?.takeIf { it in 1..6 }
    val quantitySpec = ProductQuantitySpec(draft.quantityMode, parsedMeasure)
    val purchaseInput = QuantityInputState(
        servingsText = draft.purchaseServings,
        measureText = draft.purchaseMeasure,
        activeUnit = quantitySpec.preferredOrFallback(draft.preferredLogUnit),
        spec = quantitySpec
    )
    val formFocus = rememberFormFocusCoordinator(
        FormImeSpec("barcode"), FormImeSpec("name"), FormImeSpec("brand"),
        FormImeSpec("serving-label", draft.quantityMode.servingAvailable),
        FormImeSpec("measure", draft.quantityMode.measureAvailable),
        FormImeSpec("calories"), FormImeSpec("protein"), FormImeSpec("sodium"),
        FormImeSpec("carbs"), FormImeSpec("fat"), FormImeSpec("sugar"),
        FormImeSpec("fiber"), FormImeSpec("saturated-fat"), FormImeSpec("purchase-price"),
        FormImeSpec("purchase-servings", quantitySpec.servingAvailable),
        FormImeSpec("purchase-measure", quantitySpec.measureAvailable),
        FormImeSpec("fixed-units", draft.alwaysIncludeInPlanner)
    )
    val valid = draft.name.isNotBlank() && nutrientInputs.all { it.isBlank() || (it.numberOrNull()?.let { n -> n >= 0 } == true) } &&
        (draft.purchasePrice.isBlank() || parsedPrice != null) && parsedPurchaseServings != null &&
        (!draft.quantityMode.measureAvailable || parsedMeasure != null) &&
        parsedFixedUnits != null
    val saveDraft = {
        val productId = product?.productId ?: UUID.randomUUID().toString()
        val entity = ProductEntity(
            productId = productId,
            barcode = draft.barcode.trim().ifBlank { null },
            name = draft.name.trim(),
            brand = draft.brand.trim(),
            servingLabel = draft.servingLabel.ifBlank { "1 serving" },
            quantityMode = draft.quantityMode.name,
            measurePerServing = parsedMeasure,
            preferredLogUnit = ProductQuantitySpec(draft.quantityMode, parsedMeasure)
                .preferredOrFallback(draft.preferredLogUnit).name,
            calories = draft.calories.number(),
            proteinG = draft.protein.number(),
            sodiumMg = draft.sodium.number(),
            carbsG = draft.carbs.number(),
            fatG = draft.fat.number(),
            sugarG = draft.sugar.number(),
            fiberG = draft.fiber.number(),
            saturatedFatG = draft.saturatedFat.number(),
            purchasePriceMicros = parsedPrice,
            purchaseUnitServings = parsedPurchaseServings ?: 1.0,
            includeInPlanner = draft.includeInPlanner && !draft.oneTimeMeal,
            plannerItemType = draft.plannerItemType.name,
            alwaysIncludeInPlanner = draft.alwaysIncludeInPlanner && !draft.oneTimeMeal,
            fixedPurchaseUnits = parsedFixedUnits ?: 1,
            favorite = draft.favorite && !draft.oneTimeMeal,
            expiresAtEpochMs = if (draft.oneTimeMeal) product?.expiresAtEpochMs
                ?: (System.currentTimeMillis() + TEMPORARY_MEAL_LIFETIME_MS) else null,
            notes = product?.notes.orEmpty(),
            createdAt = product?.createdAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        runCatching {
            val extras = parseExtras(productId, draft.extras)
            val review = NutritionVerifier.review(entity, extras)
            require(review.errors.isEmpty()) { review.errors.joinToString(" ") }
            val affectsHistory = linkedUsage.entries > 0 && !draft.existing?.nutritionChanges(entity, extras).isNullOrEmpty()
            if (review.warnings.isNotEmpty() || affectsHistory) pendingReview = entity to extras
            else onSave(entity, extras, 1.0)
        }.onFailure { validationError = it.message ?: "Check nutrition values." }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (product == null) "New product" else "Edit product") },
                navigationIcon = {
                    TextButton(modifier = Modifier.heightIn(min = 48.dp), onClick = {
                        if (product != null) requestBack() else onDismiss()
                    }) { Text("Cancel") }
                },
                actions = {
                    TextButton(
                        modifier = Modifier.heightIn(min = 48.dp),
                        onClick = {
                            if (valid) {
                                validationError = null
                                saveDraft()
                            } else {
                                val invalidNutrient = listOf(
                                    "calories" to draft.calories, "protein" to draft.protein,
                                    "sodium" to draft.sodium, "carbs" to draft.carbs,
                                    "fat" to draft.fat, "sugar" to draft.sugar,
                                    "fiber" to draft.fiber, "saturated-fat" to draft.saturatedFat
                                ).firstOrNull { (_, text) -> text.isNotBlank() && (text.numberOrNull()?.let { it >= 0 } != true) }?.first
                                val invalidKey = when {
                                    draft.name.isBlank() -> "name"
                                    draft.quantityMode.measureAvailable && parsedMeasure == null -> "measure"
                                    invalidNutrient != null -> invalidNutrient
                                    draft.purchasePrice.isNotBlank() && parsedPrice == null -> "purchase-price"
                                    parsedPurchaseServings == null -> "purchase-servings"
                                    parsedFixedUnits == null -> "fixed-units"
                                    else -> "name"
                                }
                                validationError = when (invalidKey) {
                                    "name" -> "Enter a product name before saving."
                                    "purchase-servings" -> "Enter a valid purchase quantity."
                                    "measure" -> "Enter a valid weight or volume basis."
                                    "fixed-units" -> "Fixed purchase units must be from 1 to 6."
                                    else -> "Correct the highlighted numeric field before saving."
                                }
                                formFocus.request(invalidKey)
                            }
                        }
                    ) {
                        Text(if (draft.saveTarget == ProductSaveTarget.CATALOG_ONLY) "Save" else "Save & continue")
                    }
                }
            )
        }
    ) { innerPadding ->
            Column(
                Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 16.dp)
                    .verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                validationError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (product != null && linkedUsage.entries > 0) Text(
                    "Nutrition corrections update ${linkedUsage.entries} linked entries across ${linkedUsage.dates} days. Historical prices stay unchanged.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    draft.barcode,
                    { onDraftChange(draft.copy(barcode = it)) },
                    label = { Text("Barcode (optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = formFocus.action("barcode")),
                    keyboardActions = formFocus.actions("barcode"),
                    modifier = Modifier.fillMaxWidth().formImeField("barcode", formFocus),
                    trailingIcon = {
                        IconButton(onClick = onScanBarcode) {
                            Icon(painterResource(R.drawable.ic_barcode_scan), contentDescription = "Scan product barcode")
                        }
                    }
                )
                OutlinedTextField(
                    draft.name, { onDraftChange(draft.copy(name = it)) }, label = { Text("Product name") },
                    singleLine = true, keyboardOptions = KeyboardOptions(imeAction = formFocus.action("name")),
                    keyboardActions = formFocus.actions("name"),
                    modifier = Modifier.fillMaxWidth().formImeField("name", formFocus)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(draft.oneTimeMeal, { onDraftChange(draft.copy(oneTimeMeal = it)) }, modifier = Modifier.testTag("one-time-meal"))
                    Text("One-time meal · available for 7 days", Modifier.padding(start = 8.dp))
                }
                Text(if (draft.oneTimeMeal) "Hidden after seven days; logged history and cart items stay safe. Not used in planning. Turn off to keep permanently."
                    else "Saved permanently in your catalog.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    draft.brand, { onDraftChange(draft.copy(brand = it)) }, label = { Text("Brand") },
                    singleLine = true, keyboardOptions = KeyboardOptions(imeAction = formFocus.action("brand")),
                    keyboardActions = formFocus.actions("brand"),
                    modifier = Modifier.fillMaxWidth().formImeField("brand", formFocus)
                )
                Box(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { quantityModeExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Quantity basis · ${draft.quantityMode.editorLabel}")
                    }
                    DropdownMenu(expanded = quantityModeExpanded, onDismissRequest = { quantityModeExpanded = false }) {
                        QuantityMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(mode.editorLabel) },
                                onClick = {
                                    val measure = if (mode.measureAvailable && draft.measurePerServing.isBlank()) "100" else draft.measurePerServing
                                    val preferred = ProductQuantitySpec(mode, measure.numberOrNull())
                                        .preferredOrFallback(draft.preferredLogUnit)
                                    val spec = ProductQuantitySpec(mode, measure.numberOrNull())
                                    val servingLabel = when (mode) {
                                        QuantityMode.WEIGHT_ONLY -> "${measure.ifBlank { "100" }} g"
                                        QuantityMode.VOLUME_ONLY -> "${measure.ifBlank { "100" }} ml"
                                        else -> draft.servingLabel
                                    }
                                    onDraftChange(draft.copy(
                                        quantityMode = mode,
                                        measurePerServing = measure,
                                        servingLabel = servingLabel,
                                        preferredLogUnit = preferred,
                                        purchaseMeasure = spec.measureUnit
                                            ?.let { spec.amountFor(draft.purchaseServings.numberOrNull() ?: 1.0, it)?.toEntryText() }.orEmpty()
                                    ))
                                    quantityModeExpanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    draft.servingLabel,
                    { onDraftChange(draft.copy(servingLabel = it)) },
                    enabled = draft.quantityMode.servingAvailable,
                    label = { Text("Serving label") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = formFocus.action("serving-label")),
                    keyboardActions = formFocus.actions("serving-label"),
                    modifier = Modifier.fillMaxWidth().formImeField("serving-label", formFocus)
                )
                if (draft.quantityMode.measureAvailable) {
                    DecimalField(
                        if (draft.quantityMode.servingAvailable) "${draft.quantityMode.measureUnit?.shortLabel} per serving"
                        else "Nutrition basis amount (${draft.quantityMode.measureUnit?.shortLabel})",
                        draft.measurePerServing,
                        onValueChange = { value ->
                            val measure = value.numberOrNull()?.takeIf { it > 0.0 }
                            val servingLabel = when (draft.quantityMode) {
                                QuantityMode.WEIGHT_ONLY -> value.numberOrNull()?.takeIf { it > 0.0 }?.let { "${it.toDisplay()} g" } ?: draft.servingLabel
                                QuantityMode.VOLUME_ONLY -> value.numberOrNull()?.takeIf { it > 0.0 }?.let { "${it.toDisplay()} ml" } ?: draft.servingLabel
                                else -> draft.servingLabel
                            }
                            onDraftChange(draft.copy(
                                measurePerServing = value,
                                servingLabel = servingLabel,
                                purchaseMeasure = measure?.let { amount ->
                                    draft.purchaseServings.numberOrNull()?.let { servings -> (amount * servings).toEntryText() }
                                } ?: draft.purchaseMeasure
                            ))
                        },
                        coordinator = formFocus,
                        fieldKey = "measure"
                    )
                }
                if (product == null) {
                    OutlinedButton(onClick = { showJsonImport = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Import product JSON")
                    }
                }
                OutlinedButton(onClick = onScanNutrition, modifier = Modifier.fillMaxWidth()) { Text("Scan nutrition label") }
                draft.ocrDraft?.let { Text("OCR values: ${it.basis.label}. Review before saving.", style = MaterialTheme.typography.bodySmall) }
                DecimalField("Calories", draft.calories, formFocus, "calories") { onDraftChange(draft.copy(calories = it)) }
                DecimalField("Protein g", draft.protein, formFocus, "protein") { onDraftChange(draft.copy(protein = it)) }
                DecimalField("Sodium mg", draft.sodium, formFocus, "sodium") { onDraftChange(draft.copy(sodium = it)) }
                DecimalField("Carbs g", draft.carbs, formFocus, "carbs") { onDraftChange(draft.copy(carbs = it)) }
                DecimalField("Fat g", draft.fat, formFocus, "fat") { onDraftChange(draft.copy(fat = it)) }
                DecimalField("Sugar g", draft.sugar, formFocus, "sugar") { onDraftChange(draft.copy(sugar = it)) }
                DecimalField("Fiber g", draft.fiber, formFocus, "fiber") { onDraftChange(draft.copy(fiber = it)) }
                DecimalField("Saturated fat g", draft.saturatedFat, formFocus, "saturated-fat") { onDraftChange(draft.copy(saturatedFat = it)) }
                DecimalField("Purchase price ($currencyCode, optional)", draft.purchasePrice, formFocus, "purchase-price") { onDraftChange(draft.copy(purchasePrice = it)) }
                Text("One purchase unit", style = MaterialTheme.typography.labelLarge)
                QuantityInputFields(
                    state = purchaseInput,
                    onChange = { unit, value ->
                        val updated = purchaseInput.edit(unit, value)
                        onDraftChange(draft.copy(
                            purchaseServings = updated.servingsText,
                            purchaseMeasure = updated.measureText
                        ))
                    },
                    onPurchaseUnit = null,
                    coordinator = formFocus,
                    fieldKeyPrefix = "purchase"
                )
                ToggleRow("Favorite", draft.favorite) { onDraftChange(draft.copy(favorite = it)) }
                ToggleRow("Include in daily planning", draft.includeInPlanner) {
                    onDraftChange(draft.copy(includeInPlanner = it, alwaysIncludeInPlanner = if (it) draft.alwaysIncludeInPlanner else false))
                }
                Text("Planner item type", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = draft.plannerItemType == PlannerItemType.FOOD, onClick = { onDraftChange(draft.copy(plannerItemType = PlannerItemType.FOOD)) })
                    Text("Solid food", Modifier.weight(1f))
                    RadioButton(selected = draft.plannerItemType == PlannerItemType.DRINK, onClick = { onDraftChange(draft.copy(plannerItemType = PlannerItemType.DRINK)) })
                    Text("Drink")
                }
                ToggleRow("Always include in plans", draft.alwaysIncludeInPlanner, enabled = draft.includeInPlanner) {
                    onDraftChange(draft.copy(alwaysIncludeInPlanner = it))
                }
                if (draft.alwaysIncludeInPlanner) {
                    DecimalField("Fixed purchase units (1–6)", draft.fixedPurchaseUnits, formFocus, "fixed-units") {
                        onDraftChange(draft.copy(fixedPurchaseUnits = it))
                    }
                }
                OutlinedTextField(
                    draft.extras,
                    { onDraftChange(draft.copy(extras = it)) },
                    label = { Text("Extra nutrients: Name=12 unit") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )
                Spacer(Modifier.height(32.dp))
            }
    }
    if (showJsonImport) {
        AlertDialog(
            onDismissRequest = { showJsonImport = false },
            title = { Text("Import product JSON") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Paste JSON using the schema available in Settings. Existing draft fields are updated only after validation.")
                    OutlinedTextField(
                        value = jsonInput,
                        onValueChange = { jsonInput = it; jsonError = null },
                        label = { Text("Product JSON") },
                        minLines = 8,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth()
                    )
                    jsonError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                Button(
                    enabled = jsonInput.isNotBlank(),
                    onClick = {
                        runCatching { draft.withProductJson(jsonInput) }
                            .onSuccess {
                                onDraftChange(it)
                                showJsonImport = false
                                jsonError = null
                            }
                            .onFailure { jsonError = it.message ?: "Invalid product JSON." }
                    }
                ) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { showJsonImport = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun FoodLogEditDialog(log: FoodLogSnapshot, currencyCode: String, onDismiss: () -> Unit, onSave: (FoodQuantityEdit) -> Unit) {
    var quantity by remember(log.id) { mutableStateOf(QuantityInputState.forLog(log)) }
    var actualPaid by remember { mutableStateOf(log.actualPaidTotalMicros?.toMoneyInput().orEmpty()) }
    var excludeCostFromBudget by remember { mutableStateOf(log.excludeCostFromBudget) }
    val parsedQuantity = quantity.servings
    val parsedPaid = runCatching { parseMoneyMicros(actualPaid) }.getOrNull()
    val priceValid = actualPaid.isBlank() || parsedPaid != null
    val estimate = log.catalogCostPerServingMicros?.let { cost -> parsedQuantity?.let { (cost * it).toLong() } }
    val formFocus = rememberFormFocusCoordinator(
        FormImeSpec("edit-servings", quantity.spec.servingAvailable),
        FormImeSpec("edit-measure", quantity.spec.measureAvailable),
        FormImeSpec("edit-paid")
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit amount") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(log.productName, fontWeight = FontWeight.Bold)
                Text(log.servingLabel, style = MaterialTheme.typography.bodySmall)
                QuantityInputFields(
                    state = quantity,
                    onChange = { unit, value -> quantity = quantity.edit(unit, value) },
                    onPurchaseUnit = null,
                    coordinator = formFocus,
                    fieldKeyPrefix = "edit"
                )
                parsedQuantity?.let { servings ->
                    Text(
                        "${formatCalories(log.caloriesPerServing * servings)} kcal · ${formatDecimal(log.proteinGPerServing * servings)} g protein",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                estimate?.let { Text("Catalog estimate: ${formatMoney(it, currencyCode)}", style = MaterialTheme.typography.bodySmall) }
                DecimalField("Actual paid total (optional)", actualPaid, formFocus, "edit-paid") { actualPaid = it }
                Text("Blank uses the catalog estimate; 0 records a free item.", style = MaterialTheme.typography.bodySmall)
                ToggleRow("Ignore this price in budget calculations", excludeCostFromBudget) { excludeCostFromBudget = it }
            }
        },
        confirmButton = {
            Button(enabled = quantity.valid && priceValid, onClick = {
                parsedQuantity?.let {
                    onSave(log.quantityEdit(
                        quantity = it,
                        enteredUnit = quantity.activeUnit,
                        enteredAmount = requireNotNull(quantity.enteredAmount),
                        actualPaidTotalMicros = parsedPaid,
                        excludeCostFromBudget = excludeCostFromBudget
                    ))
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun ToggleRow(label: String, checked: Boolean, enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun DecimalField(
    label: String,
    value: String,
    coordinator: FormFocusCoordinator? = null,
    fieldKey: String = label,
    onValueChange: (String) -> Unit
) {
    val localCoordinator = coordinator ?: rememberFormFocusCoordinator(FormImeSpec(fieldKey))
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal,
            imeAction = localCoordinator.action(fieldKey)
        ),
        keyboardActions = localCoordinator.actions(fieldKey),
        singleLine = true,
        isError = value.isNotBlank() && parseEntryNumber(value) == null,
        supportingText = if (value.isNotBlank() && (parseEntryNumber(value) == null || value.contains(java.text.DecimalFormatSymbols.getInstance().groupingSeparator))) ({
            val parsed = parseEntryNumber(value)
            Text(parsed?.let { "Value: ${formatDecimal(it)}" }
                ?: "Use your local decimal separator and complete thousands groups.")
        }) else null,
        modifier = Modifier.fillMaxWidth().formImeField(fieldKey, localCoordinator)
    )
}

@Composable
internal fun QuantityInputFields(
    state: QuantityInputState,
    onChange: (QuantityUnit, String) -> Unit,
    onPurchaseUnit: (() -> Unit)?,
    coordinator: FormFocusCoordinator? = null,
    fieldKeyPrefix: String = "quantity"
) {
    val measureUnit = state.spec.measureUnit
    val servingKey = "$fieldKeyPrefix-servings"
    val measureKey = "$fieldKeyPrefix-measure"
    val localCoordinator = coordinator ?: rememberFormFocusCoordinator(
        FormImeSpec(servingKey, state.spec.servingAvailable),
        FormImeSpec(measureKey, state.spec.measureAvailable)
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.servingsText,
            onValueChange = { onChange(QuantityUnit.SERVINGS, it) },
            enabled = state.spec.servingAvailable,
            label = { Text("Servings") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = localCoordinator.action(servingKey)),
            keyboardActions = localCoordinator.actions(servingKey),
            singleLine = true,
            modifier = Modifier.weight(1f).formImeField(servingKey, localCoordinator),
            supportingText = if (!state.spec.servingAvailable) ({ Text("Unavailable") }) else null
        )
        OutlinedTextField(
            value = state.measureText,
            onValueChange = { value -> measureUnit?.let { onChange(it, value) } },
            enabled = state.spec.measureAvailable,
            label = { Text(measureUnit?.shortLabel ?: "g/ml") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = localCoordinator.action(measureKey)),
            keyboardActions = localCoordinator.actions(measureKey),
            singleLine = true,
            modifier = Modifier.weight(1f).formImeField(measureKey, localCoordinator),
            supportingText = if (!state.spec.measureAvailable) ({ Text("Not configured") }) else null
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Logging in ${state.activeUnit.shortLabel}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        onPurchaseUnit?.let { TextButton(onClick = it) { Text("1 purchase unit") } }
    }
}

private fun String.numberOrNull(): Double? = parseEntryNumber(this)
private fun String.number(): Double = numberOrNull() ?: 0.0
private fun Double.toInput(): String = toEntryText()
private fun Double.toReviewInput(): String = toDisplay()
internal fun Double.toDisplay(): String = formatDecimal(this)
private fun parseExtras(productId: String, value: String): List<ProductExtraNutrientEntity> = parseProductExtras(productId, value)

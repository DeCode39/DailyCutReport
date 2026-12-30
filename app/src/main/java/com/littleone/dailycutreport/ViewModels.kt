@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlinx.coroutines.FlowPreview::class)

package com.littleone.dailycutreport

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

class ReportDateViewModel : ViewModel() {
    private var lastToday = LocalDate.now()
    private val _selectedDate = MutableStateFlow(lastToday)
    val selectedDate: StateFlow<LocalDate> = _selectedDate

    fun onDayChanged(today: LocalDate) {
        if (_selectedDate.value == lastToday || _selectedDate.value > today) _selectedDate.value = today
        lastToday = today
    }

    fun select(date: LocalDate) {
        lastToday = LocalDate.now()
        _selectedDate.value = date.coerceAtMost(lastToday)
    }

    fun previous() = select(_selectedDate.value.minusDays(1))
    fun next() = select(_selectedDate.value.plusDays(1))
}

data class TodayUiState(
    val report: DailyReport = DailyReport(LocalDate.now()),
    val burnForecast: BurnForecast? = null,
    val logs: List<FoodLogSnapshot> = emptyList(),
    val goals: UserGoals = UserGoals(),
    val spending: DailySpending = DailySpending(),
    val recommendations: RecommendationResult? = null,
    val planning: Boolean = false,
    val refreshing: Boolean = false,
    val message: String? = null,
    val internalBurn: InternalBurnEstimate? = null
) {
    val calorieAllowance: Double? get() = goals.calorieAllowance(report.projectedBurnCalories)
    val targets: DailyNutritionTargets get() = goals.targetsFor(report.projectedBurnCalories)
    val planningAvailable: Boolean get() = calorieAllowance != null
}

private data class TodayReportState(val report: DailyReport, val forecast: BurnForecast?, val internal: InternalBurnEstimate?)

private data class TodayTransientState(
    val message: String?,
    val recommendations: RecommendationResult?,
    val planning: Boolean,
    val refreshing: Boolean
)

class TodayViewModel(
    private val repository: DailyCutRepository,
    private val selectedDate: StateFlow<LocalDate>
) : ViewModel() {
    private val message = MutableStateFlow<String?>(null)
    private val recommendations = MutableStateFlow<RecommendationResult?>(null)
    private val planning = MutableStateFlow(false)
    private val refreshing = MutableStateFlow(false)
    init {
        viewModelScope.launch {
            runCatching { repository.initialize() }
                .onFailure { message.value = "Could not initialize local data: ${it.message}" }
        }
    }

    val uiState: StateFlow<TodayUiState> = combine(
        selectedDate.flatMapLatest { date ->
            combine(repository.observeReport(date), repository.observeBurnForecast(date), repository.observeInternalBurn(date)) { report, forecast, internal ->
                TodayReportState(report, forecast, internal)
            }
        },
        selectedDate.flatMapLatest(repository::observeFoodLogs),
        selectedDate.flatMapLatest { repository.observeGoals(it) },
        selectedDate.flatMapLatest(repository::observeSpending),
        combine(message, recommendations, planning, refreshing, ::TodayTransientState)
    ) { reportState, logs, goals, spending, transient ->
        TodayUiState(
            report = reportState.report,
            burnForecast = reportState.forecast,
            internalBurn = reportState.internal,
            logs = logs,
            goals = goals,
            spending = spending,
            recommendations = transient.recommendations,
            planning = transient.planning,
            refreshing = transient.refreshing,
            message = transient.message
        )
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState())

    fun planRemainingDay() {
        if (planning.value) return
        viewModelScope.launch {
            planning.value = true
            runCatching { repository.recommendations(uiState.value.report.date) }
                .onSuccess { recommendations.value = it }
                .onFailure { message.value = it.message ?: "Could not generate suggestions." }
            planning.value = false
        }
    }

    fun clearRecommendations() { recommendations.value = null }

    fun refreshHealth() {
        if (refreshing.value) return
        refreshing.value = true
        viewModelScope.launch {
            try {
                repository.refreshRecentHealth()
                    .onSuccess { message.value = "Last 28 days of Health Connect data refreshed." }
                    .onFailure { message.value = it.message ?: "Could not refresh Health Connect." }
            } finally {
                refreshing.value = false
            }
        }
    }

    suspend fun reportJson(date: LocalDate, weekly: Boolean = false): String =
        ReportJsonExporter(repository).export(date, weekly)
    // Never place a large health document in a Bundle or backup.
    val weeklyFile = MutableStateFlow<Pair<LocalDate, String>?>(null)
    fun clearMessage() { message.value = null }
}

sealed interface FoodWorkflowState {
    data object Idle : FoodWorkflowState
    data class ConfirmQuantity(val product: ProductWithExtras) : FoodWorkflowState
    data class EditProduct(val draft: ProductEditorDraft) : FoodWorkflowState
    data class EditQuantity(val log: FoodLogSnapshot) : FoodWorkflowState
    data class ReviewMultiScan(val items: List<MultiScanItem>) : FoodWorkflowState
    data class CopyDestination(val sourceDate: LocalDate, val mealId: String?) : FoodWorkflowState
    data class DeleteProduct(val product: ProductEntity, val usage: ProductUsage, val inCart: Boolean) : FoodWorkflowState
}

data class ProductEditorDraft(
    val existing: ProductWithExtras? = null,
    val saveTarget: ProductSaveTarget = ProductSaveTarget.STANDALONE_LOG,
    val barcode: String = "",
    val name: String = "",
    val brand: String = "",
    val servingLabel: String = "1 serving",
    val quantityMode: QuantityMode = QuantityMode.SERVING_ONLY,
    val measurePerServing: String = "",
    val preferredLogUnit: QuantityUnit = QuantityUnit.SERVINGS,
    val calories: String = "",
    val protein: String = "",
    val sodium: String = "",
    val carbs: String = "",
    val fat: String = "",
    val sugar: String = "",
    val fiber: String = "",
    val saturatedFat: String = "",
    val purchasePrice: String = "",
    val purchaseServings: String = "1",
    val purchaseMeasure: String = "",
    val includeInPlanner: Boolean = true,
    val plannerItemType: PlannerItemType = PlannerItemType.FOOD,
    val alwaysIncludeInPlanner: Boolean = false,
    val fixedPurchaseUnits: String = "1",
    val favorite: Boolean = false,
    val oneTimeMeal: Boolean = false,
    val extras: String = "",
    val ocrDraft: OcrNutritionDraft? = null
) {
    companion object {
        fun create(initialBarcode: String, existing: ProductWithExtras?, saveTarget: ProductSaveTarget): ProductEditorDraft {
            val product = existing?.product
            val mode = QuantityMode.entries.firstOrNull { it.name == product?.quantityMode } ?: QuantityMode.SERVING_ONLY
            val measure = product?.measurePerServing
            val purchaseServings = product?.purchaseUnitServings ?: 1.0
            return ProductEditorDraft(
                existing = existing,
                saveTarget = saveTarget,
                barcode = product?.barcode ?: initialBarcode,
                name = product?.name.orEmpty(),
                brand = product?.brand.orEmpty(),
                servingLabel = product?.servingLabel ?: "1 serving",
                quantityMode = mode,
                measurePerServing = measure?.editableNumber().orEmpty(),
                preferredLogUnit = product?.preferredQuantityUnit() ?: QuantityUnit.SERVINGS,
                calories = product?.calories.editableNumber(),
                protein = product?.proteinG.editableNumber(),
                sodium = product?.sodiumMg.editableNumber(),
                carbs = product?.carbsG.editableNumber(),
                fat = product?.fatG.editableNumber(),
                sugar = product?.sugarG.editableNumber(),
                fiber = product?.fiberG.editableNumber(),
                saturatedFat = product?.saturatedFatG.editableNumber(),
                purchasePrice = product?.purchasePriceMicros?.toMoneyInput().orEmpty(),
                purchaseServings = purchaseServings.editableNumber().ifNullOrBlank("1"),
                purchaseMeasure = ProductQuantitySpec(mode, measure).measureUnit
                    ?.let { ProductQuantitySpec(mode, measure).amountFor(purchaseServings, it)?.editableNumber() }.orEmpty(),
                includeInPlanner = product?.includeInPlanner ?: true,
                plannerItemType = PlannerItemType.entries.firstOrNull { it.name == product?.plannerItemType } ?: PlannerItemType.FOOD,
                alwaysIncludeInPlanner = product?.alwaysIncludeInPlanner ?: false,
                fixedPurchaseUnits = (product?.fixedPurchaseUnits ?: 1).toString(),
                favorite = product?.favorite ?: false,
                oneTimeMeal = product?.expiresAtEpochMs != null,
                extras = existing?.extras?.joinToString("\n") { "${it.name}=${it.value.toEntryText()} ${it.unit}" }.orEmpty()
            )
        }
    }
}

private fun Double?.editableNumber(): String = this?.toEntryText().orEmpty()
private fun String?.ifNullOrBlank(fallback: String): String = if (isNullOrBlank()) fallback else this

sealed interface FoodUiEvent {
    data class Message(val text: String, val undo: FoodUndo? = null) : FoodUiEvent
    data class Threshold(val text: String) : FoodUiEvent
    data object OpenProductEditor : FoodUiEvent
    data object CloseProductEditor : FoodUiEvent
    data object ResumeScanner : FoodUiEvent
    data object ShowDraftReplacement : FoodUiEvent
}

sealed interface FoodUndo {
    data class Single(val value: DeletedFoodLogSnapshot) : FoodUndo
    data class Group(val value: DeletedFoodLogGroup) : FoodUndo
    data class Cart(val item: BulkDraftItem, val date: LocalDate, val token: String = java.util.UUID.randomUUID().toString()) : FoodUndo
    data class Checkout(val draft: BulkDraft, val logs: List<FoodLogSnapshot>, val token: String = java.util.UUID.randomUUID().toString()) : FoodUndo
}

data class FoodsUiState(
    val date: LocalDate = LocalDate.now(),
    val logs: List<FoodLogSnapshot> = emptyList(),
    val products: List<ProductEntity> = emptyList(),
    val recentProducts: List<ProductEntity> = emptyList(),
    val favoriteProducts: List<ProductEntity> = emptyList(),
    val goals: UserGoals = UserGoals(),
    val query: String = "",
    val workflow: FoodWorkflowState = FoodWorkflowState.Idle,
    val bulkDraft: BulkDraft = BulkDraft(),
    val cartVisible: Boolean = false,
    val cartDateConflict: CartDateConflict? = null,
    val recoverableDraft: PendingProductDraft? = null,
    val draftReplacementPending: Boolean = false,
    val cartSubmitting: Boolean = false
)

private data class FoodsCatalogState(
    val products: List<ProductEntity>,
    val recent: List<ProductEntity>,
    val favorites: List<ProductEntity>,
    val workflow: FoodWorkflowState,
    val bulkDraft: BulkDraft,
    val cartVisible: Boolean,
    val cartDateConflict: CartDateConflict?,
    val recoverableDraft: PendingProductDraft?,
    val draftReplacementPending: Boolean,
    val cartSubmitting: Boolean
)

private data class FoodsTransientState(
    val workflow: FoodWorkflowState,
    val bulkDraft: BulkDraft,
    val cartVisible: Boolean,
    val cartDateConflict: CartDateConflict?,
    val recoverableDraft: PendingProductDraft?,
    val draftReplacementPending: Boolean,
    val cartSubmitting: Boolean
)

class FoodsViewModel(
    private val repository: DailyCutRepository,
    private val selectedDate: StateFlow<LocalDate>
) : ViewModel() {
    val temporaryMeals = repository.observeTemporaryMeals()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun duplicateOneTime(product: ProductEntity) = viewModelScope.launch {
        runCatching {
            val source = repository.getProduct(product.productId) ?: error("Product unavailable")
            val draft = ProductEditorDraft.create("", source, ProductSaveTarget.BULK_CART)
                .copy(existing = null, barcode = "", oneTimeMeal = true, includeInPlanner = false,
                    alwaysIncludeInPlanner = false, favorite = false)
            requestProductEditor(draft, selectedDate.value)
        }.onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not duplicate meal")) }
    }
    private val query = MutableStateFlow("")
    private val workflow = MutableStateFlow<FoodWorkflowState>(FoodWorkflowState.Idle)
    private val bulkDraft = MutableStateFlow(BulkDraft())
    private val cartVisible = MutableStateFlow(false)
    private val pendingCartAddition = MutableStateFlow<PendingCartAddition?>(null)
    private val cartDateConflict = MutableStateFlow<CartDateConflict?>(null)
    private val recoverableDraft = MutableStateFlow<PendingProductDraft?>(null)
    private val draftReplacementPending = MutableStateFlow(false)
    private val cartSubmitting = MutableStateFlow(false)
    private var editorDestinationDate: LocalDate? = null
    private var pendingEditorReplacement: PendingProductDraft? = null
    private var draftPersistenceJob: Job? = null
    private var copyJob: Job? = null
    private val cartRestored = CompletableDeferred<Unit>()
    private val cartPersistenceMutex = Mutex()
    private val _scannerSession = MutableStateFlow(ScannerSessionState())
    val scannerSession: StateFlow<ScannerSessionState> = _scannerSession
    private val _events = MutableSharedFlow<FoodUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<FoodUiEvent> = _events.asSharedFlow()
    private val thresholdNotifier = MacroThresholdNotifier()
    private val consumedCartUndo = linkedSetOf<String>()
    private val latestGoals = selectedDate.flatMapLatest { repository.observeGoals(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserGoals())
    private val productSearch = query.debounce(200).distinctUntilChanged().flatMapLatest { value ->
        if (value.isBlank()) flowOf(emptyList()) else repository.observeProducts(value)
    }

    private val catalogState = combine(
        productSearch, repository.observeRecentProducts(), repository.observeFavoriteProducts(),
        combine(
            combine(workflow, bulkDraft, cartVisible, cartDateConflict) { active, draft, visible, conflict ->
                FoodsTransientState(active, draft, visible, conflict, recoverableDraft.value, draftReplacementPending.value, cartSubmitting.value)
            }, recoverableDraft, draftReplacementPending, cartSubmitting
        ) { transient, recoverable, replacement, submitting ->
            transient.copy(recoverableDraft = recoverable, draftReplacementPending = replacement, cartSubmitting = submitting)
        }
    ) { products, recent, favorites, transient ->
        FoodsCatalogState(
            products, recent, favorites, transient.workflow, transient.bulkDraft,
            transient.cartVisible, transient.cartDateConflict, transient.recoverableDraft,
            transient.draftReplacementPending, transient.cartSubmitting
        )
    }
    val uiState: StateFlow<FoodsUiState> = combine(
        selectedDate,
        selectedDate.flatMapLatest(repository::observeFoodLogs),
        catalogState,
        latestGoals
    ) { date, logs, catalog, goals ->
        FoodsUiState(
            date, logs, catalog.products, catalog.recent, catalog.favorites, goals, query.value,
            catalog.workflow, catalog.bulkDraft, catalog.cartVisible, catalog.cartDateConflict,
            catalog.recoverableDraft, catalog.draftReplacementPending, catalog.cartSubmitting
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FoodsUiState())

    init {
        viewModelScope.launch {
            var loaded = false
            try {
                bulkDraft.value = repository.loadCartDraft()
                loaded = true
            } catch (failure: Exception) {
                _events.emit(FoodUiEvent.Message("Could not restore cart. Stored data was not cleared."))
            } finally { cartRestored.complete(Unit) }
            bulkDraft.debounce(250).collectLatest { draft ->
                // Serialize autosave with checkout, and never let a stale save
                // recreate the cart after its logs have committed.
                cartPersistenceMutex.withLock {
                    if (cartSubmitting.value || (!loaded && draft.items.isEmpty())) return@withLock
                    runCatching { repository.saveCartDraft(draft) }.onFailure {
                        _events.emit(FoodUiEvent.Message("Cart changes could not be saved for restart."))
                    }
                }
            }
        }
        viewModelScope.launch {
            runCatching { repository.loadPendingProductDraft() }
                .onSuccess { recoverableDraft.value = it }
                .onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not restore the unfinished product.")) }
        }
    }

    private fun requestProductEditor(draft: ProductEditorDraft, destinationDate: LocalDate) {
        val pending = PendingProductDraft(draft, destinationDate)
        val recoverable = recoverableDraft.value
        if (draft.existing == null && recoverable != null && workflow.value !is FoodWorkflowState.EditProduct) {
            pendingEditorReplacement = pending
            draftReplacementPending.value = true
            viewModelScope.launch { _events.emit(FoodUiEvent.ShowDraftReplacement) }
            return
        }
        openProductEditor(pending)
    }

    private fun openProductEditor(pending: PendingProductDraft) {
        editorDestinationDate = pending.destinationDate
        workflow.value = FoodWorkflowState.EditProduct(pending.draft)
        scheduleDraftPersistence(pending.draft)
        viewModelScope.launch { _events.emit(FoodUiEvent.OpenProductEditor) }
    }

    fun resumePendingProductDraft() {
        val pending = recoverableDraft.value ?: return
        draftReplacementPending.value = false
        pendingEditorReplacement = null
        openProductEditor(pending)
    }

    fun resolveDraftReplacement(discardAndContinue: Boolean?) {
        val replacement = pendingEditorReplacement
        draftReplacementPending.value = false
        pendingEditorReplacement = null
        when (discardAndContinue) {
            true -> viewModelScope.launch {
                clearStoredProductDraft()
                if (replacement != null) openProductEditor(replacement)
            }
            false -> resumePendingProductDraft()
            null -> Unit
        }
    }

    fun discardPendingProductDraft() {
        viewModelScope.launch { clearStoredProductDraft() }
    }

    private fun scheduleDraftPersistence(draft: ProductEditorDraft) {
        if (draft.existing != null) return
        val destination = editorDestinationDate ?: selectedDate.value
        draftPersistenceJob?.cancel()
        draftPersistenceJob = viewModelScope.launch {
            delay(250)
            val pending = PendingProductDraft(draft.copy(ocrDraft = null), destination)
            repository.savePendingProductDraft(pending)
            recoverableDraft.value = pending.takeIf { ProductDraftCodec.isMeaningful(it.draft) }
        }
    }

    private suspend fun clearStoredProductDraft() {
        draftPersistenceJob?.cancel()
        draftPersistenceJob = null
        repository.savePendingProductDraft(null)
        recoverableDraft.value = null
    }

    fun setQuery(value: String) { query.value = value }

    fun beginScanner(context: ScanLaunchContext) {
        val target = context.target
        if (target == ScanTarget.PRODUCT_DRAFT_BARCODE) {
            _scannerSession.value = _scannerSession.value.copy(
                target = target,
                destinationDate = context.destinationDate,
                multiEnabled = false,
                status = "Scan the product barcode"
            )
        } else if (_scannerSession.value.items.isEmpty()) {
            _scannerSession.value = ScannerSessionState(target = target, destinationDate = context.destinationDate)
        } else {
            _scannerSession.value = _scannerSession.value.copy(target = target, destinationDate = context.destinationDate)
        }
    }

    fun setMultiScan(enabled: Boolean) {
        _scannerSession.value = _scannerSession.value.copy(
            multiEnabled = enabled,
            status = if (enabled) "Multi-scan on · scan the first item" else "Point the camera at a barcode"
        )
    }

    fun handleMultiScanBarcode(barcode: String) {
        val normalized = barcode.trim()
        if (normalized.isBlank()) return
        viewModelScope.launch {
            val saved = repository.lookupProduct(normalized)
            if (saved == null) {
                requestProductEditor(
                    ProductEditorDraft.create(normalized, null, ProductSaveTarget.MULTI_SCAN_QUEUE),
                    _scannerSession.value.destinationDate ?: selectedDate.value
                )
                _scannerSession.value = _scannerSession.value.copy(status = "New item · complete product details")
            } else {
                addToScannerQueue(saved.product)
            }
        }
    }

    private fun addToScannerQueue(product: ProductEntity) {
        val current = _scannerSession.value
        val existing = current.items.firstOrNull { it.product.productId == product.productId }
        val items = if (existing == null) {
            current.items + MultiScanItem(product)
        } else {
            current.items.map {
                if (it.product.productId == product.productId) {
                    it.copy(quantityInput = it.quantityInput.withServings(
                        (it.quantity ?: product.purchaseUnitServings) + product.purchaseUnitServings
                    ))
                } else it
            }
        }
        _scannerSession.value = current.copy(items = items, status = "${product.name} · ${items.size} unique queued")
    }

    fun finishMultiScan() {
        val session = _scannerSession.value
        if (session.items.isEmpty()) {
            _scannerSession.value = ScannerSessionState(target = session.target, destinationDate = session.destinationDate)
            return
        }
        if (session.target == ScanTarget.BULK_CART) {
            enqueueCartItems(
                session.items.map { BulkDraftItem(it.product, it.quantityInput) },
                session.destinationDate ?: selectedDate.value,
                openAfter = true
            )
        } else {
            workflow.value = FoodWorkflowState.ReviewMultiScan(session.items)
        }
        _scannerSession.value = ScannerSessionState(target = session.target, destinationDate = session.destinationDate)
    }

    fun updateMultiScanQuantity(productId: String, unit: QuantityUnit, value: String) {
        val review = workflow.value as? FoodWorkflowState.ReviewMultiScan ?: return
        workflow.value = review.copy(items = review.items.map {
            if (it.product.productId == productId) it.copy(quantityInput = it.quantityInput.edit(unit, value)) else it
        })
    }

    fun updateMultiScanActualPaid(productId: String, value: String) {
        val review = workflow.value as? FoodWorkflowState.ReviewMultiScan ?: return
        workflow.value = review.copy(items = review.items.map {
            if (it.product.productId == productId) it.copy(actualPaidText = value) else it
        })
    }

    fun updateMultiScanBudgetExclusion(productId: String, excluded: Boolean) {
        val review = workflow.value as? FoodWorkflowState.ReviewMultiScan ?: return
        workflow.value = review.copy(items = review.items.map {
            if (it.product.productId == productId) it.copy(excludeCostFromBudget = excluded) else it
        })
    }

    fun confirmMultiScan() {
        val review = workflow.value as? FoodWorkflowState.ReviewMultiScan ?: return
        if (review.items.any { it.quantity == null || !it.actualPaidValid }) return
        viewModelScope.launch {
            runCatching {
                repository.addProducts(
                    uiState.value.date,
                    review.items.map {
                        BulkLogSelection(
                            productId = it.product.productId,
                            quantity = requireNotNull(it.quantity),
                            enteredUnit = it.quantityInput.activeUnit.name,
                            enteredAmount = requireNotNull(it.quantityInput.enteredAmount),
                            actualPaidTotalMicros = it.actualPaidTotalMicros,
                            excludeCostFromBudget = it.excludeCostFromBudget
                        )
                    }
                )
            }.onSuccess {
                workflow.value = FoodWorkflowState.Idle
                afterFoodChange(it)
                _events.emit(FoodUiEvent.Message("Logged ${review.items.size} scanned products."))
            }.onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not log scanned products.")) }
        }
    }

    suspend fun productPreview(productId: String): ProductWithExtras? = repository.getProduct(productId)

    fun toggleFavorite(product: ProductEntity) {
        viewModelScope.launch {
            runCatching { repository.setProductFavorite(product.productId, !product.favorite) }
                .onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not update favorite.")) }
        }
    }

    fun handleBarcode(barcode: String, context: ScanLaunchContext) {
        val normalized = barcode.trim()
        if (normalized.isBlank()) return
        viewModelScope.launch {
            val saved = repository.lookupProduct(normalized)
            if (saved == null) {
                requestProductEditor(
                    ProductEditorDraft.create(
                        normalized, null,
                        if (context.target == ScanTarget.BULK_CART) ProductSaveTarget.BULK_CART else ProductSaveTarget.STANDALONE_LOG
                    ),
                    context.destinationDate
                )
            } else if (context.target == ScanTarget.BULK_CART) {
                addProductToCart(saved.product, destinationDate = context.destinationDate, openAfter = true)
            } else workflow.value = FoodWorkflowState.ConfirmQuantity(saved)
        }
    }

    fun selectProduct(product: ProductEntity) {
        viewModelScope.launch {
            repository.getProduct(product.productId)?.let { workflow.value = FoodWorkflowState.ConfirmQuantity(it) }
        }
    }

    fun createProduct() {
        requestProductEditor(
            ProductEditorDraft.create("", null, ProductSaveTarget.BULK_CART),
            selectedDate.value
        )
    }

    fun addProductToCart(
        product: ProductEntity,
        purchaseUnits: Int = 1,
        notify: Boolean = false,
        destinationDate: LocalDate = selectedDate.value,
        openAfter: Boolean = false
    ) {
        if (purchaseUnits <= 0) return
        enqueueCartItems(
            listOf(BulkDraftItem(product, QuantityInputState.forProduct(product, product.purchaseUnitServings * purchaseUnits))),
            destinationDate,
            openAfter
        )
        if (notify) viewModelScope.launch { _events.emit(FoodUiEvent.Message("Added ${product.name} to cart.")) }
    }

    internal fun observeCartDay(date: LocalDate) = combine(
        repository.observeReport(date), repository.observeGoals(date), repository.observeSpending(date), ::CartDay
    )

    fun openCart() { if (bulkDraft.value.items.isNotEmpty()) cartVisible.value = true }
    fun closeCart() { if (!cartSubmitting.value) cartVisible.value = false }

    fun changeCartDate(date: LocalDate): Boolean {
        if (cartSubmitting.value || bulkDraft.value.items.isEmpty() || date > LocalDate.now()) return false
        bulkDraft.value = bulkDraft.value.copy(date = date)
        return true
    }

    fun resolveCartDateConflict(useRequestedDate: Boolean?) {
        if (cartSubmitting.value) return
        val pending = pendingCartAddition.value ?: return
        runCatching { when (useRequestedDate) {
            null -> Unit
            true -> {
                bulkDraft.value = resolveCartAddition(
                    bulkDraft.value, pending, CartDateResolution.START_REQUESTED
                )
                cartVisible.value = true
            }
            false -> {
                bulkDraft.value = resolveCartAddition(
                    bulkDraft.value, pending, CartDateResolution.KEEP_EXISTING
                )
                cartVisible.value = true
            }
        } }.onFailure { failure ->
            cartVisible.value = true
            viewModelScope.launch { _events.emit(FoodUiEvent.Message(failure.message ?: "Review your cart before adding these items.")) }
        }
        pendingCartAddition.value = null
        cartDateConflict.value = null
    }

    private fun enqueueCartItems(items: List<BulkDraftItem>, requestedDate: LocalDate, openAfter: Boolean = false, summary: String? = null) {
        if (!cartRestored.isCompleted) {
            viewModelScope.launch { cartRestored.await(); enqueueCartItems(items, requestedDate, openAfter, summary) }
            return
        }
        if (cartSubmitting.value || requestedDate > LocalDate.now()) {
            viewModelScope.launch { _events.emit(FoodUiEvent.Message("Wait for checkout to finish and choose a date no later than today.")) }
            return
        }
        if (items.isEmpty()) return
        val current = bulkDraft.value
        if (current.items.isNotEmpty() && current.date != null && current.date != requestedDate) {
            pendingCartAddition.value = PendingCartAddition(requestedDate, items, summary)
            cartDateConflict.value = CartDateConflict(current.date, requestedDate, items.size)
            cartVisible.value = false
            return
        }
        runCatching { mergeIntoCart(items, requestedDate, summary) }.onFailure { failure ->
            viewModelScope.launch { _events.emit(FoodUiEvent.Message(failure.message ?: "Review your cart quantities.")) }
            cartVisible.value = true
            return
        }
        if (openAfter) cartVisible.value = true
    }

    private fun mergeIntoCart(items: List<BulkDraftItem>, date: LocalDate, summary: String? = null) {
        bulkDraft.value = resolveCartAddition(
            bulkDraft.value,
            PendingCartAddition(date, items, summary),
            CartDateResolution.KEEP_EXISTING
        )
    }

    fun incrementCartProduct(productId: String, servings: Int = 1) {
        if (cartSubmitting.value) return
        if (servings <= 0) return
        bulkDraft.value = bulkDraft.value.copy(items = bulkDraft.value.items.map { item ->
            if (item.product.productId == productId) item.copy(
                quantityInput = item.quantityInput.withServings((item.quantity ?: 0.0) + servings)
            ) else item
        })
    }

    fun decrementCartProduct(productId: String) {
        if (cartSubmitting.value) return
        bulkDraft.value = bulkDraft.value.copy(items = bulkDraft.value.items.map { item ->
            if (item.product.productId != productId) item else {
                val next = (item.quantity ?: 1.0) - 1.0
                if (next > 0.0) item.copy(quantityInput = item.quantityInput.withServings(next)) else item
            }
        })
    }

    fun removeBulkProduct(productId: String) {
        if (cartSubmitting.value) return
        val current = bulkDraft.value
        val removed = current.items.firstOrNull { it.product.productId == productId } ?: return
        val remaining = current.items.filterNot { it.product.productId == productId }
        bulkDraft.value = current.copy(items = remaining, date = current.date.takeIf { remaining.isNotEmpty() })
        if (remaining.isEmpty()) cartVisible.value = false
        current.date?.let { date -> viewModelScope.launch {
            _events.emit(FoodUiEvent.Message("Removed ${removed.product.name} from cart.", FoodUndo.Cart(removed, date)))
        } }
    }

    fun useLastAmount(productId: String) = viewModelScope.launch {
        if (cartSubmitting.value) return@launch
        val item = bulkDraft.value.items.firstOrNull { it.product.productId == productId } ?: return@launch
        runCatching {
            val previous = repository.lastLoggedAmount(productId) ?: error("No previous logged amount for this food.")
            val unit = QuantityUnit.valueOf(previous.enteredUnit)
            val servings = item.product.quantitySpec().servingsFor(previous.enteredAmount, unit)
                ?: error("The previous amount uses a unit no longer available for this food.")
            if (cartSubmitting.value) return@launch
            bulkDraft.value = bulkDraft.value.copy(items = bulkDraft.value.items.map {
                if (it.product.productId == productId) it.copy(quantityInput = it.quantityInput.withServings(servings, unit)) else it
            })
        }.onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not reuse amount.")) }
    }

    fun requestCopyDayToCart(sourceDate: LocalDate, mealId: String? = null) {
        if (!cartSubmitting.value) workflow.value = FoodWorkflowState.CopyDestination(sourceDate, mealId)
    }

    fun copyDayToCart(sourceDate: LocalDate, mealId: String? = null, destinationDate: LocalDate = LocalDate.now()) {
        if (cartSubmitting.value || copyJob?.isActive == true) return
        workflow.value = FoodWorkflowState.Idle
        // Capture the destination before any suspension, never from the historical screen later.
        copyJob = viewModelScope.launch {
        runCatching {
            cartRestored.await()
            require(destinationDate <= LocalDate.now()) { "Choose a date no later than today." }
            val logs = repository.foodLogsForDate(sourceDate).filter { mealId == null || it.mealId == mealId }
            val skipped = mutableListOf<String>()
            val items = logs.mapNotNull { log ->
                val product = log.productId?.let { repository.getProduct(it)?.product }
                if (product == null) { skipped += "${log.productName}: deleted or detached"; return@mapNotNull null }
                val unit = QuantityUnit.entries.firstOrNull { it.name == log.enteredUnit }
                val servings = unit?.let { product.quantitySpec().servingsFor(log.enteredAmount, it) }
                if (unit == null || servings == null) { skipped += "${log.productName}: incompatible quantity unit"; return@mapNotNull null }
                BulkDraftItem(product, QuantityInputState.forProduct(product, servings).withServings(servings, unit))
            }
            if (items.isEmpty()) error("No foods available to copy." + if (skipped.isEmpty()) "" else " Skipped: ${skipped.joinToString("; ")}")
            val summary = "Copied ${items.size} of ${logs.size} entries from $sourceDate. Old actual-paid totals were not copied." +
                if (skipped.isEmpty()) "" else "\nSkipped: ${skipped.joinToString("; ")}."
            enqueueCartItems(items, destinationDate, openAfter = true, summary = summary)
        }.onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not copy foods.")) }
        }
    }

    fun requestDeleteProduct(product: ProductEntity) = viewModelScope.launch {
        runCatching { repository.productUsage(product.productId) }
            .onSuccess { workflow.value = FoodWorkflowState.DeleteProduct(product, it,
                bulkDraft.value.items.any { item -> item.product.productId == product.productId }) }
            .onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not check food history.")) }
    }

    suspend fun productUsage(productId: String): ProductUsage = repository.productUsage(productId)

    fun confirmDeleteProduct() {
        val pending = workflow.value as? FoodWorkflowState.DeleteProduct ?: return
        workflow.value = FoodWorkflowState.Idle
        viewModelScope.launch {
            runCatching { repository.deleteCatalogProduct(pending.product.productId) }
                .onSuccess { usage ->
                    val current = bulkDraft.value
                    val remaining = current.items.filterNot { it.product.productId == pending.product.productId }
                    bulkDraft.value = current.copy(items = remaining, date = current.date.takeIf { remaining.isNotEmpty() })
                    if (remaining.isEmpty()) cartVisible.value = false
                    _events.emit(FoodUiEvent.Message("Deleted ${pending.product.name}; preserved ${usage.entries} historical entries."))
                }.onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not delete food.")) }
        }
    }

    fun updateBulkQuantity(productId: String, unit: QuantityUnit, value: String) {
        if (cartSubmitting.value) return
        bulkDraft.value = bulkDraft.value.copy(items = bulkDraft.value.items.map {
            if (it.product.productId == productId) it.copy(quantityInput = it.quantityInput.edit(unit, value)) else it
        })
    }

    fun resetBulkQuantity(productId: String) {
        if (cartSubmitting.value) return
        bulkDraft.value = bulkDraft.value.copy(items = bulkDraft.value.items.map {
            if (it.product.productId == productId) it.copy(
                quantityInput = it.quantityInput.withServings(it.product.purchaseUnitServings)
            ) else it
        })
    }

    fun updateBulkLabel(value: String) { if (!cartSubmitting.value) bulkDraft.value = bulkDraft.value.copy(label = value) }
    fun updateBulkPaid(value: String) { if (!cartSubmitting.value) bulkDraft.value = bulkDraft.value.copy(actualPaidText = value) }
    fun updateBulkBudgetExclusion(value: Boolean) { if (!cartSubmitting.value) bulkDraft.value = bulkDraft.value.copy(excludeCostFromBudget = value) }
    fun discardBulkDraft() {
        if (cartSubmitting.value) return
        bulkDraft.value = BulkDraft()
        cartVisible.value = false
    }

    fun confirmBulkPurchase() {
        if (cartSubmitting.value) return
        val draft = bulkDraft.value
        val date = draft.date ?: return
        if (!draft.isValid) return
        cartSubmitting.value = true
        viewModelScope.launch {
            try {
                runCatching { cartPersistenceMutex.withLock { repository.checkoutCart(draft) } }
                    .onSuccess { result ->
                        workflow.value = FoodWorkflowState.Idle
                        bulkDraft.value = BulkDraft()
                        cartVisible.value = false
                        afterFoodChange(result)
                        _events.emit(FoodUiEvent.Message(
                            "Logged ${draft.items.size} cart item(s) to $date.",
                            result.addedLogs.takeIf { it.isNotEmpty() }?.let { FoodUndo.Checkout(draft, it) }
                        ))
                    }
                    .onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not bulk log items.")) }
            } finally {
                cartSubmitting.value = false
            }
        }
    }

    fun editProduct(product: ProductEntity) {
        viewModelScope.launch {
            repository.getProduct(product.productId)?.let {
                requestProductEditor(
                    ProductEditorDraft.create(product.barcode.orEmpty(), it, ProductSaveTarget.CATALOG_ONLY),
                    selectedDate.value
                )
            }
        }
    }
    fun cancelDialogs() { workflow.value = FoodWorkflowState.Idle }

    fun cancelProductEditor() {
        val isNew = (workflow.value as? FoodWorkflowState.EditProduct)?.draft?.existing == null
        workflow.value = FoodWorkflowState.Idle
        if (isNew) viewModelScope.launch { clearStoredProductDraft() }
    }

    fun leaveProductEditor() {
        val draft = (workflow.value as? FoodWorkflowState.EditProduct)?.draft ?: return
        workflow.value = FoodWorkflowState.Idle
        if (draft.existing == null) {
            draftPersistenceJob?.cancel()
            viewModelScope.launch {
                val pending = PendingProductDraft(draft.copy(ocrDraft = null), editorDestinationDate ?: selectedDate.value)
                repository.savePendingProductDraft(pending)
                recoverableDraft.value = pending.takeIf { ProductDraftCodec.isMeaningful(it.draft) }
            }
        }
    }

    fun confirmAdd(quantity: LoggedQuantity, actualPaidTotalMicros: Long?, excludeCostFromBudget: Boolean) {
        val selected = (workflow.value as? FoodWorkflowState.ConfirmQuantity)?.product ?: return
        val date = uiState.value.date
        viewModelScope.launch {
            runCatching {
                repository.addProduct(
                    date, selected, quantity.servings, actualPaidTotalMicros, excludeCostFromBudget,
                    quantity.enteredUnit, quantity.enteredAmount
                )
            }
                .onSuccess { result ->
                    workflow.value = FoodWorkflowState.Idle
                    afterFoodChange(result)
                    _events.emit(FoodUiEvent.Message("Added ${selected.product.name}."))
                }
                .onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not add food.")) }
        }
    }

    fun saveProduct(product: ProductEntity, extras: List<ProductExtraNutrientEntity>, _quantity: Double) {
        val editor = workflow.value as? FoodWorkflowState.EditProduct ?: return
        viewModelScope.launch {
            runCatching {
                repository.saveProduct(product, extras)
            }.onSuccess { result ->
                if (editor.draft.existing == null) clearStoredProductDraft()
                when (editor.draft.saveTarget) {
                    ProductSaveTarget.STANDALONE_LOG -> {
                        workflow.value = FoodWorkflowState.ConfirmQuantity(ProductWithExtras(product, extras))
                        _events.emit(FoodUiEvent.CloseProductEditor)
                        _events.emit(FoodUiEvent.Message("Saved ${product.name}. Confirm quantity to add it."))
                    }
                    ProductSaveTarget.BULK_CART -> {
                        addProductToCart(
                            product, notify = false,
                            destinationDate = editorDestinationDate ?: selectedDate.value,
                            openAfter = true
                        )
                        workflow.value = FoodWorkflowState.Idle
                        _events.emit(FoodUiEvent.CloseProductEditor)
                        _events.emit(FoodUiEvent.Message("Saved ${product.name} and added it to the cart."))
                    }
                    ProductSaveTarget.MULTI_SCAN_QUEUE -> {
                        addToScannerQueue(product)
                        workflow.value = FoodWorkflowState.Idle
                        _events.emit(FoodUiEvent.ResumeScanner)
                    }
                    ProductSaveTarget.CATALOG_ONLY -> {
                        bulkDraft.value = bulkDraft.value.copy(items = bulkDraft.value.items.map { item ->
                            if (item.product.productId == result.product.productId) item.copy(product = result.product) else item
                        })
                        workflow.value = FoodWorkflowState.Idle
                        _events.emit(FoodUiEvent.CloseProductEditor)
                        val linked = if (result.linkedEntriesUpdated == 0) "" else " Updated ${result.linkedEntriesUpdated} linked log entr${if (result.linkedEntriesUpdated == 1) "y" else "ies"}."
                        _events.emit(FoodUiEvent.Message("Updated ${product.name}.$linked"))
                    }
                }
            }.onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not save product.")) }
        }
    }

    fun edit(log: FoodLogSnapshot) { workflow.value = FoodWorkflowState.EditQuantity(log) }

    fun applyOcr(draft: OcrNutritionDraft) {
        val editor = workflow.value as? FoodWorkflowState.EditProduct ?: return
        updateProductDraft(editor.draft.mergeOcr(draft))
    }

    fun updateProductDraft(updated: ProductEditorDraft) {
        if (workflow.value is FoodWorkflowState.EditProduct) {
            workflow.value = FoodWorkflowState.EditProduct(updated)
            scheduleDraftPersistence(updated)
        }
    }

    fun applyScannedBarcodeToDraft(barcode: String) {
        val editor = workflow.value as? FoodWorkflowState.EditProduct ?: return
        val normalized = barcode.trim()
        if (normalized.isBlank()) return
        viewModelScope.launch {
            val owner = repository.lookupProduct(normalized)
            if (owner != null && owner.product.productId != editor.draft.existing?.product?.productId) {
                _events.emit(FoodUiEvent.Message("That barcode belongs to ${owner.product.name}."))
            } else {
                updateProductDraft(editor.draft.copy(barcode = normalized))
                _events.emit(FoodUiEvent.Message("Barcode added to product draft."))
            }
        }
    }

    fun saveLogEdit(edit: FoodQuantityEdit) {
        viewModelScope.launch {
            runCatching { repository.updateFoodLog(edit) }
                .onSuccess { result ->
                    workflow.value = FoodWorkflowState.Idle
                    afterFoodChange(result)
                    _events.emit(FoodUiEvent.Message("Food entry updated."))
                }
                .onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not update food.")) }
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            runCatching { repository.deleteFoodLog(id) }
                .onSuccess { result ->
                    afterFoodChange(result)
                    _events.emit(FoodUiEvent.Message("Food entry deleted.", result.deleted?.let(FoodUndo::Single)))
                }
                .onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not delete food.")) }
        }
    }

    fun undoDelete(deleted: DeletedFoodLogSnapshot) {
        viewModelScope.launch {
            runCatching { repository.restoreFoodLog(deleted) }
                .onSuccess { result ->
                    afterFoodChange(result)
                    _events.emit(FoodUiEvent.Message("Food entry restored."))
                }
                .onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not restore food.")) }
        }
    }

    fun deleteGroup(mealId: String) {
        viewModelScope.launch {
            runCatching { repository.deleteFoodLogGroup(mealId) }
                .onSuccess { result ->
                    afterFoodChange(FoodMutationResult(result.date, result.before, result.after))
                    _events.emit(FoodUiEvent.Message("Bulk order deleted.", FoodUndo.Group(result.deleted)))
                }
                .onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not delete bulk order.")) }
        }
    }

    fun undo(undo: FoodUndo) {
        when (undo) {
            is FoodUndo.Checkout -> {
                if (cartSubmitting.value || !consumedCartUndo.add(undo.token)) return
                cartSubmitting.value = true
                viewModelScope.launch {
                    try {
                        check(bulkDraft.value.items.isEmpty()) { "Keep or finish your new cart; checkout was not undone." }
                        val result = cartPersistenceMutex.withLock { repository.undoCheckout(undo.logs, undo.draft) }
                        bulkDraft.value = undo.draft
                        cartVisible.value = true
                        afterFoodChange(result)
                        _events.emit(FoodUiEvent.Message("Checkout undone. Items restored to the cart for ${undo.draft.date}."))
                    } catch (failure: Exception) {
                        consumedCartUndo.remove(undo.token)
                        _events.emit(FoodUiEvent.Message(failure.message ?: "Could not undo checkout."))
                    } finally { cartSubmitting.value = false }
                }
            }
            is FoodUndo.Cart -> if (consumedCartUndo.add(undo.token)) {
                if (consumedCartUndo.size > 64) consumedCartUndo.remove(consumedCartUndo.first())
                enqueueCartItems(listOf(undo.item), undo.date, openAfter = true)
            }
            is FoodUndo.Single -> undoDelete(undo.value)
            is FoodUndo.Group -> viewModelScope.launch {
                runCatching { repository.restoreFoodLogGroup(undo.value) }
                    .onSuccess { _events.emit(FoodUiEvent.Message("Bulk order restored.")) }
                    .onFailure { _events.emit(FoodUiEvent.Message(it.message ?: "Could not restore bulk order.")) }
            }
        }
    }

    private suspend fun afterFoodChange(result: FoodMutationResult) {
        val targets = runCatching {
            repository.observeGoals(result.date).first()
                .targetsFor(repository.observeReport(result.date).first().projectedBurnCalories)
        }.getOrNull() ?: return
        thresholdNotifier.crossingMessage(result.date, result.before, result.after, targets)
            ?.let { _events.emit(FoodUiEvent.Threshold(it)) }
    }
}

internal fun ProductEditorDraft.mergeOcr(ocr: OcrNutritionDraft): ProductEditorDraft {
    val adjusted = adjustOcrBasis(ocr)
    fun accepted(field: OcrField, previous: String): String = adjusted.values[field]?.toEntryText() ?: previous
    val inferred = ocr.quantitySpec()
    val canSeedQuantity = canSeedOcrQuantity()
    return copy(
        servingLabel = if (canSeedQuantity && ocr.servingLabel.isNotBlank()) ocr.servingLabel else servingLabel,
        quantityMode = if (canSeedQuantity) inferred.mode else quantityMode,
        measurePerServing = if (canSeedQuantity) inferred.measurePerServing?.toEntryText().orEmpty() else measurePerServing,
        purchaseMeasure = if (canSeedQuantity && inferred.measureAvailable) {
            parseEntryNumber(purchaseServings)?.let { inferred.amountFor(it, requireNotNull(inferred.measureUnit)) }?.toEntryText().orEmpty()
        } else purchaseMeasure,
        preferredLogUnit = if (canSeedQuantity && !inferred.mode.servingAvailable) inferred.measureUnit ?: QuantityUnit.SERVINGS else preferredLogUnit,
        calories = accepted(OcrField.CALORIES, calories),
        protein = accepted(OcrField.PROTEIN, protein),
        sodium = accepted(OcrField.SODIUM, sodium),
        carbs = accepted(OcrField.CARBS, carbs),
        fat = accepted(OcrField.FAT, fat),
        sugar = accepted(OcrField.SUGAR, sugar),
        fiber = accepted(OcrField.FIBER, fiber),
        saturatedFat = accepted(OcrField.SATURATED_FAT, saturatedFat),
        ocrDraft = adjusted
    )
}

private fun ProductEditorDraft.canSeedOcrQuantity() = existing == null &&
    quantityMode == QuantityMode.SERVING_ONLY && measurePerServing.isBlank() &&
    (servingLabel.isBlank() || servingLabel == "1 serving")

private fun OcrNutritionDraft.quantitySpec() = when (basis) {
    OcrBasis.PER_100_G -> ProductQuantitySpec(QuantityMode.WEIGHT_ONLY, 100.0)
    OcrBasis.PER_100_ML -> ProductQuantitySpec(QuantityMode.VOLUME_ONLY, 100.0)
    OcrBasis.PER_SERVING -> inferQuantitySpec(servingLabel).spec
}

/** A label column must refer to the same physical quantity as the product's nutrient fields. */
internal fun ProductEditorDraft.adjustOcrBasis(ocr: OcrNutritionDraft): OcrNutritionDraft {
    if (canSeedOcrQuantity()) return ocr
    val source = ocr.quantitySpec()
    val target = if (quantityMode.measureAvailable) ProductQuantitySpec(quantityMode, parseEntryNumber(measurePerServing))
        else inferQuantitySpec(servingLabel).spec
    if (source.measureUnit == null && quantityMode.servingAvailable) return ocr
    if (ocr.basis == OcrBasis.PER_SERVING && target.measureUnit == null) return ocr
    val from = source.measurePerServing
    val to = target.measurePerServing
    require(source.measureUnit == target.measureUnit && from != null && from > 0 && to != null && to > 0) {
        "Choose a matching column or set the product's serving weight or volume first."
    }
    if (from == to) return ocr
    return ocr.copy(servingLabel = servingLabel, values = ocr.values.mapValues { (_, value) ->
        java.math.BigDecimal.valueOf(value).multiply(java.math.BigDecimal.valueOf(to))
            .divide(java.math.BigDecimal.valueOf(from), java.math.MathContext.DECIMAL64).toDouble()
            .also { require(it.isFinite()) { "Check the serving size." } }
    })
}

data class OcrUiState(
    val images: List<PreparedOcrImage> = emptyList(),
    val language: OcrLanguage = OcrLanguage.AUTO,
    val preparing: Boolean = false,
    val processing: Boolean = false,
    val review: OcrReviewForm? = null,
    val message: String? = null
)

class OcrViewModel(
    private val ocr: NutritionLabelOcr,
    private val preprocessor: NutritionImagePreprocessor
) : ViewModel() {
    private val _uiState = MutableStateFlow(OcrUiState())
    val uiState: StateFlow<OcrUiState> = _uiState
    private var extractionJob: Job? = null
    private var cachedRows = emptyMap<android.net.Uri, List<OcrTextDocument>>()

    private fun invalidateReview() {
        extractionJob?.cancel()
        _uiState.value = _uiState.value.copy(processing = false, review = null, message = null)
    }

    suspend fun preview(uri: android.net.Uri, rotationDegrees: Int) = preprocessor.preview(uri, rotationDegrees)

    suspend fun prepareImage(uri: android.net.Uri, crop: CropRegion, rotationDegrees: Int): Boolean {
        if (_uiState.value.images.size >= 3 || _uiState.value.preparing) return false
        invalidateReview()
        _uiState.value = _uiState.value.copy(preparing = true)
        return runCatching { preprocessor.prepare(uri, crop, rotationDegrees) }
            .onSuccess { prepared ->
                _uiState.value = _uiState.value.copy(
                    images = _uiState.value.images + prepared,
                    preparing = false,
                    review = null
                )
            }
            .onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    preparing = false,
                    message = "Could not prepare image: ${error.message ?: "unknown error"}"
                )
            }.isSuccess
    }

    fun removeImage(image: PreparedOcrImage) {
        invalidateReview()
        cachedRows = cachedRows - image.uri
        preprocessor.delete(image.uri)
        _uiState.value = _uiState.value.copy(images = _uiState.value.images - image, review = null)
    }

    fun setLanguage(language: OcrLanguage) {
        if (_uiState.value.language == language) return
        invalidateReview()
        cachedRows = emptyMap()
        _uiState.value = _uiState.value.copy(language = language)
    }

    fun extract() {
        val state = _uiState.value
        if (state.processing || state.images.isEmpty()) return
        extractionJob = viewModelScope.launch {
            _uiState.value = state.copy(processing = true, message = null)
            val images = state.images.map { it.uri }
            // Explicit retries still rerun OCR. When adding a crop only read the new image.
            val result = ocr.extract(images, state.language, if (state.review == null) cachedRows else emptyMap())
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            when (result) {
                is OcrResult.Success -> {
                    cachedRows = result.review.documents.groupBy { images[it.sourceImage] }
                    _uiState.value = _uiState.value.copy(processing = false, review = OcrReviewForm(result.review))
                }
                is OcrResult.Failed -> _uiState.value = _uiState.value.copy(
                    processing = false,
                    review = OcrReviewForm(OcrReview(warnings = listOf(result.message)))
                )
                OcrResult.Cancelled -> _uiState.value = _uiState.value.copy(processing = false)
            }
        }
    }

    fun updateReview(form: OcrReviewForm) {
        _uiState.value = _uiState.value.copy(review = form)
    }

    fun reset() {
        extractionJob?.cancel()
        extractionJob = null
        cachedRows = emptyMap()
        _uiState.value = OcrUiState()
        preprocessor.cleanup()
    }
}

data class SettingsUiState(
    val healthAvailable: Boolean = false,
    val corePermissionsGranted: Boolean = false,
    val nutritionPermissionGranted: Boolean = false,
    val nutritionWritePermissionGranted: Boolean = false,
    val weightPermissionGranted: Boolean = false,
    val weightWritePermissionGranted: Boolean = false,
    val weightSyncStatus: String? = null,
    val nutritionSyncStatus: String? = null,
    val healthHistoryStatus: String? = null,
    val goals: UserGoals = UserGoals(),
    val healthProfile: HealthProfile = HealthProfile(),
    val isRefreshingHealth: Boolean = false,
    val message: String? = null
)

class SettingsViewModel(private val repository: DailyCutRepository) : ViewModel() {
    val weightReminders by lazy {
        repository.observeWeightReminders().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    }

    fun setWeightReminders(enabled: Boolean) {
        viewModelScope.launch {
            runCatching { repository.setWeightReminders(enabled) }
                .onFailure { _uiState.value = _uiState.value.copy(message = "Could not save reminder preference.") }
        }
    }

    val activitySample by lazy {
        repository.observeActivitySample().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    }
    private val _sampling = MutableStateFlow(false)
    val sampling: StateFlow<Boolean> = _sampling

    fun collectActivitySample() {
        if (!_sampling.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val result = repository.collectActivitySample()
                _uiState.value = _uiState.value.copy(message = if (result.isSuccess)
                    "Activity sample saved locally. Export a new encrypted backup to include it."
                else "Could not collect activity. Check permissions and data, then retry. Saved data is unchanged.")
            } finally {
                _sampling.value = false
            }
        }
    }

    fun clearActivitySample() {
        if (!_sampling.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                repository.clearActivitySample()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(message = "Could not remove activity sample.")
            } finally {
                _sampling.value = false
            }
        }
    }

    fun saveBodyProfile(profile: GoalAssistantProfile, onSuccess: () -> Unit) = viewModelScope.launch {
        runCatching { repository.saveBodyProfile(profile) }.onSuccess { onSuccess() }
            .onFailure { _uiState.value = _uiState.value.copy(message = it.message) }
    }
    val goalAssistant = repository.observeGoalAssistant().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val _goalSuggestion = MutableStateFlow<GoalSuggestion?>(null)
    val goalSuggestion: StateFlow<GoalSuggestion?> = _goalSuggestion
    private val _goalApplying = MutableStateFlow(false)
    val goalApplying: StateFlow<Boolean> = _goalApplying
    private var suggestionJob: Job? = null
    fun clearGoalSuggestion() { suggestionJob?.cancel(); _goalSuggestion.value = null }
    fun previewGoals(profile: GoalAssistantProfile) {
        clearGoalSuggestion()
        suggestionJob = viewModelScope.launch {
            runCatching { repository.previewGoalSuggestion(profile) }
                .onSuccess { _goalSuggestion.value = it }
                .onFailure { _uiState.value = _uiState.value.copy(message = it.message ?: "Could not suggest goals.") }
        }
    }
    fun applyGoals(profile: GoalAssistantProfile, onSuccess: () -> Unit = {}) {
        if (_goalApplying.value) return
        _goalApplying.value = true
        viewModelScope.launch {
            try {
                repository.applyGoalSuggestion(profile)
                clearGoalSuggestion()
                _uiState.value = _uiState.value.copy(message = "Goal suggestions applied.")
                onSuccess()
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { _uiState.value = _uiState.value.copy(message = error.message ?: "Could not apply goals.") }
            finally { _goalApplying.value = false }
        }
    }
    fun stopGoalAssistant(restorePrevious: Boolean) {
        viewModelScope.launch {
            runCatching { repository.stopGoalAdaptation(restorePrevious) }
                .onFailure { _uiState.value = _uiState.value.copy(message = it.message ?: "Could not update goals.") }
        }
    }
    private val _uiState = MutableStateFlow(SettingsUiState(
        healthAvailable = repository.healthConnectAvailable()
    ))
    val uiState: StateFlow<SettingsUiState> = _uiState

    init {
        viewModelScope.launch {
            repository.observeGoals().collect { goals -> _uiState.value = _uiState.value.copy(goals = goals) }
        }
        viewModelScope.launch {
            repository.observeHealthProfile().collect { profile ->
                _uiState.value = _uiState.value.copy(healthProfile = profile)
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.value = SettingsUiState(
                healthAvailable = repository.healthConnectAvailable(),
                corePermissionsGranted = repository.healthCorePermissionsGranted(),
                nutritionPermissionGranted = repository.healthNutritionPermissionGranted(),
                nutritionWritePermissionGranted = repository.healthNutritionWritePermissionGranted(),
                weightPermissionGranted = repository.healthWeightPermissionGranted(),
                weightWritePermissionGranted = repository.healthWeightWritePermissionGranted(),
                weightSyncStatus = repository.weightSyncStatus(),
                nutritionSyncStatus = repository.nutritionSyncStatus(),
                healthHistoryStatus = repository.healthHistoryStatus(),
                goals = _uiState.value.goals,
                healthProfile = _uiState.value.healthProfile,
                isRefreshingHealth = _uiState.value.isRefreshingHealth,
                message = _uiState.value.message
            )
        }
    }

    fun permissionsChanged() {
        viewModelScope.launch {
            repository.syncWeights()
            repository.ensureHealthBootstrap()
            refresh()
        }
    }

    fun saveGoals(goals: UserGoals) {
        viewModelScope.launch {
            runCatching { repository.updateGoals(goals) }
                .onSuccess { _uiState.value = _uiState.value.copy(goals = goals, message = "Goals and budget saved.") }
                .onFailure { _uiState.value = _uiState.value.copy(message = it.message ?: "Could not save goals.") }
        }
    }

    fun saveGoalsAndProfile(goals: UserGoals, profile: HealthProfile) {
        viewModelScope.launch {
            runCatching {
                repository.updateGoals(goals)
                repository.updateHealthProfile(profile)
            }.onSuccess {
                _uiState.value = _uiState.value.copy(
                    goals = goals,
                    healthProfile = profile,
                    message = "Goals, budget, and weight target saved."
                )
            }.onFailure {
                _uiState.value = _uiState.value.copy(message = it.message ?: "Could not save goals.")
            }
        }
    }

    fun refreshHealth() {
        if (_uiState.value.isRefreshingHealth) return
        _uiState.value = _uiState.value.copy(isRefreshingHealth = true)
        viewModelScope.launch {
            try {
                repository.refreshRecentHealth()
                    .onSuccess { _uiState.value = _uiState.value.copy(message = "Last 28 days of Health Connect data refreshed.") }
                    .onFailure { _uiState.value = _uiState.value.copy(message = "Health refresh failed: ${it.message ?: "unknown error"}") }
            } finally {
                _uiState.value = _uiState.value.copy(isRefreshingHealth = false)
                refresh()
            }
        }
    }

    fun exportBackup(uri: android.net.Uri, password: String) {
        viewModelScope.launch {
            repository.exportBackup(uri, password.toCharArray())
                .onSuccess { _uiState.value = _uiState.value.copy(message = "Encrypted backup saved.") }
                .onFailure { _uiState.value = _uiState.value.copy(message = "Backup failed: ${it.message}") }
        }
    }

    fun restoreBackup(uri: android.net.Uri, password: String) {
        viewModelScope.launch {
            repository.restoreBackup(uri, password.toCharArray())
                .onSuccess { _uiState.value = _uiState.value.copy(message = "Backup restored.") }
                .onFailure { _uiState.value = _uiState.value.copy(message = "Restore failed: ${it.message}") }
        }
    }

    fun clearMessage() { _uiState.value = _uiState.value.copy(message = null) }
}

data class PlannerSettingsUiState(
    val query: String = "",
    val products: List<ProductEntity> = emptyList(),
    val amountDrafts: Map<String, String> = emptyMap(),
    val errors: Map<String, String> = emptyMap()
) {
    val visibleProducts: List<ProductEntity>
        get() {
            val normalized = query.trim().lowercase()
            return if (normalized.isBlank()) products else products.filter { product ->
                product.name.lowercase().contains(normalized) ||
                    product.brand.lowercase().contains(normalized) ||
                    product.barcode.orEmpty().lowercase().contains(normalized)
            }
        }
}

class PlannerSettingsViewModel(private val repository: DailyCutRepository) : ViewModel() {
    private val query = MutableStateFlow("")
    private val products = repository.observePlannerProducts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val amountDrafts = MutableStateFlow<Map<String, String>>(emptyMap())
    private val errors = MutableStateFlow<Map<String, String>>(emptyMap())
    private val saveJobs = mutableMapOf<String, Job>()
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val uiState: StateFlow<PlannerSettingsUiState> =
        combine(query, products, amountDrafts, errors, ::PlannerSettingsUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlannerSettingsUiState())

    fun setQuery(value: String) { query.value = value }

    fun setIncluded(product: ProductEntity, included: Boolean) {
        save(product, included = included, fixed = product.alwaysIncludeInPlanner && included)
    }

    fun setItemType(product: ProductEntity, itemType: PlannerItemType) {
        save(product, itemType = itemType)
    }

    fun setFixed(product: ProductEntity, fixed: Boolean) {
        if (!product.includeInPlanner) return
        save(product, fixed = fixed)
    }

    fun setFixedUnitsText(product: ProductEntity, value: String) {
        amountDrafts.value = amountDrafts.value + (product.productId to value)
        val units = value.toIntOrNull()?.takeIf { it in 1..6 }
        if (units == null) {
            errors.value = errors.value + (product.productId to "Enter a whole number from 1 to 6.")
            saveJobs.remove(product.productId)?.cancel()
            return
        }
        errors.value = errors.value - product.productId
        saveJobs.remove(product.productId)?.cancel()
        saveJobs[product.productId] = viewModelScope.launch {
            delay(300)
            save(product, fixedUnits = units, clearDraftOnSuccess = true)
        }
    }

    private fun save(
        product: ProductEntity,
        included: Boolean = product.includeInPlanner,
        itemType: PlannerItemType = PlannerItemType.entries.firstOrNull { it.name == product.plannerItemType }
            ?: PlannerItemType.FOOD,
        fixed: Boolean = product.alwaysIncludeInPlanner,
        fixedUnits: Int = amountDrafts.value[product.productId]?.toIntOrNull() ?: product.fixedPurchaseUnits,
        clearDraftOnSuccess: Boolean = false
    ) {
        viewModelScope.launch {
            runCatching {
                repository.updatePlannerSettings(
                    PlannerProductSettings(product.productId, included, itemType, fixed && included, fixedUnits)
                )
            }.onSuccess {
                errors.value = errors.value - product.productId
                if (clearDraftOnSuccess) amountDrafts.value = amountDrafts.value - product.productId
            }.onFailure { error ->
                amountDrafts.value = amountDrafts.value - product.productId
                errors.value = errors.value + (product.productId to (error.message ?: "Could not save planner settings."))
                _events.emit(error.message ?: "Could not save planner settings.")
            }
        }
    }
}

data class HealthUiState(
    val dashboard: HealthDashboard? = null,
    val refreshing: Boolean = false,
    val message: String? = null
)

class HealthViewModel(
    private val repository: DailyCutRepository,
    selectedDate: StateFlow<LocalDate>
) : ViewModel() {
    val internalBurn = selectedDate.flatMapLatest(repository::observeInternalBurn)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val refreshing = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)
    val uiState: StateFlow<HealthUiState> = combine(
        selectedDate.flatMapLatest(repository::observeHealthDashboard), refreshing, message
    ) { dashboard, busy, note -> HealthUiState(dashboard, busy, note) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HealthUiState())

    fun setTargetWeight(displayValue: Double?) {
        val profile = uiState.value.dashboard?.profile ?: return
        val kilograms = displayValue?.let(profile.weightUnit::toKg)
        viewModelScope.launch {
            runCatching { repository.updateHealthProfile(profile.copy(targetWeightKg = kilograms)) }
                .onFailure { message.value = it.message ?: "Could not save target weight." }
        }
    }

    val weightProfile by lazy {
        repository.observeHealthProfile().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    }

    suspend fun weightContext(date: LocalDate, at: Long, entryId: String? = null) =
        repository.weightContext(date, at, entryId)

    suspend fun saveManualWeight(date: LocalDate, time: java.time.LocalTime, kg: Double, note: WeighInNote?) {
        repository.addManualWeight(date, time, kg, note)
    }

    fun deleteManualWeight(entryId: String) {
        viewModelScope.launch {
            repository.deleteManualWeight(entryId)
            message.value = "Manual weight removed."
        }
    }

    fun refreshHistory() {
        if (refreshing.value) return
        refreshing.value = true
        viewModelScope.launch {
            try {
                repository.refreshRecentHealth()
                    .onSuccess { message.value = "Last 28 days of Health Connect data refreshed." }
                    .onFailure { message.value = "History refresh failed: ${it.message ?: "unknown error"}" }
            } finally {
                refreshing.value = false
            }
        }
    }

    fun clearMessage() { message.value = null }
}

class AppViewModelFactory(
    private val repository: DailyCutRepository,
    private val selectedDate: StateFlow<LocalDate>? = null,
    private val ocr: NutritionLabelOcr? = null,
    private val preprocessor: NutritionImagePreprocessor? = null
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
        modelClass.isAssignableFrom(ReportDateViewModel::class.java) -> ReportDateViewModel() as T
        modelClass.isAssignableFrom(TodayViewModel::class.java) -> TodayViewModel(repository, requireNotNull(selectedDate)) as T
        modelClass.isAssignableFrom(FoodsViewModel::class.java) -> FoodsViewModel(repository, requireNotNull(selectedDate)) as T
        modelClass.isAssignableFrom(HealthViewModel::class.java) -> HealthViewModel(repository, requireNotNull(selectedDate)) as T
        modelClass.isAssignableFrom(SettingsViewModel::class.java) -> SettingsViewModel(repository) as T
        modelClass.isAssignableFrom(PlannerSettingsViewModel::class.java) -> PlannerSettingsViewModel(repository) as T
        modelClass.isAssignableFrom(OcrViewModel::class.java) -> OcrViewModel(requireNotNull(ocr), requireNotNull(preprocessor)) as T
        else -> error("Unknown ViewModel: ${modelClass.name}")
    }
}

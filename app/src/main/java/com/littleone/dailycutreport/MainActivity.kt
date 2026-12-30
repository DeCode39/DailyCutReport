package com.littleone.dailycutreport

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider

const val EXTRA_OPEN_SCANNER = "com.littleone.dailycutreport.OPEN_SCANNER"

class MainActivity : ComponentActivity() {
    private val scannerLaunchRequests = mutableStateOf(0)
    private val reminders get() = (application as DailyCutApplication).container.reminders
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applySystemBars()
        if (intent?.getBooleanExtra(EXTRA_OPEN_SCANNER, false) == true) {
            reminders.externalReturn()
            scannerLaunchRequests.value += 1
        }
        val container = (application as DailyCutApplication).container
        val repository = container.repository
        val dateViewModel = ViewModelProvider(this, AppViewModelFactory(repository, ocr = container.nutritionLabelOcr))[ReportDateViewModel::class.java]
        val screenFactory = AppViewModelFactory(
            repository = repository,
            selectedDate = dateViewModel.selectedDate,
            ocr = container.nutritionLabelOcr,
            preprocessor = container.nutritionImagePreprocessor
        )
        val todayViewModel = ViewModelProvider(this, screenFactory)[TodayViewModel::class.java]
        val foodsViewModel = ViewModelProvider(this, screenFactory)[FoodsViewModel::class.java]
        val healthViewModel = ViewModelProvider(this, screenFactory)[HealthViewModel::class.java]
        val settingsViewModel = ViewModelProvider(this, screenFactory)[SettingsViewModel::class.java]
        val plannerSettingsViewModel = ViewModelProvider(this, screenFactory)[PlannerSettingsViewModel::class.java]
        val ocrViewModel = ViewModelProvider(this, screenFactory)[OcrViewModel::class.java]
        setContent {
            DailyCutApp(
                dateViewModel, todayViewModel, foodsViewModel, healthViewModel,
                settingsViewModel, plannerSettingsViewModel, ocrViewModel, scannerLaunchRequests, reminders
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_SCANNER, false)) {
            reminders.externalReturn()
            scannerLaunchRequests.value += 1
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        reminders.onResume()
    }

    @Deprecated("Delegates all activity results to ComponentActivity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        reminders.externalReturn()
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        reminders.onInteraction()
    }

    private fun applySystemBars() {
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        WindowCompat.setDecorFitsSystemWindows(window, true)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }
}

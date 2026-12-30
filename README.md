# Daily Cut Report 0.19.2

## New in 0.19.2 — Weigh-in reminders and context

- Android prompts in-app on the second opening two local calendar days after the last manual or imported weight (or two days after first use if there is no weight). If overdue, the first normal opening is enough. Choose **Next opening** or **Tomorrow**, or disable **Weigh-in reminders** under Settings → Goals & budget. No system notification, background alarm or new permission.
- A change of at least 5% from the median of up to seven recent daily medians in 28 days asks for confirmation. This is a typo check, not an automatic correction. The measurement can still be saved.
- **View log context** shows approximate timing, calories logged earlier in the day, carbs and sodium over the preceding 24 hours, and available previous-day activity. Backdated food logs with mismatched dates are excluded. An optional bowel-movement count since the previous measurement distinguishes zero from untracked. No new inputs affect the burn or goal algorithms.
- The opt-in [28-day sample](docs/activity-sample.md) can show which apps supplied activity data, by dataset and last observed date. Recollect to add this information to an older sample.
- Version code **45**. No schema migration: Room **10**, backup **8**, browser storage **dcr_v9**. Backups optionally include `weightRemindersEnabled` and manual `weightEntries[].weighIn` (`sinceEpochMs`, `bowelMovements`). Visit counts, snoozes and derived context are not exported. Counts aren't written to Health Connect.

## Previous: 0.19.1 — Activity sample and photo review

- Settings → **Health Connect** → **Collect 28-day sample** reads the last 28 **completed** local dates on demand. Grant optional recorded intensity before collecting if available. Check coverage, then use **Backup & restore → Export full backup**. The encrypted file includes the latest sample; daily and weekly clipboard reports do not. No calorie estimate, planner, or goal uses the sample.
- [Activity sample format and calibration notes](docs/activity-sample.md) distinguish moderate/vigorous records from step cadence and five-minute movement summaries. No heart rate, GPS, routes or raw activity streams are saved. Removing a sample affects only this local copy and future exports.
- Review all eight nutrient fields next to a zoomable label photo, even if recognition missed fields or failed. Switch between photos, the prepared crop and the original. Corrections stay with the selected basis. Source rows and conversions are available before confirmation.
- Toggle favorites directly from Foods, including search results. Expiring one-time meals still require conversion to a permanent food first.
- Version code **44**. Room **10**, backup **8** (optional versioned activity sample), browser storage **dcr_v9**. No extra required permissions. The optional Health Connect intensity permission is separate from ordinary activity access.

## Previous: 0.19.0 — Editable nutrition review

- Correct values in the existing OCR review rows. Edits are local to the selected column; empty fields preserve existing values and zero is explicit. Source text stays visible. Only **Use selected values** transfers corrections to the product draft.
- Support reversed column order, grouped thousands and compact per-100-g headers. Bounds such as `<0.5 g` require review. Show scaling to the configured serving amount; never infer density. Warn before saving nutrition changes that affect linked entries.
- Catalog rows show the purchase quantity, calories and price. The cart previews remaining calories, protein and budget for its destination date. Unknown costs are not assumed free.
- Follow today across midnight while retaining historical selections and cart dates. Do not calculate a deficit from active calories alone or missing intake. Show the available Health Connect fallback nutrients consistently when no local food has been logged.
- Reuse OCR clients across crop variants, reuse unchanged crops within a review session, batch internal burn history reads, and filter ordinary catalog searches in Room. No additional permissions, schema changes or downloads. Version code **43**.

## Previous: 0.18.0 — Daily Ledger

- Android's four tabs share a black-and-yellow ledger layout. Today prioritizes balance, targets and the food log; Foods has compact catalog rows; Health leads with weight and trends; Settings groups planning and data controls. Primary actions have a dedicated row clear of the log.
- Version code **42**. Upgrade in place from the previous public build; no new permissions, database migration, or encrypted backup format change.

- On foreground entry, refresh today's forecast after checking yesterday. A successful history import covering yesterday satisfies the check; if total burn is not available, retry on later opens. Manual refresh still covers the last 28 calendar days. A provider read without weight or nutrition access no longer replaces the corresponding cached data with an empty dataset.
- Hold Copy on Today for compact weekly JSON. **Save weekly JSON** writes the same prepared document through the system picker, including when clipboard copy fails. It is plain-text health data, not an encrypted backup. The selected end date is inclusive; an incomplete current day is not a completed calendar week.
- Report reads share a database transaction. The week lists dates missing burn or intake; each day distinguishes local log totals from effective intake (including Health Connect fallback). Newly imported missing activity measurements are null in the report. Older snapshots cannot reliably distinguish provider-missing measurements from measured zeros until refreshed.

Daily Cut Report is a strictly offline Android fitness and nutrition journal. It combines Health Connect activity data with a local food catalog and daily food log, calculates daily energy balance, and exports a structured clipboard report.

## Previous: 0.17.3

- Manual refresh on Today, Health, and Settings re-imports **today plus the previous 27 calendar days**, anchored to today even when viewing an older date. Every press bypasses the daily history throttle, picking up delayed Health Connect corrections.
- Completed-day burn caches are refreshed transactionally with imported totals. Today's live forecast runs last, using the corrected history. Concurrent manual/foreground imports and daily refreshes are serialized.
- Permission failures, incomplete imports, and cancellations do not replace history with partial results. If today's final read fails after history succeeds, the prior today values remain intact and the UI reports the partial failure; retry stays available.
- Automatic foreground refresh stays lightweight; the existing once-daily/permission bootstrap still imports up to 30 days. No new permissions or background work.
- Version code **41**. Room **10**, encrypted backup **8**, product JSON **2**, daily report JSON **3**, weekly envelope **1**, and browser storage **dcr_v9** remain unchanged. FoodVision is excluded.

## Previous: 0.17.2

- Tap Today's Copy action for the selected day; hold it for the seven calendar days ending on that date (inclusive). Accessibility exposes a separate long-click action. The tablet preview also supports Shift+Enter.
- Weekly clipboard JSON uses a version-1 envelope (`period`, `startDate`, `endDate`, `days`) containing seven date-ordered schema-3 daily reports. Empty days remain included and missing burn stays unavailable. Daily goals, grouped foods, spending, and both burn sources use that day's saved local data; export does not refresh Health Connect.
- Clipboard contents remain marked sensitive on supported Android versions. Export runs off the UI thread, prevents overlapping requests, and never copies a partial week after a failed read.
- Version code **40**; no database, backup, product JSON, daily report JSON, or browser-storage migration.

## Previous: 0.17.1

- Meal/day copying explicitly offers **Copy to today** or **Choose date**, independently of the date being viewed. Existing cart conflicts require a keep/replace/cancel decision.
- The pinned cart header has an editable destination date and a date-specific **Log to…** action. Date changes preserve quantities, label, checkout total, and budget exclusion.
- Copy review identifies deleted/detached foods and incompatible units; old actual-paid totals are not copied.
- Checkout freezes cart changes and prevents double taps. Food logs and clearing the recoverable cart commit in one Room transaction, preventing replay after process death. Finite Undo deletes only unchanged checkout rows and restores the cart transactionally.
- Invalid paired quantities cannot submit; incompatible unit changes never infer density. Cart restoration waits before applying incoming additions.
- Macro threshold alerts use the committed destination day's goals, even when a historical date remains open on screen.
- Browser logs and recoverable cart now save in one `dcr_v9` document (legacy `dcr_cart_v1` is still read). Pending carts remain excluded from backups.

Room schema **10**, encrypted backup schema **8**, product JSON **2**, and report JSON **3** remain unchanged. FoodVision development is excluded.

## New in 0.17.0

- Foods and Food database searches have a clear action without losing keyboard focus. The cart offers **Use last amount**, removal **Undo**, and Today can copy yesterday or a grouped order into the cart for review. Copies use current catalog nutrition and never reuse actual-paid checkout totals.
- Settings → **Food database** retains planner preferences and adds Edit, Delete, and a possible-nutrition-issues filter. Deletion shows linked entry/date counts, detaches historical snapshots without changing nutrition or costs, and removes a pending cart item only after confirmation. Bundled foods stay deleted across restarts and new backups.
- Only meaningful **new-product** drafts are recoverable. Existing edits close directly when unchanged, and request Discard/Keep editing when changed; barcode/OCR child routes preserve the active editor.
- Strict locale-aware number entry accepts complete grouping (e.g. English/Taiwan `1,140 → 1140`) and rejects malformed separators. Editors use exact ungrouped values; display rounding never changes nutrition or costs. Product JSON requires actual JSON numbers, not formatted strings.
- Local deterministic nutrition checks reject invalid/negative/non-finite values and invalid measurement bases. Improbable label relationships show a review prompt with **Save anyway**; no corrections are guessed and no existing data is rewritten.
- Version code **38**. Room remains **10**, encrypted backup **8**, product JSON **2**, report JSON **3**, browser storage **dcr_v9**. Backup deletion markers are optional and old backups remain importable. Existing old backups cannot record catalog deletions made after they were created.
- Health Connect, burn forecasting, planner scoring, bundled OCR, barcode recognition, signing identity, and offline permissions remain unchanged.

## Previous: 0.16.0

- Add → **One-time meal** saves a temporary catalog entry for seven elapsed days. Expiry hides availability, never deletes products, carts, or historical logs. Turn the toggle off to keep permanently; the nutrition preview also offers **Duplicate as one-time meal** without changing the source's linked logs.
- Foods has a collapsible recent one-time-meals section. Temporary entries are excluded from favorites/recent permanent foods and planning.
- Health compares the existing Health Connect–based forecast with an independent local resting/activity model. **Planning still uses the existing forecast.** Body profile & goals stores one shared profile; saving the profile alone does not apply nutrition targets.
- Resting expenditure uses Mifflin–St Jeor. The internal engine uses local time-bounded steps/distance and six general-effort exercise types, not provider calorie totals. Overlapping sessions are partitioned and exercise intervals excluded from ordinary walking. Unsupported sessions remain explicitly omitted.
- Model assumptions: outside-session distance is walking (0.5 kcal/kg/km); steps fall back to 1,300/km; net exercise uses standard MET expenditure minus resting MET; background expenditure is an explicit 10% resting allowance. Remaining movement uses the median hourly rate from up to 28 completed internal estimates, or none without history. All comparisons are low-confidence estimates; ±25% is a sensitivity band, not a clinical confidence interval. See [model notes](docs/internal-burn-model.md).
- Room **10** adds nullable product expiry. Backup **8** preserves expiry and imports schemas 1–7. Internal calculation caches remain excluded and are cleared on restore. Report JSON **3** includes both sources with integer calorie presentation. Browser storage **dcr_v9** migrates older data and preserves the body profile.

## Previous: 0.15.0

- Food cards have an eye action: hold for a temporary nutrition preview, or tap to keep it open. Preview amounts use one purchase unit with g/ml conversions; Favorite is inside the preview. Tap-to-cart and hold-to-edit remain unchanged.
- Separate optional Health Connect **weight write** permission exports manual readings, with stable client IDs, increasing versions, serialized retries, and deletion reconciliation. Imported readings are not exported, and app-owned exports are excluded from import to prevent double counting.
- Settings → Goal assistant provides reviewed **weight loss with muscle retention** estimates. Apply once or opt into daily adaptation from recent daily-median weight and completed-day burn. Individual targets can be locked; manual target edits lock those fields. Sodium and total-sugar limits stay user-controlled. Deficit mode still uses the live forecast for its calorie allowance.
- An effective-date target ledger preserves historical targets after changes. Dates preceding this feature use the goals that were configured when the ledger began; older per-date settings cannot be reconstructed. Stop adaptation or restore the previous targets in the assistant.
- Room remains schema 9. Backup schema 7 additionally preserves assistant configuration and the target ledger, while accepting schemas 1–6. Internal Health Connect sync markers remain excluded. The tablet preview preserves this configuration during backup round trips and uses historical targets; assistant configuration and Health Connect permissions are Android-only in this pass.

The assistant is an optional adult wellness estimate, not a clinical diet. Its defaults use [Mifflin–St Jeor](https://pubmed.ncbi.nlm.nih.gov/2305711/) for fallback energy, [the 2015 protein/weight-management review](https://pubmed.ncbi.nlm.nih.gov/25926512/) for the 1.6 g/kg protein starting point, and [WHO healthy-diet guidance](https://www.who.int/news-room/fact-sheets/detail/healthy-diet) for fiber/fat context. WHO free-sugar guidance is not applied to total-sugar labels. The eligibility checks and allocation choices are conservative app heuristics, not guarantees of safety or muscle retention. No source is fetched by the app: all calculations and Health Connect operations are local.

The signed arm64 and universal APKs are distributed through GitHub prereleases. Back up before upgrading; schema-8 backups require 0.16.0 or newer. Existing backup schemas 1–7 remain importable.

## Features

- Material 3 Jetpack Compose UI with Today, Foods, Health, and Settings destinations.
- Shared historical date navigation with a calendar capped at today.
- One process-level Health Connect refresh on app foreground, plus a serialized 30-day bootstrap after installation, upgrade, or newly granted optional permissions; rotation does not refresh again.
- A deficit-focused Health dashboard with optional Health Connect weight import, multiple timestamped daily readings, quick floating manual-weight entry, labeled deficit/weight trend plots, robust 28-day weight-change ranges, and capped walking guidance derived from personal sessions or body weight.
- A floating Scan action on Today and the home-screen widget; both feed the same persistent cart used by Foods, while Foods uses its floating Add action for a full-screen product editor.
- Custom fixed-calorie or dynamic-deficit goals, editable macro targets, one ISO currency, and a daily food budget. Deficit mode requires only the desired deficit and derives its allowance from recorded burn plus a robust 28-day remaining-burn forecast.
- The idle Foods catalog shows up to five recently used favorites followed by five recently logged products that do not duplicate them; typing in search queries the complete catalog.
- Optional catalog pricing by minimum purchase unit, historical cost snapshots, and per-entry actual-paid totals for discounts and free items.
- A deterministic offline remaining-day planner that ranks up to three strict purchase-unit suggestions. Already-logged fixed items count toward their requirement, and pre-existing target violations produce one baseline-aware balanced recovery option instead of a minimums-at-any-cost fallback.
- A dedicated searchable Food database settings page controls inclusion, food/drink classification, fixed status, and one-to-six required purchase units per product alongside safe catalog edit/delete actions. Fixed items are exempt from category caps, so two additional non-fixed drink units remain available.
- Catalog cards use left-side line-art Add/Edit controls, tap-to-cart, and hold-to-edit. Every catalog add defaults to one complete purchase unit while keeping quantities editable.
- Per-log price exclusion keeps the recorded paid/estimated amount visible while omitting it from daily budget and planner calculations.
- Every catalog or barcode addition enters one persistent, date-locked cart. Duplicate products merge, date conflicts require an explicit choice, press-and-hold quantity controls accelerate from one to ten purchase units, and checkout atomically logs several products with one final paid total. A one-item checkout remains an ordinary entry.
- Bulk orders appear as one expandable Today card with aggregate nutrition and checkout cost. Individual rows or the complete order can be deleted and restored transactionally.
- Stored goal and currency values are sanitized on startup, and zero targets render safely.
- Serialized, retryable Health Connect nutrition upserts after local food-log add/edit/delete, controlled by a separate optional write permission and surfaced in Settings.
- In-app macro threshold snackbars when a food-log change crosses a daily target.
- Dark yellow-on-black Material 3 color scheme.
- Responsive Today home-screen widget showing local balance, intake, protein, spending, and a direct Scan action.
- On-device CameraX + bundled ML Kit barcode recognition, with an optional per-session Multi-scan queue for ordinary logging or the Bulk Cart.
- Guided crop/rotation and on-device English, Chinese, and Japanese nutrition-label OCR from up to three camera or gallery images, with local quality warnings, image variants, source-row review, and explicit conflict selection.
- Unsaved product drafts survive the complete OCR workflow; OCR only replaces explicitly accepted nutrient fields and never discards identity, pricing, extras, or planner settings.
- Manual product creation accepts a validated versioned JSON document for fast AI-assisted photo estimates; Settings provides a copyable schema.
- Locale-aware numeric presentation rounds to at most two decimal places and removes floating-point display noise without rewriting active editor text.
- Room product catalog with linked-log nutrient corrections: editing a saved source updates its linked nutrition history while preserving quantity, time, and paid cost.
- Optional product barcodes and 17 additive preloaded foods that never overwrite user edits.
- Password-encrypted full backups compatible with the tablet preview.
- Legacy manual overrides are cleared during initialization and every restore; report values now come from Health Connect and local food logs.
- Missing burn data is shown as unavailable, never as a calorie surplus.
- Deleted food entries can be restored from one-shot, finite-duration snackbar Undo actions; newer messages replace stale ones instead of queueing.
- Today provides a forced last-28-days Health Connect refresh and a privacy-marked clipboard action: tap for the selected day's JSON, hold for seven days ending on that date. Reports are versioned and barcode-free.
- Forms use keyboard Next/Done/Search actions with focus-aware scrolling. Unfinished new-product drafts can be resumed after process death, and the shared cart keeps its checkout action pinned above the scrollable contents.
- Browser-based tablet preview with matching manual workflows and versioned localStorage.

## Offline contract

The final APK must not request either of these permissions:

```text
android.permission.INTERNET
android.permission.ACCESS_NETWORK_STATE
```

ML Kit dependencies declare them transitively, so the app manifest explicitly removes them during manifest merging. The `verifyOfflineDebugApk` and `verifyOfflineReleaseApk` Gradle tasks inspect assembled APKs and fail if either permission returns. There is no cloud sync, remote telemetry, background network work, or Android cloud backup. OCR language models are bundled in the APK.

OCR remains an assistive workflow with manual correction. Captured images and recognized text are transient and discarded after use or cancellation.

Future quality-of-life candidates include sending a planner result directly into the bulk cart, reusable meals, receipt capture, and richer Health Connect diagnostics.

## Build and verify

Use Java 17, Android platform 36, and Android build tools 35:

```bash
gradle --no-daemon testDebugUnitTest lintDebug verifyOfflineDebugApk
node --test tablet-preview/model.test.js
```

From WSL, use the permanent Linux toolchain wrapper:

```bash
cd /mnt/d/Apps/DailyCutReport
/mnt/d/Apps/android-gradle-linux.sh testDebugUnitTest lintDebug verifyOfflineDebugApk assembleDebug
```

The wrapper uses `/mnt/d/Apps/AndroidLinuxToolchain` for Java 17, Linux build-tools 35, and the shared Gradle cache.

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`, uses the existing stable debug signing identity, and installs as `com.littleone.dailycutreport.debug` so it can coexist with a release build.

For synthetic screenshot tests on a shared device, build both APKs with `-PdcrIsolatedTests=true assembleDebug assembleDebugAndroidTest`. This uses the separate `.qa` app and `.qa.test` runner, without replacing the normal debug app. Use a clean test install with no Health Connect access. In that package, `captureReleaseMedia=true` writes app-only captures under the QA app’s external `files/release-media` rather than the photo gallery.

Release builds use R8 and resource shrinking. Signing values are supplied only through `DCR_RELEASE_*` environment variables. Build the universal APK normally, or the smaller modern-phone build with:

```bash
/mnt/d/Apps/android-gradle-linux.sh verifyOfflineReleaseApk -PdcrAbi=arm64-v8a
```

GitHub tagged prereleases publish signed arm64 and universal APKs with SHA-256 checksums. The release key lives outside the repository and is mirrored only in encrypted GitHub Actions secrets.

### 0.8.5 signing transition

Public 0.8.5 APKs used the old debug certificate, so Android cannot install a privately signed release over them. Export a `.dcrbackup` in 0.8.5, uninstall it, install the current release, then restore the backup. This is a one-time transition; future release-signed versions upgrade normally.

## Data upgrades

Database version 10 adds nullable temporary-meal expiry without deleting history. Version 9 added flexible serving, gram, and milliliter quantity metadata while preserving how historical entries were logged. Version 8 added configurable fixed purchase-unit amounts and defaults existing fixed products to one unit. Version 7 added product favorites. Version 6 added the health profile, manual/imported weight entries, and privacy-limited walking-session summaries; multiple readings per day use the existing timestamped entries. Version 5 added optional one-time bulk-log grouping fields. Existing products, reports, extras, and food logs survive; old logs intentionally retain unknown cost. Legacy `daily_reports` SharedPreferences remain as rollback data.

The bundled catalog is imported transactionally and additively. A product with the same stable ID is never overwritten. Products may be logged by servings, grams, or milliliters when their measurement basis is configured; historical logs retain the unit actually entered. Backup schema 8 adds temporary-meal expiry and includes goal-assistant configuration and target history alongside quantity metadata, fixed purchase-unit amounts, favorites, and every health entry, while accepting schemas 1–7. Full `.dcrbackup` files use PBKDF2-HMAC-SHA256 and AES-256-GCM; passwords are never stored and cannot be recovered. The browser preview stores equivalent state in `dcr_v9`.

Catalog schema 3 uses a stable ID, an optional physical barcode, and optional quantity-basis fields:

```json
{
  "schemaVersion": 3,
  "products": [{
    "id": "CUSTOM-STABLE-ID",
    "barcode": null,
    "name": "Food name",
    "brand": "Brand",
    "servingLabel": "1 serving",
    "quantityMode": "SERVING_AND_WEIGHT",
    "measurePerServing": 40,
    "preferredLogUnit": "GRAMS",
    "calories": 0,
    "proteinG": 0,
    "sodiumMg": 0,
    "carbsG": 0,
    "fatG": 0,
    "sugarG": 0,
    "fiberG": 0,
    "saturatedFatG": 0,
    "notes": "",
    "extras": []
  }]
}
```

## Main components

- `AppShell.kt`: Compose navigation, shared workflow host, and app-level snackbars.
- `DailyCutApp.kt`: Today, Foods, Health, Settings, OCR, and shared dialog components.
- `FoodsComponents.kt`: product catalog, persistent Bulk Cart sheet, search editor, and planner-result UI.
- `ViewModels.kt`: shared date and screen state.
- `DailyCutRepository.kt`: application data boundary.
- `NutritionDatabase.kt`: Room schema, DAO, grouped mutations, and v1→v2→v3→v4→v5→v6→v7→v8→v9 migrations.
- `HealthAnalytics.kt`: robust deficit, weight projection, and walking-estimate calculations.
- `BarcodeScanner.kt`: lifecycle-safe on-device scanner.
- `NutritionImagePreprocessor.kt`, `NutritionLabelOcr.kt`, and `NutritionLabelParser.kt`: guided local image preparation, bundled multilingual OCR, deterministic nutrient extraction, and review candidates.
- `AppBackupManager.kt`: authenticated cross-platform backup format.
- `DailyReportJson.kt`: stable, rounded, barcode-free clipboard report serialization.
- `NutritionSyncCoordinator.kt`: serialized, versioned Health Connect nutrition synchronization and retries.
- `OfflineMealPlanner.kt`: bounded deterministic nutrition-and-budget recommendation search.

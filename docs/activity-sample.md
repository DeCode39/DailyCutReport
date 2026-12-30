# Activity sample v1

In **Settings → Health Connect**, grant activity access and, if offered, **Allow recorded intensity**. Refresh history if your ordinary report or weight history is stale. Choose **Collect 28-day sample**. Check the coverage, then use **Settings → Backup & restore → Export full backup**. This is a private file containing your other app data too. Do not attach it to a public issue.

The sample is opt-in, never collected by automatic refresh, and independent of the displayed date. Only the newest sample is stored. Recollect after a provider sync or a permission change. A failed core read or a completely empty window does not replace the saved sample. Optional sources can be missing independently. Restore replaces the sample with the one in the file, or clears it for older backups.

## Encrypted backup

Schema 8 gains an optional `activitySample` object. Its `version` is 1. `collectedAt` is Unix milliseconds, `zone` is the collection time zone, and `days` is ordered oldest first, ending yesterday. Local boundaries account for clock changes. The three status fields `intensityStatus`, `cadenceStatus` and `stepWindowsStatus` distinguish RECORDED, NO_RECORDS, NOT_GRANTED, UNSUPPORTED and READ_FAILED. Null means missing, never zero.

| Day key | Meaning |
| --- | --- |
| date, daySeconds | Local calendar date and actual day length |
| steps, distanceKm | Health Connect daily aggregates |
| providerActiveKcal, providerTotalKcal | Provider comparison values, not independent measurements of true energy expenditure |
| exercise | Session duration union, overlap between different types, and union per [AndroidX exercise type code](https://developer.android.com/reference/kotlin/androidx/health/connect/client/records/ExerciseSessionRecord) (all milliseconds). Do not sum overlapping types. |
| intensity | Recorded moderateMs, vigorousMs and conflictingMs. Cross-midnight intervals are clipped. Duplicates only count once. Time marked both moderate and vigorous counts only as conflicting. No intensity records that day means null. |
| cadence | Sample count and arithmetic mean/peak of recorded steps per minute, not a time-weighted average or intensity classification |
| stepWindows | Number of reported five-minute windows, windows with positive steps, and largest five-minute count. A moving window does not imply five continuous minutes of activity. |
| sources (optional) | Distinct app package names per day for `dailyTotals`, `steps` (five-minute windows), `exercise`, `intensity` and `cadence`. Missing means unknown. Daily totals are a combined query, not attribution of each metric. |

Supported devices may offer [recorded intensity](https://developer.android.com/reference/android/health/connect/datatypes/ActivityIntensityRecord) but the tracking app must actually supply it. No intensity is invented from exercise type, steps, or cadence. There is no extended-history or background access. Raw streams, session titles, record and device IDs, coordinates and photos are not part of the sample.

Starting in 0.19.2, use **Show source apps** to compare contribution days and last seen dates. For example, step windows may continue after exercise sessions stop. A missing package name alone does not prove a permission, device or provider change. Recollect to include these optional diagnostics in an older sample. Treat package names as private when sharing a backup.

## Preparing calibration

Join dates to local intake and weight entries in the same backup. Check coverage and time-zone alignment first. Mark incomplete food logs, missing weight days and missing activity separately. Use multi-day weight trends rather than daily scale changes, compare against held-out weeks, and check whether cadence or intensity adds information beyond steps and distance. Exercise, steps and intensity overlap: do not simply add their calorie estimates. Keep provider calories for comparison only. One short sample is for evaluating data availability, not validating a personal formula.

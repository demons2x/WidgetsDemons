# Changelog — Audit Mission

## Baseline (`docs/audit/02_baseline_sha256.txt`)
- Container không có `.git`; snapshot SHA-256 được ghi lại trước khi áp dụng các bản sửa P3–P13 (sau thay đổi P1 trên `.github/workflows/build-apk.yml`).

## P1 — CI Publish Gate
- **File:** `.github/workflows/build-apk.yml`
  - Thêm `workflow_dispatch.inputs.publish` (`boolean`, `default: false`).
  - Siết bước `Verify APK signature and reject leaked certificate`: từ chối cert lộ `7C:48...F9:34` **và** bắt buộc khớp cert release `DA:E8...37:B7`.
  - Gắn điều kiện `if: github.event_name == 'workflow_dispatch' && inputs.publish == true` cho bước `Publish GitHub Release with APK`.
  - Giữ nguyên cấu hình ký, `Report failed tests`, và dọn keystore.

## P13 — Verified Fixes & Safe Cleanup
- **F-003 (HIGH) — Remove UV UI display:**
  - `app/src/main/java/com/example/widget/LiquidGlassEffects.kt`: removed `uvText` from `drawWeatherSecondaryMetricsRow` (all 12 widgets).
  - `app/src/main/java/com/example/ui/screens/WeatherScreens.kt`: removed `"Chỉ số UV"` tile (made `SunTimesTile` full-width) and removed UV label from `DailyForecastCard`.
  - `app/src/main/java/com/example/weather/WeatherFusionEngine.kt`: removed `"UV: $uvProviderLabel"` from `sourceSummary`.
  - `app/src/main/java/com/example/widget/PanelPillNativeTelemetry.kt`: removed `uvKey` from `buildWeatherImageKey`.
  - `app/src/main/java/com/example/graphics/ConditionalRenderingEngine.kt`: removed `uvIndex` from `windUvKey`.
- **F-004 (LOW) — Cleanup obsolete workflow:**
  - Deleted `.github/workflows/unpack-kit.yml`.
- **F-005 (HIGH) — Timeout alignment & `CancellationException`:**
  - `WeatherApiComClient.kt`, `OpenMeteoWeatherService.kt`, `WeatherApiService.kt`: OkHttp `connectTimeout=6s`, `readTimeout=6s`.
  - `WeatherFusionEngine.kt`: `MET_NORWAY_TIMEOUT_MS=7_500L`, `OPEN_METEO_TIMEOUT_MS=7_500L`, `WEATHER_API_TIMEOUT_MS=8_000L`.
  - `WidgetUpdateScheduler.kt`: `NETWORK_FETCH_TIMEOUT_MS=12_000L`.
  - `ComboHudWidgetHost.kt`: `withTimeoutOrNull(12_000L)`.
  - `WeatherApiComClient.kt` & `AppUpdateChecker.kt`: rethrow `kotlinx.coroutines.CancellationException`.
- **F-006 (MEDIUM) — Remove fabricated MET Norway PoP:**
  - `app/src/main/java/com/example/data/WeatherApiService.kt`: set `precipitationProbPercent = 0` and `precipitationProbMax = 0`.
- **F-007 (MEDIUM) — Clamp Storage tile text sizes:**
  - `app/src/main/java/com/example/widget/PanelPillNativeTelemetry.kt`: passed `clampedValSp`, `clampedTitleSp`, `clampedSpecSp` to Storage tile.
- **F-008 (MEDIUM) — Remove fabricated default telemetry:**
  - `app/src/main/java/com/example/model/HudModels.kt`: zeroed defaults, `ramHistory = emptyList()`, `*Available = false`.
  - `app/src/main/java/com/example/data/HudPreferencesRepository.kt`: `ramHistory = emptyList()`.
- **F-009 (MEDIUM) — CI hardening:**
  - `.github/workflows/build-apk.yml`: removed trailing `|| true` from SDK install, computed `VERSION_CODE=$((2 + github.run_number))`, added APK SHA-256 + `aapt2 dump badging` + signature scheme output + `dexdump` R8 check (`WorkDatabase_Impl`, `ConstraintTrackingWorker`), replaced `gh release delete` with fail-safe check if tag exists.
- **F-011 / F-012 / F-014 / F-017 (LOW):**
  - `app/src/main/java/com/example/data/AppUpdateChecker.kt`: added `clearStaleUpdateCache(context)`.
  - `app/src/main/java/com/example/data/HudPreferencesRepository.kt`: added `ReplaceFileCorruptionHandler { emptyPreferences() }` to `hudDataStore`.
  - `app/src/main/java/com/example/weather/WeatherFusionEngine.kt`: validated WeatherAPI bundle via `WeatherQualityValidator.validateBundle` before calling `WeatherApiKeyStore.updateStatus(VALID)`.
  - `app/src/main/java/com/example/graphics/PreRenderedAssetEngine.kt`: removed pre-delete before `tmpFile.renameTo(targetFile)` to preserve POSIX atomicity.

## P15 — Regression Verification
- Added `app/src/test/java/com/example/MasterAuditRegressionTest.kt` (7 tests).
- Updated `app/src/test/java/com/example/WeatherApiComFusionTest.kt` line 393 to assert `sourceSummary` omits `"UV"` while preserving internal `uvIndex`/`uvSource` checks.
- Executed `./gradlew :app:testDebugUnitTest --rerun-tasks --no-daemon --no-configuration-cache`: **154/154 passed, 0 failures, 0 errors, 0 skipped (49.87s)**.


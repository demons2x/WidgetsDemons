# P12 — Phân loại & Kế hoạch Sửa lỗi (Triage & Fix Plan)

## 1. Các lỗi sẽ sửa ngay trong P13 (An toàn, có bằng chứng rõ ràng)

### Mức `HIGH`
1. **F-003 — Gỡ toàn bộ hiển thị UV khỏi UI**
   - `LiquidGlassEffects.kt`: bỏ phần vẽ `UV X` / `UV --` trong `drawWeatherSecondaryMetricsRow(...)` (tự động áp dụng cho **cả 12 widget**).
   - `WeatherScreens.kt`: xóa `WeatherDetailTile("Chỉ số UV")`, để `SunTimesTile` chiếm gọn toàn hàng; bỏ `"UV ... • "` trong `DailyForecastCard`.
   - `WeatherFusionEngine.kt`: bỏ `summaryParts.add("UV: $uvProviderLabel")`.
   - `PanelPillNativeTelemetry.kt` & `ConditionalRenderingEngine.kt`: bỏ `uvIndex` khỏi `buildWeatherImageKey` và `windUvKey` để thay đổi UV không gây redraw thừa.
   - Giữ dữ liệu nội bộ `uvIndex` và helper `HudTelemetryMetrics.formatUvCategory` (tránh phá unit test hiện có).
2. **F-005 — Đồng bộ timeout thời tiết & không nuốt `CancellationException`**
   - OkHttp `connectTimeout = 6s`, `readTimeout = 6s` ở cả 3 client (`WeatherApiService`, `WeatherApiComClient`, `OpenMeteoWeatherService`).
   - `WeatherFusionEngine`: `MET_NORWAY_TIMEOUT_MS = 7_500L`, `OPEN_METEO_TIMEOUT_MS = 7_500L`, `WEATHER_API_TIMEOUT_MS = 8_000L` (lớn hơn timeout OkHttp để tránh hủy sớm trước khi OkHttp báo lỗi chuẩn).
   - `WidgetUpdateScheduler.NETWORK_FETCH_TIMEOUT_MS = 12_000L`, `ComboHudWidgetHost` `withTimeoutOrNull(12_000L)`.
   - Rethrow `CancellationException` trong `WeatherApiComClient.kt` và `AppUpdateChecker.kt`.

### Mức `MEDIUM`
3. **F-006 — Ngừng bịa xác suất mưa cho MET Norway**
   - `WeatherApiService.kt:451,544`: đặt `precipitationProbPercent = 0` và `precipitationProbMax = 0` khi MET Norway `/compact` không trả trường xác suất mưa (giữ kiểu `Int` tương thích Moshi cache).
4. **F-007 — Sửa cỡ chữ Storage tile chưa clamp**
   - `PanelPillNativeTelemetry.kt:577-579`: đổi sang `clampedValSp`, `clampedTitleSp`, `clampedSpecSp`.
5. **F-008 — Xóa dữ liệu telemetry giả mặc định**
   - `HudModels.kt`: đặt `batteryPercent=0`, `batteryTempC=0f`, `ramUsedPercent=0`, `storageUsedPercent=0`, `ramHistory=emptyList()`, `*Available=false`.
   - `HudPreferencesRepository.kt`: đặt `ramHistory = emptyList()` cho `HudStoredSettings` và nhánh fallback khi `< 4` mẫu thật.
6. **F-009 — Hoàn thiện hardening CI `build-apk.yml`**
   - Sửa `VERSION_CODE` thành `$((2 + github.run_number))` khớp `app/build.gradle.kts`.
   - Thay `gh release delete` bằng fail-safe check nếu tag đã tồn tại.
   - Bỏ `|| true` cuối cùng ở bước cài SDK 36.1.
   - Thêm bước in SHA-256 của APK, kiểm tra `aapt2 dump badging`, verify signature scheme (v1/v2/v3), và kiểm tra class R8 (`WorkDatabase_Impl`, `ConstraintTrackingWorker`).

### Mức `LOW` & Dọn dẹp an toàn
7. **F-004 — Xóa `.github/workflows/unpack-kit.yml`** (`SAFE_TO_DELETE`, 0 tham chiếu).
8. **F-011 — Dọn cache APK cập nhật cũ** (`AppUpdateChecker.clearStaleUpdateCache(context)`).
9. **F-012 — Thêm `ReplaceFileCorruptionHandler`** cho `hudDataStore`.
10. **F-014 — Chỉ đánh dấu `WeatherApiKeyStore.VALID`** sau khi `WeatherQualityValidator.validateBundle` trả `Valid`.
11. **F-017 — Sửa `PreRenderedAssetEngine.writeBitmapAtomically`** bỏ `targetFile.delete()` trước `renameTo` để giữ tính atomic trên POSIX.

## 2. Phân loại dọn dẹp (P11 Inventory)
- **`REQUIRED`:** `gradle/wrapper/gradle-wrapper.jar` (khớp Gradle 9.3.1), `metadata.json`, `app/build.gradle.kts`, `signingConfigs`, `debug.keystore*`, `htc_wx_*`, `*_hg`, `bg_honor_glass_root_*`, `bg_widget_pill_shell_*`, `assets/weather_anim/` (dùng bởi `WeatherFxActivity` + `AnimScene`), `WidgetPerfLogger.kt`.
- **`USED`:** Toàn bộ 14 dependency Maven bên thứ ba trong `app/build.gradle.kts` (tất cả đều `allowed: true` qua `restricted_check`).
- **`REDUNDANT` (không xóa vì rủi ro/template):** `google-services` plugin (`WARN` vô hại, giữ để không phá cấu hình template), `HudTelemetryMetrics.formatUvCategory` (còn unit test).
- **`SAFE_TO_DELETE` (đã duyệt xóa trong P13):** `.github/workflows/unpack-kit.yml`.
- **`BLOCKED` / Cần chủ sở hữu duyệt (KHÔNG tự ý xóa/sửa):**
  - `public/assets/aistudio/` (201 file, `61M`) — không lọt vào APK; cần chủ sở hữu xác nhận trước khi xóa khỏi repo.
  - `.build-outputs/app-debug.apk` (`21M`, ký khóa cũ `7C:48...`) — cảnh báo không phân phối; chờ dọn theo quy trình repo.
  - Xóa các GitHub release cũ (`<= v2.0-b13`, `v2.0-b20`).
  - Xoay/tạo lại API key WeatherAPI.com nếu từng bị lộ.
  - Rewrite git history (`NO_GIT`).
  - Đổi `RECEIVER_EXPORTED` → `RECEIVER_NOT_EXPORTED` ở F-013 (chờ test trên Honor Magic 6 Pro thật).
  - Phát hành APK release (gate P18 `BLOCKED` do thiếu emulator, `.git`, release keystore).

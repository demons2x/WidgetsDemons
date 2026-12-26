# P19 — Báo cáo Bàn giao (Final Handover)

## 1. Tóm tắt kết quả tổng thể
- **Unit tests sau sửa (`./gradlew :app:testDebugUnitTest --rerun-tasks`):** **`PASS` — 154/154 tests, 0 failures, 0 errors, 0 skipped** (thời gian chạy test `49.87s`, gồm 7 guard test mới trong `MasterAuditRegressionTest`).
- **Build & ký phát hành (P16 / P18):** **`BLOCKED`** — container không có `.git`, không có Android Emulator/`adb`, và không giữ keystore release `DA:E8...37:B7`.
- **Kiểm chứng trên Honor Magic 6 Pro (`BVL-AN16`, MagicOS):** **`UNVERIFIED`** (pin, nhiệt độ, GPU, bo góc launcher, `RECEIVER_NOT_EXPORTED`).

## 2. Những lỗi đã sửa hoàn toàn (P13)
1. **F-003 (HIGH) — Gỡ toàn bộ chỉ số UV khỏi UI:** Đã xóa `UV` khỏi `LiquidGlassEffects.drawWeatherSecondaryMetricsRow` (áp dụng cả 12 widget), xóa ô `"Chỉ số UV"` và nhãn UV hàng ngày trong `WeatherScreens.kt`, bỏ `"UV: ..."` khỏi `WeatherFusionEngine.sourceSummary`, và bỏ `uvIndex` khỏi cache key (`PanelPillNativeTelemetry`, `ConditionalRenderingEngine`) để UV thay đổi không gây redraw thừa. Dữ liệu nội bộ `uvIndex` và `formatUvCategory` được giữ nguyên.
2. **F-005 (HIGH) — Đồng bộ timeout & `CancellationException`:** OkHttp `connectTimeout`/`readTimeout` đặt `6s/6s` cho cả 3 nguồn; timeout ngoài đặt `7_500ms` (MET Norway, Open-Meteo), `8_000ms` (WeatherAPI.com), `12_000ms` (`WidgetUpdateScheduler`, `ComboHudWidgetHost`). Rethrow `CancellationException` trong `WeatherApiComClient.kt` và `AppUpdateChecker.kt`.
3. **F-006 (MEDIUM) — Ngừng bịa xác suất mưa MET Norway:** Đặt `precipitationProbPercent = 0` và `precipitationProbMax = 0` trong `WeatherApiService.kt` thay vì tự suy diễn `10/35/40/65/70%`.
4. **F-007 (MEDIUM) — Cỡ chữ Storage tile:** Sửa `PanelPillNativeTelemetry.kt` dùng `clampedValSp`, `clampedTitleSp`, `clampedSpecSp` đồng bộ với 3 tile còn lại.
5. **F-008 (MEDIUM) — Xóa số liệu telemetry giả mặc định:** Đổi mặc định `HudTelemetryState` sang `0`/`0f`/`false`/`emptyList()` và `HudStoredSettings`/`settingsFlow` `ramHistory` sang `emptyList()`.
6. **F-009 (MEDIUM) — Hardening CI `.github/workflows/build-apk.yml`:** Bỏ `|| true` che lỗi cài SDK, tính `VERSION_CODE=$((2 + github.run_number))`, từ chối ghi đè release tag tồn tại, thêm log SHA-256 APK, `aapt2 dump badging`, kiểm tra signature scheme v1/v2/v3 và check R8 (`WorkDatabase_Impl`, `ConstraintTrackingWorker`).
7. **F-004 (LOW) — Xóa `.github/workflows/unpack-kit.yml`** (thừa, 0 tham chiếu).
8. **F-011 / F-012 / F-014 / F-017 (LOW):** Thêm `AppUpdateChecker.clearStaleUpdateCache`, thêm `ReplaceFileCorruptionHandler` cho `hudDataStore`, kiểm chứng `WeatherQualityValidator.validateBundle` trước khi đặt `WeatherApiKeyStore.VALID`, và bỏ `targetFile.delete()` trước `renameTo` để giữ tính atomic trên POSIX.

## 3. Báo cáo trung thực dữ liệu thời tiết, Nowcast & Việt Nam
- **3 nguồn thời tiết:** MET Norway (chính), WeatherAPI.com & Open-Meteo (phụ). Không còn bịa xác suất mưa cho MET Norway.
- **Nowcast / "mưa trong 15–60 phút":** Đã grep toàn bộ mã nguồn và tài nguyên — **0** tính năng hay chuỗi quảng cáo nowcast giả (chỉ có chu kỳ làm mới tự động `15 / 30 / 60 phút`).
- **Bảo mật khóa & log:** `WeatherApiKeyStore` dùng Android Keystore AES-256-GCM, loại khỏi backup, `WeatherApiComClient` tắt OkHttp disk cache; `Log.*` không in khóa hay tọa độ.
- **Dependencies (`restricted_check`):** 14/14 thư viện Maven bên thứ ba đang dùng đều **`allowed: true`**.
- **Lưu ý Google Play (`play-creator-track-policy`):** `AndroidManifest.xml` có `REQUEST_INSTALL_PACKAGES` cho tính năng tự cập nhật APK từ GitHub — giữ nguyên vì app phân phối trực tiếp ngoài Play Store (không hợp lệ nếu nộp Google Play Creator Program).

## 4. Mục còn chờ / cần chủ sở hữu duyệt (KHÔNG tự ý làm)
- `public/assets/aistudio/` (201 file, `61M`) — không lọt vào APK; cần duyệt trước khi xóa khỏi repo GitHub.
- `.build-outputs/app-debug.apk` (`21M`) — ký bằng **khóa cũ bị lộ** `7C:48...F9:34`; **tuyệt đối không gửi/cài cho người dùng**.
- Xóa các GitHub Release cũ (`<= v2.0-b13`, `v2.0-b20`) trên GitHub nếu muốn dọn lịch sử phát hành.
- Xoay/tạo lại API key WeatherAPI.com nếu từng nghi ngờ bị lộ.
- **F-013 (`UNVERIFIED`):** Chỉ cân nhắc đổi `RECEIVER_EXPORTED` → `RECEIVER_NOT_EXPORTED` ở `HudApplication`/`SystemMonitorEngine` sau khi thử thực tế trên Honor Magic 6 Pro.

## 5. Kết quả chi tiết 15 bộ test (JVM/Robolectric — `PASS`)
- `com.example.ExampleRobolectricTest`: 14/14 (`22.70s`)
- `com.example.ExampleUnitTest`: 27/27 (`0.14s`)
- `com.example.HonorGlassModeTest`: 11/11 (`4.35s`)
- `com.example.LightweightLiquidEngineTest`: 4/4 (`0.52s`)
- `com.example.MasterAuditRegressionTest`: 7/7 (`0.36s`) *(mới)*
- `com.example.PanelPillNativeTelemetryTest`: 12/12 (`7.46s`)
- `com.example.Phase2BTelemetryAndSignatureTest`: 7/7 (`0.43s`)
- `com.example.Phase3WidgetAuditTest`: 7/7 (`0.84s`)
- `com.example.Phase4WeatherCacheAndApiKeyTest`: 11/11 (`0.85s`)
- `com.example.Phase5SecurityAndDataTest`: 12/12 (`0.42s`)
- `com.example.SystemMonitorEngineTest`: 11/11 (`0.63s`)
- `com.example.WeatherApiComFusionTest`: 14/14 (`0.44s`)
- `com.example.WidgetCornerRadiusTest`: 8/8 (`1.61s`)
- `com.example.WidgetPerfLoggerTest`: 4/4 (`0.01s`)
- `com.example.WidgetVisualGuardsTest`: 5/5 (`9.10s`)
- **Tổng:** **154/154 pass**, `0 fail`, `0 err`, `0 skip`, `49.87s`.

## 6. Lệnh `adb` để tự đo pin / nhiệt / RAM / widget trên Honor Magic 6 Pro (khi có máy tính)
```bash
adb shell dumpsys batterystats --reset
# Dùng máy bình thường 2-4 giờ với widget trên màn hình chính, sau đó:
adb shell dumpsys batterystats com.aistudio.hudwidget.k9m4vx
adb shell dumpsys meminfo com.aistudio.hudwidget.k9m4vx
adb shell dumpsys alarm | grep -i k9m4vx
adb shell logcat -d -s WidgetPerfLogger
```

## 7. Các bước đơn giản trên điện thoại cho chủ sở hữu
1. Đẩy các tệp đã sửa từ AI Studio lên nhánh `main` của `demons2x/WidgetsDemons` (đảm bảo đã xóa `.github/workflows/unpack-kit.yml`).
2. Mở app GitHub trên điện thoại → vào tab **Actions** → chọn **Build & Release Android APK** → bấm **Run workflow**.
3. Lần đầu **giữ nguyên ô `publish` = tắt (`false`)** để CI chạy test, build release, kiểm tra chữ ký `DA:E8...37:B7` và kiểm tra R8 mà chưa phát hành công khai.
4. Khi workflow xanh, tải file APK trong mục **Artifacts** về Honor Magic 6 Pro để kiểm tra thật:
   - Không còn hiện chỉ số UV trên cả 12 widget và trong màn hình thời tiết.
   - Chạm icon thời tiết vẫn mở hiệu ứng `WeatherFxActivity`.
   - `PANEL_PILL_GLASS_5X2` căn chuẩn 4 thẻ Pin/Nhiệt/RAM/Bộ nhớ, không tràn chữ.
   - Bo góc `0–48dp` và icon vị trí màu xanh `#22C55E` hoạt động ổn định.
   - Nếu máy đang cài bản cũ ký khóa cũ (`7C:48...`), gỡ bản cũ một lần rồi cài APK mới và thêm lại widget.
5. Nếu mọi thứ ổn trên máy thật, chạy lại **Run workflow** với **`publish` = bật (`true`)** để phát hành bản Release chính thức.
6. Khi rảnh, cân nhắc xóa các bản Release cũ (`<= v2.0-b13`, `v2.0-b20`) và tạo lại API key WeatherAPI.com nếu từng nghi ngờ bị lộ.

# Audit Evidence Ledger — WeatherWidgets (`com.aistudio.hudwidget.k9m4vx`)

## 1. Thông tin nền (Baseline)
- **Repo mục tiêu:** `demons2x/WidgetsDemons` (branch `main`)
- **Workspace hiện tại:** Container AI Studio — **KHÔNG có `.git`** (`fatal: not a git repository`).
- **Mục tiêu thiết bị:** Honor Magic 6 Pro (`BVL-AN16`), MagicOS, `1280x2800`.
- **SDK:** `minSdk 24`, `targetSdk 36`, `compileSdk 36.1`, `versionName 2.0`, `versionCode = 2 + githubRunNumber`.
- **Chứng chỉ release hợp lệ (PIN):** `DA:E8:D0:99:DF:2B:54:25:5B:E5:0B:9C:A9:A3:5A:07:18:4C:96:7B:CB:B2:E2:C9:02:7B:B6:18:15:DA:37:B7`
- **Chứng chỉ cũ bị lộ (REJECT):** `7C:48:E8:B2:0D:E5:3E:9B:2D:AA:4C:31:9F:C3:17:7A:39:C0:B0:D8:AA:71:1A:BC:C6:CA:55:EE:43:A4:F9:34`
- **Baseline file hash:** `docs/audit/02_baseline_sha256.txt` (439 files).
- **Checksum `gradle/wrapper/gradle-wrapper.jar`:** `b3a875ddc1f044746e1b1a55f645584505f4a10438c1afea9f15e92a7c42ec13` (khớp Gradle `9.3.1` chính thức).

## 2. Hard Blockers của môi trường
- **`NO_GIT` (`BLOCKED`):** Không có `.git`, không thể xác minh HEAD vs `bd6535d`, bisect, commit, push, hay rewrite history.
- **`NO_EMULATOR` (`UNVERIFIED` / `BLOCKED`):** Không có Android Emulator hay `adb`. Hành vi runtime thực tế trên Honor Magic 6 Pro / MagicOS (pin, nhiệt độ, GPU, bo góc launcher, `RECEIVER_NOT_EXPORTED`) chưa được kiểm chứng trực tiếp.
- **`NO_RELEASE_KEYSTORE` (`BLOCKED`):** Container không giữ khóa release `DA:E8...37:B7`. Không tạo khóa tạm khi chưa xin phép; chỉ phát hành qua GitHub Actions (`workflow_dispatch`).

## 3. Quyết định bắt buộc của chủ sở hữu (Binding Decisions)
1. 3 nguồn thời tiết: **MET Norway (chính)**; **WeatherAPI.com** và **Open-Meteo** (phụ).
2. **Không hiển thị chỉ số UV ở bất kỳ đâu trên UI** (tất cả 12 widget và các màn hình app). Dữ liệu nội bộ `uvIndex` giữ nguyên.
3. Giữ nguyên việc đã gỡ animation nền thời tiết; **giữ `WeatherFxActivity`** khi chạm icon thời tiết.
4. Native telemetry & `TextClock` chỉ áp dụng cho **`PANEL_PILL_GLASS_5X2`**.
5. Chế độ kính gốc: bo góc `0–48dp`, viền mềm, icon vị trí `#22C55E` trên cả 12 widget.
6. Giữ `WidgetPerfLogger`. Widget Pro chỉ để tham khảo.

## 4. Bảng trạng thái cuối cùng (P1 → P19)

| Phase | Tên pha | Trạng thái | Bằng chứng |
| :--- | :--- | :--- | :--- |
| P1 | Intake, baseline & CI publish gate | `PASS` (git `BLOCKED`) | `build-apk.yml` có `inputs.publish=false` và pin cert `DA:E8...37:B7`. |
| P2 | Evidence ledger & baseline SHA-256 | `PASS` | `00_ledger.md`, `01_findings.md`, `02_baseline_sha256.txt` (439 files), `03_changelog.md`. |
| P3 | Source, architecture & history | `VERIFIED` (git `BLOCKED`) | Đã đọc Manifest, Gradle, Application, Activity, Repo, ViewModel, Navigation, backup/proguard. |
| P4 | APK & signing forensics | `VERIFIED` (release `BLOCKED`) | Không có `app-release.apk` trên disk. `.build-outputs/app-debug.apk` (21M) ký bằng khóa **cũ bị lộ** `7C:48...F9:34` (cấm phân phối). |
| P5 | CI/CD audit | `PASS` | Đã sửa `build-apk.yml` (F-009) và xóa `unpack-kit.yml` (F-004). Gradle wrapper khớp `9.3.1`. |
| P6 | Weather forensics (3 APIs & UV UI) | `PASS` | Đã sửa F-003 (UV UI), F-005 (timeout/`CancellationException`), F-006 (MET PoP giả), F-014 (key VALID order). 0 nowcast giả. |
| P7 | Widget update architecture (12 widgets) | `PASS` | Đã kiểm tra `ComboHudWidgetHost`, `PanelPillNativeTelemetry`, schedulers, receivers, guards, `HonorGlassMode`. Sửa F-007. |
| P8 | Performance & System Monitor | `VERIFIED` (device `UNVERIFIED`) | Đã sửa F-008 (dữ liệu giả mặc định), F-017 (POSIX atomic rename). Pin/nhiệt/MagicOS thật = `UNVERIFIED`. |
| P9 | UI, assets & 12 widgets | `PASS` | Cả 12 widget dùng chung `drawWeatherSecondaryMetricsRow` (đã bỏ UV). `assets/weather_anim/` (5.0M) giữ nguyên cho `WeatherFxActivity`. |
| P10 | Compatibility, lifecycle & recovery | `VERIFIED` (MagicOS `UNVERIFIED`) | Đã kiểm tra `minSdk 24` guards, `exported="false"`, backup exclusions, `play-creator-track-policy` (F-015). |
| P11 | Cleanup audit | `PASS` | 14/14 Maven deps đạt `allowed: true` qua `restricted_check`. Đã phân loại rõ `public/` (61M), `.build-outputs/` (21M), `unpack-kit.yml`. |
| P12 | Triage & fix plan | `PASS` | Đã xuất `docs/audit/04_triage_and_plan.md`. |
| P13 | Fixes by severity & safe cleanup | `PASS` | Hoàn tất F-003, F-004, F-005, F-006, F-007, F-008, F-009, F-011, F-012, F-014, F-017. |
| P14 | "After" benchmarks | `VERIFIED` (JVM only) | Tổng 154 test chạy xong trong `49.87s` trên JVM/Robolectric. Thiết bị thật = `UNVERIFIED`. |
| P15 | Full regression & fault-injection tests | `PASS` | `./gradlew :app:testDebugUnitTest --rerun-tasks`: **154/154 passed, 0 failed, 0 errors, 0 skipped** (gồm 7 test mới trong `MasterAuditRegressionTest`). |
| P16 | APK forensic verification | `BLOCKED` | Chưa có release APK ký `DA:E8...37:B7` (cần chạy trên GitHub Actions). |
| P17 | Release chain check | `VERIFIED` (CI run `UNVERIFIED`) | `build-apk.yml` đã thêm check SHA-256, `aapt2 dump badging`, signature schemes và R8 check (`WorkDatabase_Impl`, `ConstraintTrackingWorker`). |
| P18 | Release publish gate | `BLOCKED` | Thiếu `.git` push, emulator verification và release keystore. |
| P19 | Final handover | `PASS` | Đã xuất `docs/audit/05_handover.md`. |

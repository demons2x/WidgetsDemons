package com.example

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppUpdateChecker
import com.example.data.ApkInstallLaunchResult
import com.example.data.WeatherServiceClient
import com.example.model.FullWeatherBundle
import com.example.model.WeatherDataSource
import com.example.weather.WeatherApiComClient
import com.example.weather.WeatherFusionEngine
import com.example.weather.WeatherProviderSnapshot
import com.example.widget.BentoHudWidgetProvider
import com.example.widget.BevelHudWidgetProvider
import com.example.widget.CapsuleHudWidgetProvider
import com.example.widget.CircuitArchHudWidgetProvider
import com.example.widget.HexHudWidgetProvider
import com.example.widget.HtcFlipWidgetProvider
import com.example.widget.OrbGlassHudWidgetProvider
import com.example.widget.PanelPillHudWidgetProvider
import com.example.widget.RingGridHudWidgetProvider
import com.example.widget.SCurveHudWidgetProvider
import com.example.widget.SplitHudWidgetProvider
import com.example.widget.SystemHudWidgetProvider
import com.example.widget.WidgetPerfLogger
import com.example.widget.WidgetRefreshReceiver
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase5SecurityAndDataTest {

    private val baseNowMs = 1_765_000_000_000L
    private val expectedCert = "a".repeat(64)
    private val wrongCert = "b".repeat(64)
    private val validSha256 = "0123456789abcdef".repeat(4)
    private val wrongSha256 = "fedcba9876543210".repeat(4)

    @Before
    fun setUp() {
        WeatherFusionEngine.clearCacheForTests()
        WidgetPerfLogger.resetForTests()
    }

    @After
    fun tearDown() {
        WidgetPerfLogger.resetForTests()
        WeatherFusionEngine.clearCacheForTests()
    }

    private fun parseXml(path: String): Element {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newDocumentBuilder().parse(File(path)).documentElement
    }

    private fun childElements(parent: Element, tagName: String): List<Element> {
        val nodes = parent.getElementsByTagName(tagName)
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }

    private fun snap(
        source: WeatherDataSource,
        tempC: Int,
        nowMs: Long = baseNowMs
    ): WeatherProviderSnapshot = WeatherProviderSnapshot(
        source = source,
        providerName = "WeatherAPI.com",
        bundle = FullWeatherBundle(
            currentTempC = tempC,
            apparentTempC = tempC.toFloat(),
            highTempC = tempC + 2,
            lowTempC = tempC - 2,
            humidityPercent = 65,
            windSpeedKmh = 8f,
            windDirectionDeg = 90,
            surfacePressureHpa = 1013f,
            precipitationProbPercent = 10,
            precipitationMm = 0f,
            uvIndex = 2f,
            sunriseLabel = "06:00",
            sunsetLabel = "18:00",
            weatherCode = 1,
            isDay = true,
            conditionLabel = "Quang đãng",
            source = source,
            sourceSummary = "WeatherAPI.com",
            hourly = emptyList(),
            daily = emptyList(),
            latitude = 21.0285,
            longitude = 105.8542,
            validAtMillis = nowMs,
            fetchedAtMillis = nowMs
        ),
        cloudCoverPercent = 15f,
        isObservation = true
    )

    // ==================== R4: In-app updater HTTPS & APK verification ====================

    @Test
    fun r4_defaultGithubUpdateRepo_pointsToWidgetsDemons() {
        assertEquals("demons2x/WidgetsDemons", BuildConfig.GITHUB_UPDATE_REPO)
    }

    @Test
    fun r4_isHttpsUrl_acceptsOnlyValidHttps() {
        assertTrue(AppUpdateChecker.isHttpsUrl("https://github.com/demons2x/WidgetsDemons/releases/latest"))
        assertTrue(AppUpdateChecker.isHttpsUrl("  HTTPS://objects.githubusercontent.com/app-release.apk  "))

        assertFalse(AppUpdateChecker.isHttpsUrl("http://github.com/demons2x/WidgetsDemons/releases/latest"))
        assertFalse(AppUpdateChecker.isHttpsUrl("file:///sdcard/app.apk"))
        assertFalse(AppUpdateChecker.isHttpsUrl("javascript:alert(1)"))
        assertFalse(AppUpdateChecker.isHttpsUrl("https:///no-host.apk"))
        assertFalse(AppUpdateChecker.isHttpsUrl(""))
        assertFalse(AppUpdateChecker.isHttpsUrl("   "))
    }

    @Test
    fun r4_downloadAndBrowserOpen_rejectHttpUrls() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val downloadRes = AppUpdateChecker.downloadApkToCache(
            context = context,
            apkUrl = "http://example.com/update.apk"
        )
        assertTrue(downloadRes.isFailure)
        assertTrue(downloadRes.exceptionOrNull() is IllegalArgumentException)
        assertTrue(downloadRes.exceptionOrNull()?.message.orEmpty().contains("HTTPS", ignoreCase = true))

        assertFalse(AppUpdateChecker.openUpdateUrlInBrowser(context, "http://example.com/release"))
        assertFalse(AppUpdateChecker.openUpdateUrlInBrowser(context, "file:///tmp/evil.apk"))
    }

    @Test
    fun r4_parseSha256Digest_validatesFormat() {
        assertEquals(validSha256, AppUpdateChecker.parseSha256Digest("sha256:${validSha256.uppercase()}"))
        assertEquals(validSha256, AppUpdateChecker.parseSha256Digest(validSha256))

        assertNull(AppUpdateChecker.parseSha256Digest(null))
        assertNull(AppUpdateChecker.parseSha256Digest(""))
        assertNull(AppUpdateChecker.parseSha256Digest("md5:$validSha256"))
        assertNull(AppUpdateChecker.parseSha256Digest("sha256:1234"))
        assertNull(AppUpdateChecker.parseSha256Digest("z".repeat(64)))
    }

    @Test
    fun r4_verifyApkMetadata_checksPackageVersionCertAndSha256() {
        val pkg = "com.aistudio.hudwidget.k9m4vx"
        val validArchive = AppUpdateChecker.ApkVerificationMetadata(
            packageName = pkg,
            versionCode = 12L,
            certSha256Set = setOf(expectedCert)
        )

        // Higher versionCode + matching cert + matching sha256
        assertEquals(
            AppUpdateChecker.ApkVerificationResult.Valid,
            AppUpdateChecker.verifyApkMetadata(
                archive = validArchive,
                expectedPackageName = pkg,
                installedVersionCode = 10L,
                installedCertSha256Set = setOf(expectedCert),
                actualFileSha256 = validSha256,
                expectedFileSha256 = "sha256:$validSha256"
            )
        )

        // Equal versionCode + no GitHub digest provided
        assertEquals(
            AppUpdateChecker.ApkVerificationResult.Valid,
            AppUpdateChecker.verifyApkMetadata(
                archive = validArchive.copy(versionCode = 10L),
                expectedPackageName = pkg,
                installedVersionCode = 10L,
                installedCertSha256Set = setOf(expectedCert)
            )
        )

        // Wrong packageName
        assertTrue(
            AppUpdateChecker.verifyApkMetadata(
                archive = validArchive.copy(packageName = "com.attacker.fake"),
                expectedPackageName = pkg,
                installedVersionCode = 10L,
                installedCertSha256Set = setOf(expectedCert)
            ) is AppUpdateChecker.ApkVerificationResult.Invalid
        )

        // Downgrade versionCode
        assertTrue(
            AppUpdateChecker.verifyApkMetadata(
                archive = validArchive.copy(versionCode = 9L),
                expectedPackageName = pkg,
                installedVersionCode = 10L,
                installedCertSha256Set = setOf(expectedCert)
            ) is AppUpdateChecker.ApkVerificationResult.Invalid
        )

        // Mismatched signing cert
        assertTrue(
            AppUpdateChecker.verifyApkMetadata(
                archive = validArchive.copy(certSha256Set = setOf(wrongCert)),
                expectedPackageName = pkg,
                installedVersionCode = 10L,
                installedCertSha256Set = setOf(expectedCert)
            ) is AppUpdateChecker.ApkVerificationResult.Invalid
        )

        // Empty/missing signing cert
        assertTrue(
            AppUpdateChecker.verifyApkMetadata(
                archive = validArchive.copy(certSha256Set = emptySet()),
                expectedPackageName = pkg,
                installedVersionCode = 10L,
                installedCertSha256Set = setOf(expectedCert)
            ) is AppUpdateChecker.ApkVerificationResult.Invalid
        )

        // Mismatched GitHub SHA-256 digest
        assertTrue(
            AppUpdateChecker.verifyApkMetadata(
                archive = validArchive,
                expectedPackageName = pkg,
                installedVersionCode = 10L,
                installedCertSha256Set = setOf(expectedCert),
                actualFileSha256 = wrongSha256,
                expectedFileSha256 = "sha256:$validSha256"
            ) is AppUpdateChecker.ApkVerificationResult.Invalid
        )

        // Malformed GitHub SHA-256 digest
        assertTrue(
            AppUpdateChecker.verifyApkMetadata(
                archive = validArchive,
                expectedPackageName = pkg,
                installedVersionCode = 10L,
                installedCertSha256Set = setOf(expectedCert),
                actualFileSha256 = validSha256,
                expectedFileSha256 = "sha256:not-a-valid-digest"
            ) is AppUpdateChecker.ApkVerificationResult.Invalid
        )
    }

    @Test
    fun r4_launchApkInstaller_deletesInvalidApkAndReturnsFailure() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val badApk = File(context.cacheDir, "bad-update.apk").apply {
            writeText("not-a-real-apk")
        }
        assertTrue(badApk.exists())

        val result = AppUpdateChecker.launchApkInstaller(context, badApk)
        assertTrue(result is ApkInstallLaunchResult.Failed)
        assertFalse("Invalid APK file must be deleted", badApk.exists())
    }

    // ==================== R5: Widget refresh protection ====================

    @Test
    fun r5_manifest_usesNonExportedRefreshReceiverAndRemovesCustomRefreshActionsFromExportedProviders() {
        val manifest = parseXml("src/main/AndroidManifest.xml")
        val receivers = childElements(manifest, "receiver")
        val androidNs = "http://schemas.android.com/apk/res/android"

        val refreshReceiver = receivers.firstOrNull {
            it.getAttributeNS(androidNs, "name") == ".widget.WidgetRefreshReceiver"
        }
        assertNotNull("WidgetRefreshReceiver must be declared in AndroidManifest.xml", refreshReceiver)
        assertEquals(
            "WidgetRefreshReceiver must have android:exported=\"false\"",
            "false",
            refreshReceiver!!.getAttributeNS(androidNs, "exported")
        )

        val expectedProviders = listOf(
            ".widget.SystemHudWidgetProvider",
            ".widget.HexHudWidgetProvider",
            ".widget.CapsuleHudWidgetProvider",
            ".widget.SplitHudWidgetProvider",
            ".widget.SCurveHudWidgetProvider",
            ".widget.RingGridHudWidgetProvider",
            ".widget.BevelHudWidgetProvider",
            ".widget.CircuitArchHudWidgetProvider",
            ".widget.OrbGlassHudWidgetProvider",
            ".widget.BentoHudWidgetProvider",
            ".widget.PanelPillHudWidgetProvider",
            ".widget.HtcFlipWidgetProvider"
        )
        val refreshActionPattern = Regex("ACTION_.*WIDGET_REFRESH")

        for (providerName in expectedProviders) {
            val receiver = receivers.firstOrNull {
                it.getAttributeNS(androidNs, "name") == providerName
            }
            assertNotNull("Provider $providerName must exist in manifest", receiver)
            val actions = childElements(receiver!!, "action")
                .map { it.getAttributeNS(androidNs, "name") }
            assertTrue(
                "Provider $providerName must keep APPWIDGET_UPDATE",
                actions.contains("android.appwidget.action.APPWIDGET_UPDATE")
            )
            val customRefreshActions = actions.filter { refreshActionPattern.containsMatchIn(it) }
            assertTrue(
                "Exported provider $providerName must not expose custom refresh actions: $customRefreshActions",
                customRefreshActions.isEmpty()
            )
        }
    }

    @Test
    fun r5_widgetRefreshReceiver_targetsInternalReceiverWithAllowlistOnly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val allowedClasses = listOf(
            SystemHudWidgetProvider::class.java,
            HexHudWidgetProvider::class.java,
            CapsuleHudWidgetProvider::class.java,
            SplitHudWidgetProvider::class.java,
            SCurveHudWidgetProvider::class.java,
            RingGridHudWidgetProvider::class.java,
            BevelHudWidgetProvider::class.java,
            CircuitArchHudWidgetProvider::class.java,
            OrbGlassHudWidgetProvider::class.java,
            BentoHudWidgetProvider::class.java,
            PanelPillHudWidgetProvider::class.java,
            HtcFlipWidgetProvider::class.java
        )

        for (cls in allowedClasses) {
            assertTrue("${cls.simpleName} must be allowlisted", WidgetRefreshReceiver.isAllowedProvider(cls.name))
            val intent = WidgetRefreshReceiver.createRefreshIntent(context, cls)
            assertEquals(WidgetRefreshReceiver::class.java.name, intent.component?.className)
            assertEquals(context.packageName, intent.`package`)
            assertEquals(cls.name, intent.getStringExtra(WidgetRefreshReceiver.EXTRA_PROVIDER_CLASS))
        }

        assertFalse(WidgetRefreshReceiver.isAllowedProvider("com.attacker.EvilReceiver"))
        assertFalse(WidgetRefreshReceiver.isAllowedProvider(""))
    }

    @Test
    fun r5_exportedComboHost_ignoresDirectCustomRefreshAction() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var fakeNow = 10_000L
        val emitted = mutableListOf<String>()
        WidgetPerfLogger.clockMsForTests = { fakeNow }
        WidgetPerfLogger.logSinkForTests = { emitted.add(it) }

        val externalRefreshIntent = Intent(SystemHudWidgetProvider.ACTION_REFRESH)
        SystemHudWidgetProvider.host.handleReceive(
            context = context,
            intent = externalRefreshIntent,
            goAsyncBlock = { throw AssertionError("goAsync must not be called for ignored ACTION_REFRESH") }
        )

        fakeNow += 65_000L
        WidgetPerfLogger.maybeFlush()
        assertTrue(
            "Direct ACTION_REFRESH on exported host must be ignored and record no update request",
            emitted.isEmpty()
        )
    }

    // ==================== R6: Backup & device transfer exclusions ====================

    @Test
    fun r6_backupAndDataExtractionRules_excludeApiKeyAndLocationsDataStore() {
        val backupRules = parseXml("src/main/res/xml/backup_rules.xml")
        val backupExcludes = childElements(backupRules, "exclude").map {
            it.getAttribute("domain") to it.getAttribute("path")
        }.toSet()
        assertTrue(
            "backup_rules.xml must exclude weather_api_key_private.xml",
            backupExcludes.contains("sharedpref" to "weather_api_key_private.xml")
        )
        assertTrue(
            "backup_rules.xml must exclude datastore/hud_widget_prefs.preferences_pb",
            backupExcludes.contains("file" to "datastore/hud_widget_prefs.preferences_pb")
        )

        val extractionRules = parseXml("src/main/res/xml/data_extraction_rules.xml")
        val cloudBackup = childElements(extractionRules, "cloud-backup").single()
        val deviceTransfer = childElements(extractionRules, "device-transfer").single()

        for ((sectionName, section) in listOf("cloud-backup" to cloudBackup, "device-transfer" to deviceTransfer)) {
            val excludes = childElements(section, "exclude").map {
                it.getAttribute("domain") to it.getAttribute("path")
            }.toSet()
            assertTrue(
                "$sectionName must exclude weather_api_key_private.xml",
                excludes.contains("sharedpref" to "weather_api_key_private.xml")
            )
            assertTrue(
                "$sectionName must exclude datastore/hud_widget_prefs.preferences_pb",
                excludes.contains("file" to "datastore/hud_widget_prefs.preferences_pb")
            )
        }
    }

    // ==================== R7: User-Agent contact ====================

    @Test
    fun r7_userAgent_usesWidgetsDemonsRepositoryUrl() {
        val ua = WeatherServiceClient.APP_USER_AGENT
        assertTrue(ua.contains("https://github.com/demons2x/WidgetsDemons"))
        assertFalse(ua.contains("hud-widget/android"))
        assertFalse(ua.contains("support@hudwidget.app"))
    }

    // ==================== NEW: WeatherAPI.com OkHttp disk cache ====================

    @Test
    fun weatherApiDiskCache_disabledAndLegacyDirectoryPurged_whileInAppCacheStillWorks() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertFalse("WeatherAPI.com must not attach an OkHttp disk cache", WeatherApiComClient.hasHttpCache())
        assertNull(WeatherApiComClient.cacheDirPathForTests())

        val legacyDir = File(context.cacheDir, WeatherApiComClient.LEGACY_CACHE_DIR_NAME).apply {
            mkdirs()
        }
        val legacyEntry = File(legacyDir, "abc123.0").apply {
            writeText("https://api.weatherapi.com/v1/forecast.json?key=fake_leaked_key")
        }
        assertTrue(legacyEntry.exists())

        val purged = WeatherApiComClient.purgeLegacyHttpCache(context)
        assertTrue("purgeLegacyHttpCache should return true when legacy cache existed", purged)
        assertFalse("Legacy WeatherAPI disk cache directory must be deleted", legacyDir.exists())

        // Re-running initCache on a recreated legacy dir must purge it again
        legacyDir.mkdirs()
        File(legacyDir, "journal").writeText("old-cache")
        WeatherApiComClient.initCache(context)
        assertFalse(legacyDir.exists())
        assertFalse(WeatherApiComClient.hasHttpCache())

        // In-app WeatherFusionEngine cache must still serve cached WeatherAPI.com data within 30-min TTL
        val fetchCount = AtomicInteger(0)
        var now = baseNowMs
        val first = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = 21.0285,
            longitude = 105.8542,
            forceRefresh = false,
            nowMillis = { now },
            primaryMetNorway = { null },
            secondaryWeatherApi = {
                fetchCount.incrementAndGet()
                snap(WeatherDataSource.WEATHER_API_PRIMARY, tempC = 29, nowMs = now)
            },
            tertiaryOpenMeteo = { null },
            weatherApiConfigured = true
        )
        assertEquals(29, first.currentTempC)
        assertEquals(1, fetchCount.get())

        now += 10L * 60_000L
        val cached = WeatherFusionEngine.fetchAndReconcileWeather(
            latitude = 21.0285,
            longitude = 105.8542,
            forceRefresh = false,
            nowMillis = { now },
            primaryMetNorway = { null },
            secondaryWeatherApi = {
                fetchCount.incrementAndGet()
                snap(WeatherDataSource.WEATHER_API_PRIMARY, tempC = 35, nowMs = now)
            },
            tertiaryOpenMeteo = { null },
            weatherApiConfigured = true
        )
        assertEquals(29, cached.currentTempC)
        assertEquals(1, fetchCount.get())
    }
}

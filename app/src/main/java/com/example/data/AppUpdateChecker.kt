package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class GitHubReleaseAssetDto(
    val name: String? = null,
    @Json(name = "browser_download_url") val browserDownloadUrl: String? = null,
    val size: Long? = null,
    val digest: String? = null
)

@JsonClass(generateAdapter = true)
data class GitHubReleaseDto(
    @Json(name = "tag_name") val tagName: String? = null,
    val name: String? = null,
    val body: String? = null,
    @Json(name = "html_url") val htmlUrl: String? = null,
    val prerelease: Boolean = false,
    val draft: Boolean = false,
    val assets: List<GitHubReleaseAssetDto>? = null
)

interface GitHubReleasesApi {
    @GET("repos/{owner}/{repo}/releases/latest")
    suspend fun getLatestRelease(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Header("Accept") accept: String = "application/vnd.github+json"
    ): GitHubReleaseDto
}

sealed interface AppUpdateCheckResult {
    data class UpToDate(
        val currentVersion: String,
        val latestTag: String
    ) : AppUpdateCheckResult

    data class UpdateAvailable(
        val currentVersion: String,
        val latestTag: String,
        val releaseNotes: String,
        val downloadUrl: String,
        val apkDownloadUrl: String?,
        val apkSizeMb: Float?,
        val apkSha256: String? = null
    ) : AppUpdateCheckResult

    data class Error(val message: String) : AppUpdateCheckResult
}

sealed interface ApkInstallLaunchResult {
    data object Launched : ApkInstallLaunchResult
    data object NeedsUnknownSourcesPermission : ApkInstallLaunchResult
    data class Failed(val reason: String) : ApkInstallLaunchResult
}

object AppUpdateChecker {

    private val moshi: Moshi by lazy {
        Moshi.Builder().build()
    }

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private val api: GitHubReleasesApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.github.com/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(GitHubReleasesApi::class.java)
    }

    fun parseOwnerRepo(rawInput: String): Pair<String, String>? {
        var cleaned = rawInput.trim()
        if (cleaned.isBlank()) return null
        cleaned = cleaned
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
        if (cleaned.startsWith("github.com/", ignoreCase = true)) {
            cleaned = cleaned.substring("github.com/".length)
        }
        cleaned = cleaned.trim('/').removeSuffix(".git")
        val parts = cleaned.split("/").filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val owner = parts[0].trim()
        val repo = parts[1].trim()
        val validSegment = Regex("^[A-Za-z0-9._-]+$")
        if (!validSegment.matches(owner) || !validSegment.matches(repo)) return null
        return owner to repo
    }

    /**
     * Compares release tags like "v2.1", "v2.0-b12", or "2.0.1" against installed versionName.
     * Any higher semantic version or distinct build suffix ("-b12") triggers an available update.
     */
    fun isRemoteReleaseNewer(
        remoteTagOrName: String,
        currentVersionName: String,
        lastSeenBuildSuffix: Int? = null
    ): Boolean {
        val remoteSemver = extractSemverSegments(remoteTagOrName)
        val currentSemver = extractSemverSegments(currentVersionName)
        val maxLen = maxOf(remoteSemver.size, currentSemver.size)
        for (i in 0 until maxLen) {
            val r = remoteSemver.getOrElse(i) { 0 }
            val c = currentSemver.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        val remoteBuild = extractBuildNumber(remoteTagOrName)
        return when {
            remoteBuild != null && lastSeenBuildSuffix != null -> remoteBuild > lastSeenBuildSuffix
            remoteBuild != null -> true
            else -> false
        }
    }

    internal fun extractSemverSegments(raw: String): List<Int> {
        val core = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        return core.split('.')
            .mapNotNull { seg -> seg.filter { it.isDigit() }.toIntOrNull() }
            .ifEmpty { listOf(0) }
    }

    internal fun extractBuildNumber(raw: String): Int? {
        val match = Regex("-b(\\d+)").find(raw.trim()) ?: return null
        return match.groupValues.getOrNull(1)?.toIntOrNull()
    }

    suspend fun checkLatestRelease(
        repoInput: String,
        currentVersionName: String,
        installedBuildNumber: Int = 0
    ): AppUpdateCheckResult {
        val parsed = parseOwnerRepo(repoInput)
            ?: return AppUpdateCheckResult.Error("Nhập kho lưu trữ theo dạng owner/repo (ví dụ: tenban/hud-widget).")
        val (owner, repo) = parsed

        val release = try {
            api.getLatestRelease(owner = owner, repo = repo)
        } catch (http: HttpException) {
            return when (http.code()) {
                404 -> AppUpdateCheckResult.Error("Chưa có bản cập nhật mới")
                403 -> AppUpdateCheckResult.Error("GitHub API tạm giới hạn lượt truy cập, vui lòng thử lại sau.")
                else -> AppUpdateCheckResult.Error("Không kiểm tra được từ GitHub (HTTP ${http.code()}).")
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: Throwable) {
            return AppUpdateCheckResult.Error("Không thể kết nối GitHub: ${e.localizedMessage ?: "lỗi mạng"}")
        }

        val tag = release.tagName?.takeIf { it.isNotBlank() }
            ?: release.name?.takeIf { it.isNotBlank() }
            ?: return AppUpdateCheckResult.Error("Bản phát hành trên GitHub chưa có mã phiên bản.")

        val apkAsset = release.assets.orEmpty().firstOrNull { asset ->
            asset.name?.endsWith(".apk", ignoreCase = true) == true &&
                !asset.browserDownloadUrl.isNullOrBlank()
        }
        val apkDownloadUrl = apkAsset?.browserDownloadUrl?.trim()
        if (apkDownloadUrl != null && !isHttpsUrl(apkDownloadUrl)) {
            return AppUpdateCheckResult.Error("Chỉ chấp nhận liên kết tải APK qua HTTPS.")
        }
        val safeHtmlUrl = release.htmlUrl?.trim()?.takeIf { isHttpsUrl(it) }
        val downloadUrl = apkDownloadUrl
            ?: safeHtmlUrl
            ?: "https://github.com/$owner/$repo/releases/latest"

        val apkSizeMb = apkAsset?.size?.takeIf { it > 0L }?.let { bytes ->
            bytes / (1024f * 1024f)
        }
        val apkSha256 = apkAsset?.digest?.trim()?.takeIf {
            it.startsWith("sha256:", ignoreCase = true) || parseSha256Digest(it) != null
        }

        val lastSeenBuild = installedBuildNumber.takeIf { it > 0 }
        return if (isRemoteReleaseNewer(tag, currentVersionName, lastSeenBuildSuffix = lastSeenBuild)) {
            AppUpdateCheckResult.UpdateAvailable(
                currentVersion = currentVersionName,
                latestTag = tag,
                releaseNotes = release.body?.trim().orEmpty(),
                downloadUrl = downloadUrl,
                apkDownloadUrl = apkDownloadUrl,
                apkSizeMb = apkSizeMb,
                apkSha256 = apkSha256
            )
        } else {
            AppUpdateCheckResult.UpToDate(
                currentVersion = currentVersionName,
                latestTag = tag
            )
        }
    }

    internal data class ApkVerificationMetadata(
        val packageName: String?,
        val versionCode: Long,
        val certSha256Set: Set<String>
    )

    internal sealed interface ApkVerificationResult {
        data object Valid : ApkVerificationResult
        data class Invalid(val reason: String) : ApkVerificationResult
    }

    fun isHttpsUrl(rawUrl: String): Boolean {
        val clean = rawUrl.trim()
        if (clean.isEmpty()) return false
        return runCatching {
            val uri = URI(clean)
            uri.scheme?.equals("https", ignoreCase = true) == true &&
                !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    fun parseSha256Digest(rawDigest: String?): String? {
        val clean = rawDigest?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val hexPart = if (clean.startsWith("sha256:", ignoreCase = true)) {
            clean.substring("sha256:".length)
        } else {
            clean
        }
        if (hexPart.length != 64) return null
        if (!hexPart.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return hexPart.lowercase(Locale.ROOT)
    }

    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return bytesToLowerHex(digest.digest())
    }

    internal fun verifyApkMetadata(
        archive: ApkVerificationMetadata,
        expectedPackageName: String,
        installedVersionCode: Long,
        installedCertSha256Set: Set<String>,
        actualFileSha256: String? = null,
        expectedFileSha256: String? = null
    ): ApkVerificationResult {
        if (!expectedFileSha256.isNullOrBlank()) {
            val normalizedExpected = parseSha256Digest(expectedFileSha256)
                ?: return ApkVerificationResult.Invalid("Mã kiểm tra SHA-256 từ bản phát hành không hợp lệ. Đã xóa tệp tải về.")
            val normalizedActual = parseSha256Digest(actualFileSha256)
                ?: return ApkVerificationResult.Invalid("Không tính được mã SHA-256 của tệp APK tải về. Đã xóa tệp.")
            val matches = MessageDigest.isEqual(
                normalizedExpected.toByteArray(Charsets.US_ASCII),
                normalizedActual.toByteArray(Charsets.US_ASCII)
            )
            if (!matches) {
                return ApkVerificationResult.Invalid("Tệp APK không khớp mã SHA-256 từ GitHub. Đã xóa tệp.")
            }
        }

        if (archive.packageName.isNullOrBlank() || archive.packageName != expectedPackageName) {
            return ApkVerificationResult.Invalid("Gói cài đặt APK không khớp ứng dụng hiện tại. Đã xóa tệp.")
        }

        if (archive.versionCode < installedVersionCode) {
            return ApkVerificationResult.Invalid("Phiên bản APK (${archive.versionCode}) thấp hơn bản đang cài ($installedVersionCode). Đã xóa tệp.")
        }

        if (installedCertSha256Set.isEmpty()) {
            return ApkVerificationResult.Invalid("Không xác minh được chứng chỉ ký của ứng dụng đang cài. Đã xóa tệp.")
        }
        if (archive.certSha256Set.isEmpty()) {
            return ApkVerificationResult.Invalid("Tệp APK tải về chưa có chữ ký số hợp lệ. Đã xóa tệp.")
        }
        if (archive.certSha256Set != installedCertSha256Set) {
            return ApkVerificationResult.Invalid("Chữ ký số của APK không khớp ứng dụng đang cài. Đã xóa tệp.")
        }

        return ApkVerificationResult.Valid
    }

    internal fun verifyDownloadedApk(
        context: Context,
        apkFile: File,
        expectedSha256: String? = null
    ): ApkVerificationResult {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            apkFile.delete()
            return ApkVerificationResult.Invalid("Không tìm thấy tệp APK đã tải hoặc tệp bị rỗng.")
        }
        if (!hasZipMagicHeader(apkFile)) {
            apkFile.delete()
            return ApkVerificationResult.Invalid("Tệp tải về không phải định dạng APK hợp lệ. Đã xóa tệp.")
        }

        val actualSha256 = if (!expectedSha256.isNullOrBlank()) {
            runCatching { computeFileSha256(apkFile) }.getOrNull()
        } else {
            null
        }

        val pm = context.packageManager
        val installedInfo = readInstalledPackageInfo(pm, context.packageName)
            ?: run {
                apkFile.delete()
                return ApkVerificationResult.Invalid("Không đọc được thông tin ứng dụng đang cài. Đã xóa tệp.")
            }
        val archiveInfo = readArchivePackageInfo(pm, apkFile.absolutePath)
            ?: run {
                apkFile.delete()
                return ApkVerificationResult.Invalid("Không phân tích được tệp APK tải về. Đã xóa tệp.")
            }

        val result = verifyApkMetadata(
            archive = ApkVerificationMetadata(
                packageName = archiveInfo.packageName,
                versionCode = PackageInfoCompat.getLongVersionCode(archiveInfo),
                certSha256Set = extractCertSha256Set(archiveInfo)
            ),
            expectedPackageName = context.packageName,
            installedVersionCode = PackageInfoCompat.getLongVersionCode(installedInfo),
            installedCertSha256Set = extractCertSha256Set(installedInfo),
            actualFileSha256 = actualSha256,
            expectedFileSha256 = expectedSha256
        )
        if (result is ApkVerificationResult.Invalid) {
            apkFile.delete()
        }
        return result
    }

    private fun hasZipMagicHeader(file: File): Boolean {
        return runCatching {
            val header = ByteArray(2)
            val bytesRead = file.inputStream().use { it.read(header) }
            bytesRead == 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun signingPackageFlags(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
    }

    @Suppress("DEPRECATION")
    private fun readInstalledPackageInfo(pm: PackageManager, packageName: String): PackageInfo? {
        val flags = signingPackageFlags()
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                pm.getPackageInfo(packageName, flags)
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun readArchivePackageInfo(pm: PackageManager, archivePath: String): PackageInfo? {
        val flags = signingPackageFlags()
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(archivePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                pm.getPackageArchiveInfo(archivePath, flags)
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun extractCertSha256Set(packageInfo: PackageInfo): Set<String> {
        val rawSignatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = packageInfo.signingInfo
            if (signingInfo != null) {
                signingInfo.apkContentsSigners?.toList().orEmpty()
            } else {
                packageInfo.signatures?.toList().orEmpty()
            }
        } else {
            packageInfo.signatures?.toList().orEmpty()
        }
        return rawSignatures.mapNotNull { signature ->
            val bytes = signature?.toByteArray() ?: return@mapNotNull null
            if (bytes.isEmpty()) return@mapNotNull null
            bytesToLowerHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        }.toSet()
    }

    private fun bytesToLowerHex(bytes: ByteArray): String {
        val hexChars = CharArray(bytes.size * 2)
        val digits = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            hexChars[i * 2] = digits[v ushr 4]
            hexChars[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hexChars)
    }

    fun canInstallPackages(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()
    }

    fun openUnknownSourcesSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun downloadApkToCache(
        context: Context,
        apkUrl: String,
        expectedSha256: String? = null,
        onProgress: (Int) -> Unit = {}
    ): Result<File> {
        val cleanUrl = apkUrl.trim()
        if (!isHttpsUrl(cleanUrl)) {
            return Result.failure(IllegalArgumentException("Chỉ chấp nhận liên kết tải APK qua HTTPS."))
        }
        return runCatching {
            val downloadClient = okHttpClient.newBuilder()
                .readTimeout(120, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(false)
                .build()
            val request = Request.Builder()
                .url(cleanUrl)
                .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
                .build()
            downloadClient.newCall(request).execute().use { response ->
                var hop: okhttp3.Response? = response
                while (hop != null) {
                    if (!hop.request.url.scheme.equals("https", ignoreCase = true)) {
                        error("Đã chặn chuyển hướng không an toàn (không phải HTTPS).")
                    }
                    hop = hop.priorResponse
                }
                if (!response.isSuccessful) {
                    error("Máy chủ trả về HTTP ${response.code}.")
                }
                val body = response.body ?: error("Không nhận được dữ liệu APK.")
                val totalBytes = body.contentLength()
                val updateDir = File(context.cacheDir, "apk_updates").apply { mkdirs() }
                clearStaleUpdateCache(context)
                val partFile = File(updateDir, "hud-update.apk.part")
                val targetFile = File(updateDir, "hud-update.apk")

                var bytesCopied = 0L
                var lastReported = -1
                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            bytesCopied += read
                            if (totalBytes > 0L) {
                                val pct = ((bytesCopied * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastReported) {
                                    lastReported = pct
                                    onProgress(pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }
                if (bytesCopied <= 0L) {
                    partFile.delete()
                    error("Tệp APK tải về bị rỗng.")
                }
                val verification = verifyDownloadedApk(
                    context = context,
                    apkFile = partFile,
                    expectedSha256 = expectedSha256
                )
                if (verification is ApkVerificationResult.Invalid) {
                    partFile.delete()
                    targetFile.delete()
                    throw SecurityException(verification.reason)
                }
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
                onProgress(100)
                targetFile
            }
        }
    }

    fun launchApkInstaller(
        context: Context,
        apkFile: File,
        expectedSha256: String? = null
    ): ApkInstallLaunchResult {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            return ApkInstallLaunchResult.Failed("Không tìm thấy tệp APK đã tải.")
        }
        val verification = verifyDownloadedApk(
            context = context,
            apkFile = apkFile,
            expectedSha256 = expectedSha256
        )
        if (verification is ApkVerificationResult.Invalid) {
            apkFile.delete()
            return ApkInstallLaunchResult.Failed(verification.reason)
        }
        if (!canInstallPackages(context)) {
            openUnknownSourcesSettings(context)
            return ApkInstallLaunchResult.NeedsUnknownSourcesPermission
        }
        val apkUri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.widgetfileprovider",
                apkFile
            )
        }.getOrElse { err ->
            return ApkInstallLaunchResult.Failed("Không tạo được URI cài đặt: ${err.localizedMessage ?: "lỗi FileProvider"}")
        }
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            context.startActivity(installIntent)
            ApkInstallLaunchResult.Launched
        }.getOrElse { err ->
            ApkInstallLaunchResult.Failed("Không mở được trình cài đặt APK: ${err.localizedMessage ?: "lỗi hệ thống"}")
        }
    }

    fun openUpdateUrlInBrowser(context: Context, url: String): Boolean {
        val cleanUrl = url.trim()
        if (!isHttpsUrl(cleanUrl)) return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(cleanUrl)).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun clearStaleUpdateCache(context: Context): Boolean {
        return runCatching {
            val updateDir = File(context.cacheDir, "apk_updates")
            if (!updateDir.exists()) return@runCatching false
            var deleted = false
            updateDir.listFiles()?.forEach { file ->
                if (file.isFile && (file.name == "hud-update.apk" || file.name == "hud-update.apk.part")) {
                    if (file.delete()) deleted = true
                }
            }
            deleted
        }.getOrDefault(false)
    }
}

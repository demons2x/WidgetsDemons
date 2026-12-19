package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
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
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class GitHubReleaseAssetDto(
    val name: String? = null,
    @Json(name = "browser_download_url") val browserDownloadUrl: String? = null,
    val size: Long? = null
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
        val apkSizeMb: Float?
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
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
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
        val downloadUrl = apkAsset?.browserDownloadUrl
            ?: release.htmlUrl
            ?: "https://github.com/$owner/$repo/releases/latest"

        val apkSizeMb = apkAsset?.size?.takeIf { it > 0L }?.let { bytes ->
            bytes / (1024f * 1024f)
        }

        val lastSeenBuild = installedBuildNumber.takeIf { it > 0 }
        return if (isRemoteReleaseNewer(tag, currentVersionName, lastSeenBuildSuffix = lastSeenBuild)) {
            AppUpdateCheckResult.UpdateAvailable(
                currentVersion = currentVersionName,
                latestTag = tag,
                releaseNotes = release.body?.trim().orEmpty(),
                downloadUrl = downloadUrl,
                apkDownloadUrl = apkAsset?.browserDownloadUrl,
                apkSizeMb = apkSizeMb
            )
        } else {
            AppUpdateCheckResult.UpToDate(
                currentVersion = currentVersionName,
                latestTag = tag
            )
        }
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
        onProgress: (Int) -> Unit = {}
    ): Result<File> {
        val cleanUrl = apkUrl.trim()
        if (!cleanUrl.startsWith("https://") && !cleanUrl.startsWith("http://")) {
            return Result.failure(IllegalArgumentException("Liên kết tải APK không hợp lệ."))
        }
        return runCatching {
            val downloadClient = okHttpClient.newBuilder()
                .readTimeout(120, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
            val request = Request.Builder()
                .url(cleanUrl)
                .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
                .build()
            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("Máy chủ trả về HTTP ${response.code}.")
                }
                val body = response.body ?: error("Không nhận được dữ liệu APK.")
                val totalBytes = body.contentLength()
                val updateDir = File(context.cacheDir, "apk_updates").apply { mkdirs() }
                val partFile = File(updateDir, "hud-update.apk.part")
                val targetFile = File(updateDir, "hud-update.apk")
                if (partFile.exists()) partFile.delete()
                if (targetFile.exists()) targetFile.delete()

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
                val header = ByteArray(2)
                partFile.inputStream().use { it.read(header) }
                if (header[0] != 0x50.toByte() || header[1] != 0x4B.toByte()) {
                    partFile.delete()
                    error("Tệp tải về không phải định dạng APK hợp lệ.")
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

    fun launchApkInstaller(context: Context, apkFile: File): ApkInstallLaunchResult {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            return ApkInstallLaunchResult.Failed("Không tìm thấy tệp APK đã tải.")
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
        if (!cleanUrl.startsWith("https://") && !cleanUrl.startsWith("http://")) return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(cleanUrl)).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}

package com.example.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class RemoteReleaseInfo(
    val versionCode: Int,
    val versionName: String,
    val downloadUrl: String,
    val changelog: String,
    val mandatory: Boolean = false,
    val announcementId: String = "",
    val announcementText: String = "",
    val recommendedBroker: String = ""
)

sealed class UpdateCheckResult {
    data class UpToDate(val currentVersion: String, val release: RemoteReleaseInfo?) : UpdateCheckResult()
    data class UpdateAvailable(val release: RemoteReleaseInfo) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * Free, owner-controlled remote update & announcement checker.
 * Supports BOTH:
 *  1) Custom RelayTalk JSON manifest (`versionCode`, `versionName`, `downloadUrl`, `changelog`, `announcementText`)
 *  2) Standard GitHub Releases API URL (`https://api.github.com/repos/OWNER/REPO/releases/latest`)
 *
 * Play-safe: opens release/APK links through Android's standard browser/handler (`ACTION_VIEW`)
 * rather than embedding restricted self-install permissions.
 */
object UpdateChecker {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun check(manifestUrl: String, currentVersionCode: Int, currentVersionName: String): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val clean = manifestUrl.trim()
            if (clean.isBlank() || (!clean.startsWith("https://") && !clean.startsWith("http://"))) {
                return@withContext UpdateCheckResult.Error("Enter a valid https:// GitHub Releases or JSON URL")
            }
            try {
                val req = Request.Builder()
                    .url(clean)
                    .header("Accept", "application/json")
                    .header("User-Agent", "RelayTalk/$currentVersionName")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext UpdateCheckResult.Error("Server returned HTTP ${resp.code}")
                    }
                    val body = resp.body?.string().orEmpty()
                    val parsed = parseManifestJson(body, currentVersionCode)
                        ?: return@withContext UpdateCheckResult.Error("Invalid update manifest format")

                    if (parsed.versionCode > currentVersionCode) {
                        UpdateCheckResult.UpdateAvailable(parsed)
                    } else {
                        UpdateCheckResult.UpToDate(currentVersionName, parsed)
                    }
                }
            } catch (e: Exception) {
                UpdateCheckResult.Error(e.message ?: "Network error while checking updates")
            }
        }

    fun parseManifestJson(rawJson: String, currentVersionCode: Int = 1): RemoteReleaseInfo? {
        return try {
            val obj = JSONObject(rawJson)
            if (obj.has("versionCode") || obj.has("downloadUrl")) {
                // Custom RelayTalk manifest format
                RemoteReleaseInfo(
                    versionCode = obj.optInt("versionCode", currentVersionCode),
                    versionName = obj.optString("versionName", "2.0"),
                    downloadUrl = obj.optString("downloadUrl", ""),
                    changelog = obj.optString("changelog", ""),
                    mandatory = obj.optBoolean("mandatory", false),
                    announcementId = obj.optString("announcementId", ""),
                    announcementText = obj.optString("announcementText", ""),
                    recommendedBroker = obj.optString("recommendedBroker", "")
                )
            } else if (obj.has("tag_name")) {
                // GitHub Releases API format
                val tag = obj.optString("tag_name", "v1.0").trim()
                val versionNum = parseVersionCodeFromTag(tag, currentVersionCode)
                val htmlUrl = obj.optString("html_url", "")
                val apkAssetUrl = obj.optJSONArray("assets")?.let { arr ->
                    var found = ""
                    for (i in 0 until arr.length()) {
                        val asset = arr.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            found = asset.optString("browser_download_url", "")
                            break
                        }
                    }
                    found
                }.orEmpty()
                RemoteReleaseInfo(
                    versionCode = versionNum,
                    versionName = tag.removePrefix("v").removePrefix("V"),
                    downloadUrl = apkAssetUrl.ifBlank { htmlUrl },
                    changelog = obj.optString("body", "").take(600),
                    mandatory = false
                )
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseVersionCodeFromTag(tag: String, fallback: Int): Int {
        val nums = Regex("\\d+").findAll(tag).mapNotNull { it.value.toIntOrNull() }.toList()
        return when {
            nums.isEmpty() -> fallback
            nums.size == 1 -> nums[0]
            nums.size == 2 -> nums[0] * 100 + nums[1]
            else -> nums[0] * 10000 + nums[1] * 100 + nums[2].coerceAtMost(99)
        }
    }
}

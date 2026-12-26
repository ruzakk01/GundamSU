package me.bmax.apatch.util

import android.content.Context
import android.util.Log
import me.bmax.apatch.BuildConfig
import me.bmax.apatch.apApp
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException

private const val TAG = "UpdateChecker"
private const val CACHE_TTL_MS = 60 * 60 * 1000L
private const val ATTEMPTS = 2

/** Blocking; call from a background dispatcher. Returns an empty value when there is nothing to offer. */
fun checkNewVersion(): LatestVersionInfo {
    val repo = BuildConfig.GITHUB_REPO
    val cache = apApp.getSharedPreferences("update_cache", Context.MODE_PRIVATE)
    fun cached() = if (cache.getString("repo", null) != repo) LatestVersionInfo() else LatestVersionInfo(
        cache.getInt("code", 0),
        cache.getString("url", "").orEmpty(),
        cache.getString("changelog", "").orEmpty(),
    )

    val age = System.currentTimeMillis() - cache.getLong("time", 0L)
    if (age in 0 until CACHE_TTL_MS && cached().versionCode > 0) return cached()

    val request = Request.Builder()
        .url("https://api.github.com/repos/$repo/releases/latest")
        .header("Accept", "application/vnd.github+json")
        .build()

    repeat(ATTEMPTS) { attempt ->
        try {
            apApp.okhttpClient.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    cache.edit().clear().apply()
                    return LatestVersionInfo()
                }
                // Rate limit or server error: keep the last good answer.
                if (!response.isSuccessful) return cached()

                val json = JSONObject(response.body.string())
                val array = json.getJSONArray("assets")
                val assets = List(array.length()) { i ->
                    val asset = array.getJSONObject(i)
                    asset.getString("name") to asset.getString("browser_download_url")
                }
                val apk = ReleaseAssets.pick(assets, repo) ?: return LatestVersionInfo()
                val changelog = if (json.isNull("body")) "" else json.optString("body")
                cache.edit()
                    .putString("repo", repo)
                    .putInt("code", apk.versionCode)
                    .putString("url", apk.url)
                    .putString("changelog", changelog)
                    .putLong("time", System.currentTimeMillis())
                    .apply()
                return LatestVersionInfo(apk.versionCode, apk.url, changelog)
            }
        } catch (e: IOException) {
            Log.w(TAG, "update check failed (attempt ${attempt + 1})", e)
        } catch (e: org.json.JSONException) {
            Log.w(TAG, "invalid release response", e)
            return cached()
        }
    }
    return cached()
}

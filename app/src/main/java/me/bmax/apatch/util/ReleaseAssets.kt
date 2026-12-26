package me.bmax.apatch.util

/** Pure selection rules for release APKs, kept free of Android types so they can be tested. */
object ReleaseAssets {
    private val releaseApk = Regex("""^FishSU_(\d{1,9})_[A-Za-z0-9._-]*release[A-Za-z0-9._-]*\.apk$""")

    data class Apk(val versionCode: Int, val url: String)

    /** [assets] are (file name, download URL). Debug builds and other projects are rejected. */
    fun pick(assets: List<Pair<String, String>>, repo: String): Apk? {
        val prefix = "https://github.com/$repo/releases/download/"
        return assets.mapNotNull { (name, url) ->
            val code = releaseApk.matchEntire(name)?.groupValues?.get(1)?.toInt()
            if (code == null || !url.startsWith(prefix, ignoreCase = true)) null else Apk(code, url)
        }.maxByOrNull { it.versionCode }
    }
}

package nl.corunner.shared

import org.json.JSONObject

/** De nieuwste versie van een van de apps, zoals versie.json op de downloadpagina ze beschrijft. Die maakt tools/uitgeven.sh. */
class UpdateInfo(val code: Long, val name: String, val apk: String, val size: Int, val sha256: String) {
    companion object {
        private const val MAX_BYTES = 60_000_000

        /** Null als het bestand niet klopt, of ergens anders heen wijst dan naar de downloadpagina [repo]. De horloge-app staat bovenaan, de rest onder [part]. */
        fun parse(text: String, repo: String, part: String? = null): UpdateInfo? = runCatching {
            val o = JSONObject(text).let { if (part == null) it else it.getJSONObject(part) }
            UpdateInfo(o.getLong("versionCode"), o.getString("versionName"), o.getString("apk"), o.getInt("size"), o.getString("sha256").lowercase())
        }.getOrNull()?.takeIf {
            it.code > 0 && it.size in 1..MAX_BYTES && it.name.matches(Regex("[0-9.]{1,20}")) && it.sha256.matches(Regex("[0-9a-f]{64}")) &&
                it.apk.startsWith("$repo/releases/download/") && ".." !in it.apk
        }
    }
}

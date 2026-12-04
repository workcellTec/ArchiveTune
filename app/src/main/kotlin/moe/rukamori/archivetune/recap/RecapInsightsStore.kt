/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap

import android.content.Context
import com.google.common.collect.ImmutableList
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keeps the AI-written profile of a year on disk so it is written once and never changes again.
 * Only AI answers are stored; the local fallback text is never saved, so a failed call is retried later.
 */
@Singleton
class RecapInsightsStore @Inject constructor(@ApplicationContext private val context: Context) {
    /** Serialises "read, otherwise generate and save" so two screens cannot write two different texts. */
    internal val lock = Mutex()

    private fun file(year: Int) = File(File(context.filesDir, Directory), "insights-$year.json")

    suspend fun load(year: Int): RecapInsights.Ready? = withContext(Dispatchers.IO) {
        runCatching {
            val target = file(year)
            if (!target.isFile) return@runCatching null
            val json = JSONObject(target.readText())
            val profile = json.getString("profile").trim()
            val analysis = json.getString("analysis").trim()
            if (profile.isEmpty() || analysis.isEmpty()) return@runCatching null
            val array = json.optJSONArray("moods") ?: JSONArray()
            val moods = (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val label = item.optString("label").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                RecapMood(label, item.optInt("percent", 0).coerceIn(0, 100))
            }
            RecapInsights.Ready(profile, analysis, ImmutableList.copyOf(moods), generatedByAi = true)
        }.getOrNull()
    }

    /** Writes through a temporary file so a crash never leaves a half-written answer behind. */
    suspend fun save(year: Int, insights: RecapInsights.Ready) = withContext(Dispatchers.IO) {
        runCatching {
            val target = file(year)
            target.parentFile?.mkdirs()
            val json = JSONObject()
                .put("profile", insights.profile)
                .put("analysis", insights.analysis)
                .put("moods", JSONArray().apply {
                    insights.moods.forEach { put(JSONObject().put("label", it.label).put("percent", it.percent)) }
                })
            val temp = File(target.parentFile, "${target.name}.tmp")
            temp.writeText(json.toString())
            if (!temp.renameTo(target)) {
                target.delete()
                check(temp.renameTo(target))
            }
        }
        Unit
    }

    private companion object {
        const val Directory = "recap-insights"
    }
}

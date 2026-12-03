/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap.takeout

import android.util.JsonReader
import android.util.JsonToken
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.time.Instant

/** One music play found in a Google Takeout "YouTube Music" watch history. */
internal data class TakeoutPlay(
    val videoId: String,
    val title: String,
    val artist: String?,
    val channelId: String?,
    val at: Instant,
)

internal class TakeoutFormatException(val reason: TakeoutFailure) : IOException(reason.name)

internal enum class TakeoutFailure { NOT_JSON, NO_MUSIC, UNREADABLE }

/**
 * Streams a Takeout `watch-history.json` and keeps only YouTube Music plays.
 * Entries without a video link (removed videos), other products and malformed rows are ignored.
 */
internal object TakeoutParser {
    private const val MusicHeader = "YouTube Music"
    private val VideoId = Regex("""[?&]v=([A-Za-z0-9_-]{11})""")
    private val ChannelId = Regex("""/channel/([A-Za-z0-9_-]+)""")
    private val TopicSuffix = Regex("""\s*-\s*(Topic|Tópico|Thema|Sujet|Argomento|Onderwerp)\s*$""", RegexOption.IGNORE_CASE)
    private val WatchedPrefixes = listOf(
        "Watched ", "Assistiu a ", "Assistiu ", "Visto ", "Has visto ", "Viste ", "Vous avez regardé ",
        "Vous avez regardé : ", "Hai guardato ", "Angesehen: ", "Du har set ", "Je hebt gekeken naar ",
    )

    fun parse(input: InputStream): List<TakeoutPlay> {
        val buffered = input.buffered()
        buffered.mark(64 * 1024)
        val head = ByteArray(4096)
        val read = buffered.read(head).coerceAtLeast(0)
        val first = String(head, 0, read, Charsets.UTF_8).trimStart('﻿', ' ', '\n', '\r', '\t').firstOrNull()
        buffered.reset()
        if (first != '[') throw TakeoutFormatException(TakeoutFailure.NOT_JSON)
        // Skip a UTF-8 byte order mark if present; the JSON reader does not accept it.
        buffered.mark(8)
        val bom = ByteArray(3)
        if (buffered.read(bom) != 3 || bom[0] != 0xEF.toByte() || bom[1] != 0xBB.toByte() || bom[2] != 0xBF.toByte()) buffered.reset()

        val plays = ArrayList<TakeoutPlay>()
        try {
            JsonReader(InputStreamReader(buffered, Charsets.UTF_8)).use { reader ->
                reader.beginArray()
                while (reader.hasNext()) {
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    readEntry(reader)?.let(plays::add)
                }
                reader.endArray()
            }
        } catch (failure: TakeoutFormatException) {
            throw failure
        } catch (failure: IOException) {
            throw TakeoutFormatException(TakeoutFailure.UNREADABLE)
        } catch (failure: IllegalStateException) {
            throw TakeoutFormatException(TakeoutFailure.UNREADABLE)
        }
        if (plays.isEmpty()) throw TakeoutFormatException(TakeoutFailure.NO_MUSIC)
        plays.sortBy { it.at }
        return plays
    }

    private fun readEntry(reader: JsonReader): TakeoutPlay? {
        var header: String? = null
        var title: String? = null
        var url: String? = null
        var time: String? = null
        var artist: String? = null
        var channelUrl: String? = null
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "header" -> header = reader.stringOrNull()
                "title" -> title = reader.stringOrNull()
                "titleUrl" -> url = reader.stringOrNull()
                "time" -> time = reader.stringOrNull()
                "subtitles" -> {
                    if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                        reader.beginArray()
                        var index = 0
                        while (reader.hasNext()) {
                            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                                reader.skipValue()
                                continue
                            }
                            reader.beginObject()
                            var name: String? = null
                            var link: String? = null
                            while (reader.hasNext()) {
                                when (reader.nextName()) {
                                    "name" -> name = reader.stringOrNull()
                                    "url" -> link = reader.stringOrNull()
                                    else -> reader.skipValue()
                                }
                            }
                            reader.endObject()
                            if (index++ == 0) {
                                artist = name
                                channelUrl = link
                            }
                        }
                        reader.endArray()
                    } else reader.skipValue()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (header?.trim() != MusicHeader) return null
        val videoId = url?.let { VideoId.find(it)?.groupValues?.get(1) } ?: return null
        val instant = time?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
        val cleanTitle = title?.let(::stripWatched)?.trim().orEmpty()
        if (cleanTitle.isEmpty()) return null
        val cleanArtist = artist?.replace(TopicSuffix, "")?.trim()?.takeIf { it.isNotEmpty() }
        return TakeoutPlay(videoId, cleanTitle, cleanArtist, channelUrl?.let { ChannelId.find(it)?.groupValues?.get(1) }, instant)
    }

    private fun stripWatched(title: String): String {
        val prefix = WatchedPrefixes.firstOrNull { title.startsWith(it, ignoreCase = true) }
        return if (prefix == null) title else title.substring(prefix.length)
    }

    private fun JsonReader.stringOrNull(): String? =
        if (peek() == JsonToken.NULL) {
            nextNull()
            null
        } else if (peek() == JsonToken.STRING || peek() == JsonToken.NUMBER) nextString() else {
            skipValue()
            null
        }
}

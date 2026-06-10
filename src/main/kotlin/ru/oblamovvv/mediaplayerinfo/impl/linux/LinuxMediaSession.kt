package ru.oblamovvv.mediaplayerinfo.impl.linux

import ru.oblamovvv.mediaplayerinfo.IMediaSession
import ru.oblamovvv.mediaplayerinfo.MediaInfo
import ru.oblamovvv.mediaplayerinfo.impl.linux.dbus.Player
import org.freedesktop.dbus.DBusMap
import org.freedesktop.dbus.types.Variant
import java.net.URL

class LinuxMediaSession(private val dbus: Player, override val owner: String): IMediaSession {

    override val media: MediaInfo = generateMediaInfo()

    override fun play() {
        dbus.Play()
    }

    override fun pause() {
        dbus.Pause()
    }

    override fun playPause() {
        dbus.PlayPause()
    }

    override fun stop() {
        dbus.Stop()
    }

    override fun next() {
        dbus.Next()
    }

    override fun previous() {
        dbus.Previous()
    }

    private fun generateMediaInfo(): MediaInfo {
        // Everything here must be best-effort. A single weird player/tab must not break the whole list.
        return try {
            val metadata: Map<String, Any> = try {
                LinuxMediaPlayerInfo.getProperty<DBusMap<String, Any>>(owner, "Metadata")
            } catch (_: Exception) {
                emptyMap()
            }

            val playing = try {
                LinuxMediaPlayerInfo.getProperty<String>(owner, "PlaybackStatus") == "Playing"
            } catch (_: Exception) {
                false
            }

            val positionMicros = LinuxMediaPlayerInfo.getLongProperty(owner, "Position")
            val position = positionMicros / 1_000_000

            val durationMicros = extractLong(metadata["mpris:length"])
            val duration = durationMicros / 1_000_000

            val title = extractString(metadata["xesam:title"]) ?: "Unknown Title"
            val artist = extractArtist(metadata["xesam:artist"])

            val artwork = extractArtwork(metadata["mpris:artUrl"])

            MediaInfo(title, artist, artwork, position, duration, playing)
        } catch (_: Exception) {
            // Ultimate fallback so we never lose all sessions because of one player
            MediaInfo("Unknown Title", "Unknown Artist", ByteArray(0), 0, 0, false)
        }
    }

    private fun extractString(v: Any?): String? = when (v) {
        is String -> v
        is Variant<*> -> v.value?.toString()?.takeIf { it.isNotBlank() }
        else -> v?.toString()?.takeIf { it.isNotBlank() }
    }

    private fun extractLong(v: Any?): Long {
        fun toLongFlexible(x: Any?): Long {
            if (x == null) return 0L
            if (x is Number) return x.toLong()
            val s = x.toString()
            return s.toLongOrNull() ?: s.filter { it.isDigit() || it == '-' }.toLongOrNull() ?: 0L
        }
        return when (v) {
            is Number -> v.toLong()
            is Variant<*> -> toLongFlexible(v.value)
            else -> toLongFlexible(v)
        }
    }

    private fun extractArtist(v: Any?): String {
        val raw = when (v) {
            is Variant<*> -> v.value
            else -> v
        }
        return when (raw) {
            is String -> raw
            is List<*> -> raw.mapNotNull {
                when (it) {
                    is Variant<*> -> it.value?.toString()
                    else -> it?.toString()
                }
            }.filter { it.isNotBlank() }.joinToString(", ")
            else -> raw?.toString() ?: ""
        }.ifBlank { "Unknown Artist" }
    }

    private fun extractArtwork(v: Any?): ByteArray {
        val urlStr = extractString(v) ?: return ByteArray(0)
        return try {
            // file:// and https both supported by URL
            URL(urlStr).readBytes()
        } catch (_: Exception) {
            ByteArray(0)
        }
    }

}

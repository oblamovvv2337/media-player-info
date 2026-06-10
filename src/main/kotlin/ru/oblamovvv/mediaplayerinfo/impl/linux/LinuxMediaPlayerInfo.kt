package ru.oblamovvv.mediaplayerinfo.impl.linux

import ru.oblamovvv.mediaplayerinfo.IMediaSession
import ru.oblamovvv.mediaplayerinfo.MediaPlayerInfo
import ru.oblamovvv.mediaplayerinfo.impl.linux.dbus.Player
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.Properties


object LinuxMediaPlayerInfo: MediaPlayerInfo {

    private val conn = DBusConnectionBuilder.forSessionBus().build()
    private val dbus = conn.getRemoteObject("org.freedesktop.DBus", "/", DBus::class.java)

    override fun getMediaSessions(): List<IMediaSession> {
        val names = try {
            dbus.ListNames().filter { it.startsWith("org.mpris.MediaPlayer2.") }
        } catch (_: Exception) {
            return emptyList()
        }

        return names.mapNotNull { name ->
            val owner = name.removePrefix("org.mpris.MediaPlayer2.")
            try {
                // Check status first, before creating heavy session object
                val status = try {
                    getProperty<String>(owner, "PlaybackStatus")
                } catch (_: Exception) {
                    "Stopped"
                }
                if (status == "Stopped") return@mapNotNull null

                val player = conn.getRemoteObject(name, "/org/mpris/MediaPlayer2", Player::class.java)
                LinuxMediaSession(player, owner)
            } catch (_: Exception) {
                // One broken MPRIS provider (browser tab, crashed player, proxy issue, etc.) must not kill everything
                null
            }
        }
    }

    @Suppress("UNCHECKED_CAST", "NOTHING_TO_INLINE")
    internal inline fun <reified T> getProperty(owner: String, property: String): T {
        val properties = conn.getRemoteObject("org.mpris.MediaPlayer2.${owner}", "/org/mpris/MediaPlayer2", Properties::class.java)
        return properties.Get("org.mpris.MediaPlayer2.Player", property) as T
    }

    internal fun getAnyProperty(owner: String, property: String): Any? {
        return try {
            val properties = conn.getRemoteObject("org.mpris.MediaPlayer2.${owner}", "/org/mpris/MediaPlayer2", Properties::class.java)
            @Suppress("UNCHECKED_CAST")
            properties.Get("org.mpris.MediaPlayer2.Player", property) as Any?
        } catch (_: Exception) {
            null
        }
    }

    internal fun getLongProperty(owner: String, property: String): Long {
        fun toLongFlexible(x: Any?): Long {
            if (x == null) return 0L
            if (x is Number) return x.toLong()
            // dbus-java uses its own UInt64/Int64 etc wrappers for MPRIS Position (x) and length
            val s = x.toString()
            return s.toLongOrNull() ?: s.filter { it.isDigit() || it == '-' }.toLongOrNull() ?: 0L
        }

        // Several typed Get attempts because dbus-java unmarshalling of 64-bit integers
        // (and Variants) can be sensitive to the requested type. Original Double hack worked for many players.
        for (type in listOf("Any", "Double", "Long", "Number", "raw")) {
            try {
                val v: Any? = when (type) {
                    "Any" -> getProperty<Any>(owner, property)
                    "Double" -> getProperty<Double>(owner, property)
                    "Long" -> getProperty<Long>(owner, property)
                    "Number" -> getProperty<Number>(owner, property)
                    else -> getAnyProperty(owner, property)
                }
                if (v != null) {
                    val n = when (v) {
                        is Number -> v.toLong()
                        is org.freedesktop.dbus.types.Variant<*> -> toLongFlexible(v.value)
                        else -> toLongFlexible(v)
                    }
                    return n
                }
            } catch (_: Exception) {
                // try next unmarshal strategy
            }
        }
        return 0L
    }

}

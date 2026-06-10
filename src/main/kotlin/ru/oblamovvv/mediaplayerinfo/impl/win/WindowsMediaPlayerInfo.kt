package ru.oblamovvv.mediaplayerinfo.impl.win

import ru.oblamovvv.mediaplayerinfo.IMediaSession
import ru.oblamovvv.mediaplayerinfo.MediaPlayerInfo
import java.nio.file.Files

object WindowsMediaPlayerInfo: MediaPlayerInfo {

    init {
        val nativePath = System.getProperty("mediaplayerinfo.native.path")
        if (nativePath != null) {
            System.load(nativePath)
        } else {
            val dllFile = Files.createTempDirectory("mediaplayerinfo-").resolve("MediaPlayerInfo.dll").toFile()
            val resource = javaClass.getResourceAsStream("/mediaplayerinfo/natives/win/MediaPlayerInfo.dll")
                ?: error("Bundled Windows native library is missing. Set -Dmediaplayerinfo.native.path=/path/to/MediaPlayerInfo.dll for local testing.")
            dllFile.writeBytes(resource.readAllBytes())
            System.load(dllFile.canonicalPath)
        }
    }

    external override fun getMediaSessions(): List<IMediaSession>

}

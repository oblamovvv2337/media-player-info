package ru.oblamovvv.mediaplayerinfo.impl.win

import ru.oblamovvv.mediaplayerinfo.IMediaSession
import ru.oblamovvv.mediaplayerinfo.MediaInfo

class WindowsMediaSession(
    override val media: MediaInfo,
    override val owner: String,
    private val sessionId: String
) : IMediaSession {

    external override fun play()
    external override fun pause()
    external override fun playPause()
    external override fun stop()
    external override fun next()
    external override fun previous()

}

package ru.oblamovvv.mediaplayerinfo.impl

import ru.oblamovvv.mediaplayerinfo.IMediaSession
import ru.oblamovvv.mediaplayerinfo.MediaPlayerInfo

object DummyMediaPlayerInfo: MediaPlayerInfo {

    override fun getMediaSessions() = emptyList<IMediaSession>()

}

import ru.oblamovvv.mediaplayerinfo.MediaPlayerInfo

fun main() {
    MediaPlayerInfo.getMediaSessions().forEach { session ->
        println(session.media)
    }
}

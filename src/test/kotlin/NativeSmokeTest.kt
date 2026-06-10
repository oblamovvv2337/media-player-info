import ru.oblamovvv.mediaplayerinfo.MediaPlayerInfo
import java.io.File

fun main() {
    val nativePath = System.getProperty("mediaplayerinfo.native.path")
    if (nativePath.isNullOrBlank()) {
        println("nativePath=<bundled jar resource>")
    } else {
        val dll = File(nativePath)
        require(dll.isFile) { "Native DLL does not exist: ${dll.absolutePath}" }
        println("nativePath=${dll.absolutePath}")
    }

    repeat(50) { iteration ->
        val sessions = MediaPlayerInfo.getMediaSessions()
        println("iteration=${iteration + 1} sessions=${sessions.size}")
        sessions.forEachIndexed { index, session ->
            println("  #$index owner=${session.owner} media=${session.media}")
        }
        Thread.sleep(100)
    }
}

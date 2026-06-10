import ru.oblamovvv.mediaplayerinfo.IMediaSession;
import ru.oblamovvv.mediaplayerinfo.MediaInfo;
import ru.oblamovvv.mediaplayerinfo.MediaPlayerInfo;

import java.util.List;

public final class JavaJarSmokeTest {
    private JavaJarSmokeTest() {
    }

    public static void main(String[] args) {
        List<IMediaSession> sessions = MediaPlayerInfo.Instance.getMediaSessions();
        System.out.println("sessions=" + sessions.size());

        for (int i = 0; i < sessions.size(); i++) {
            IMediaSession session = sessions.get(i);
            MediaInfo media = session.getMedia();
            System.out.println("#" + i + " owner=" + session.getOwner());
            System.out.println("  title=" + media.getTitle());
            System.out.println("  artist=" + media.getArtist());
            System.out.println("  position=" + media.getPosition() + "/" + media.getDuration());
            System.out.println("  playing=" + media.getPlaying());
        }
    }
}

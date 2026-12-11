package app.gumtv;

/** One video file inside a purchase. */
final class Video {
    final String id;
    final String title;
    String thumb = "";
    long durationSec;
    /** Where Gumroad says you stopped, and when (epoch ms); 0 when never watched. */
    long remotePosSec;
    long remoteTime;

    Video(String id, String title) {
        this.id = id;
        this.title = title;
    }
}

package app.gumtv;

/** One video or audio file inside a purchase. */
final class Video {
    final String id;
    final String title;
    /** Audio has no stream page: its link is asked for separately. */
    boolean audio;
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

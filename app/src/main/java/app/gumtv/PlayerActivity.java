package app.gumtv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.CookieManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.ForwardingPlayer;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.HttpUtil;
import androidx.media3.datasource.TransferListener;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.text.DefaultSubtitleParserFactory;
import androidx.media3.extractor.text.SubtitleExtractor;
import androidx.media3.ui.PlayerView;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** Plays a purchase's videos and audio one after another, remembering where you stopped. */
@androidx.annotation.OptIn(markerClass = UnstableApi.class)
public class PlayerActivity extends Activity {
    private static final long SAVE_EVERY_MS = 10_000;
    private static final int CONTROLS_MS = 4000;
    private static final int BUFFER_BYTES = 48 << 20;
    private static final int RELOADS = 2;
    private static final java.util.concurrent.Executor uploads = java.util.concurrent.Executors.newSingleThreadExecutor();
    private Store.Watched lastSaved;
    private final Handler main = new Handler(Looper.getMainLooper());
    private ExoPlayer player;
    private DataSource.Factory data;
    private PlayerView view;
    private TextView titleView, hint;
    private Ui.Status status;
    private String token, fileId, product, thumb;
    private volatile Content content;
    private List<Video> videos = new ArrayList<>();
    private boolean audio, coverAsked;
    private int index = -1;
    private Gumroad.Watch watch;
    /** 0: best stream with captions, 1: without captions, 2: the original file. */
    private int attempt;
    private int request;
    /** Fresh links are being asked for; the player is empty meanwhile. */
    private boolean loading;
    /** Where playback failed (ms), to go on from there; -1 when it didn't. */
    private long failedAt = -1;
    /** Fresh links tried since playback last got past a failure. */
    private int reloads;
    /** Set once playback of this video has really begun, so a failed start can't overwrite the saved place. */
    private boolean started;
    /** "Start over" was chosen: ignore the saved place until this video has begun. */
    private boolean startOver;

    /** What the place and the stills are kept under: the purchase's token, also when the player was given an address. */
    static String token(String given, Content opened) {
        return opened.token.isEmpty() ? given : opened.token;
    }

    /** token is the purchase's, or the address of the page the file is on (see Gumroad.opened). */
    static void open(Context c, String token, String fileId, String product, String thumb, boolean startOver) {
        c.startActivity(new Intent(c, PlayerActivity.class).putExtra("token", token).putExtra("file", fileId)
                .putExtra("product", product).putExtra("thumb", thumb).putExtra("startOver", startOver));
    }

    /**
     * Plays a video; one that's part-way through asks first whether to continue or start again. opening runs when
     * the player really opens: the question can be closed without an answer.
     */
    static void ask(Activity a, String token, String fileId, String product, String thumb, String title, long pos, long duration, Runnable opening) {
        ask(pos, duration, opening, startOver -> open(a, token, fileId, product, thumb, startOver), play -> new Sheet(a, title)
                .row("▶  Continue", "From " + Parse.clock(pos), () -> play.accept(false))
                .row("⏮  Start from the beginning", "", () -> play.accept(true))
                .show());
    }

    /** The same, with the opening and the question left to the caller. */
    static void ask(long pos, long duration, Runnable opening, Consumer<Boolean> open, Consumer<Consumer<Boolean>> question) {
        Consumer<Boolean> play = startOver -> {
            opening.run();
            open.accept(startOver);
        };
        if (pos <= 0 || Parse.finished(pos, duration)) play.accept(false);
        else question.accept(play);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = getIntent();
        token = i.getStringExtra("token");
        fileId = b != null && b.getString("file") != null ? b.getString("file") : i.getStringExtra("file");
        product = i.getStringExtra("product");
        thumb = i.getStringExtra("thumb");
        startOver = b == null && i.getBooleanExtra("startOver", false);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        view = new PlayerView(this);
        view.setShowSubtitleButton(true);
        view.setControllerShowTimeoutMs(CONTROLS_MS);
        view.setControllerAutoShow(false);
        root.addView(view, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));

        titleView = Ui.line(this, 20, Ui.TEXT, true, 2);
        titleView.setPadding(Ui.dp(this, 40), Ui.dp(this, 26), Ui.dp(this, 40), Ui.dp(this, 26));
        titleView.setShadowLayer(8, 0, 0, 0xFF000000);
        titleView.setVisibility(View.GONE);
        root.addView(titleView, new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.TOP));
        view.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) titleView::setVisibility);

        hint = Ui.text(this, "", 18, Ui.TEXT, true);
        hint.setBackground(Ui.box(0xCC000000, Ui.dp(this, 8), 0, 0));
        hint.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        hint.setVisibility(View.GONE);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hp.bottomMargin = Ui.dp(this, 50);
        root.addView(hint, hp);
        status = new Ui.Status(this, root);
        setContentView(root);
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    protected void onStart() {
        super.onStart();
        Stills.playing(true);
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory().setUserAgent(Http.UA);
        data = () -> new Links(http.createDataSource());
        player = new ExoPlayer.Builder(this)
                .setLoadControl(loadControl())
                .setMediaSourceFactory(new DefaultMediaSourceFactory(this, new DefaultExtractorsFactory()
                        .setConstantBitrateSeekingEnabled(true)).setDataSourceFactory(data))
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                .setHandleAudioBecomingNoisy(true)
                .setSeekBackIncrementMs(10_000)
                .setSeekForwardIncrementMs(10_000)
                .build();
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY) {
                    started = true;
                    startOver = false;
                    status.hide();
                    view.setShowBuffering(spinner(started));
                }
                keepAwake();
                if (over(state, player.getMediaItemCount())) ended();
            }

            @Override
            public void onPlayWhenReadyChanged(boolean play, int reason) {
                keepAwake();
            }

            @Override
            public void onIsPlayingChanged(boolean playing) {
                if (!playing && player != null && paused(player.getPlaybackState(), player.getPlayWhenReady())) save();
            }

            @Override
            public void onPlaybackParametersChanged(PlaybackParameters p) {
                Store.prefs().edit().putFloat(speed(), p.speed).apply();
            }

            @Override
            public void onPlayerError(PlaybackException e) {
                if (started) {
                    save();
                    long at = player.getCurrentPosition();
                    if (gotPast(failedAt, at)) reloads = 0;
                    failedAt = at;
                }
                if (reload(started, e.errorCode, reloads)) {
                    reloads++;
                    load(false);
                    return;
                }
                int next = fallback(attempt, !watch.stream.captions.isEmpty(), !watch.stream.hls.isEmpty(), !watch.stream.file.isEmpty());
                if (next >= 0) {
                    attempt = next;
                    load(false);
                } else {
                    failed("This can't be played", e.getErrorCodeName().replace("ERROR_CODE_", "").replace('_', ' ').toLowerCase(java.util.Locale.US));
                }
            }
        });
        view.setPlayer(new Skipping(player));
        main.postDelayed(saver, SAVE_EVERY_MS);
        play(fileId);
    }

    /** Saves before the screen behind comes back, so its Continue button is right. */
    @Override
    protected void onPause() {
        save();
        super.onPause();
    }

    @Override
    protected void onStop() {
        request++;
        main.removeCallbacksAndMessages(null);
        view.setPlayer(null);
        player.release();
        player = null;
        Stills.playing(false);
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putString("file", fileId);
    }

    private final Runnable saver = new Runnable() {
        @Override
        public void run() {
            if (player != null && player.isPlaying()) save();
            main.postDelayed(this, SAVE_EVERY_MS);
        }
    };

    private void play(String id) {
        lastSaved = null;
        fileId = id;
        attempt = 0;
        reloads = 0;
        failedAt = -1;
        load(true);
    }

    /** Asks for fresh links each time, because Gumroad's expire. Without play, a paused video stays paused. */
    private void load(boolean play) {
        final int r = ++request;
        final String id = fileId;
        started = false;
        loading = true;
        player.stop();
        player.clearMediaItems();
        if (play) player.setPlayWhenReady(true);
        view.setShowBuffering(spinner(started));
        status.loading();
        keepAwake();
        App.run(this, () -> {
            if (content == null) content = Gumroad.opened(token, id, product);
            return Gumroad.watch(content, id);
        }, (w, err) -> {
            if (r != request || player == null) return;
            loading = false;
            if (err != null) {
                failed("Can't play this", App.explain(err));
                return;
            }
            token = token(token, content);
            watch = w;
            videos = content.playlist(id, Filter.now());
            index = Content.indexOf(videos, id);
            titleView.setText(index >= 0 ? videos.get(index).title : product);
            boolean before = audio;
            audio(index >= 0 && videos.get(index).audio);
            Parse.Stream s = w.stream;
            boolean hls = !s.hls.isEmpty() && (attempt < 2 || s.file.isEmpty());
            Uri base = Uri.parse(Gumroad.BASE);
            MediaItem.Builder item = new MediaItem.Builder().setUri(absolute(base, hls ? s.hls : s.file));
            if (hls) item.setMimeType(MimeTypes.APPLICATION_M3U8);
            List<MediaItem.SubtitleConfiguration> captions = new ArrayList<>();
            if (attempt == 0) for (String[] t : s.captions)
                captions.add(new MediaItem.SubtitleConfiguration.Builder(Uri.parse(absolute(base, t[0])))
                        .setMimeType(MimeTypes.TEXT_VTT).setLabel(t[1].isEmpty() ? "Captions" : t[1]).build());
            long pos = index >= 0 ? Store.position(videos.get(index)) : 0;
            long length = index >= 0 ? Store.duration(videos.get(index)) : 0;
            if (index < 0) {
                Store.Watched local = Store.get(id);
                if (local != null) {
                    pos = local.pos;
                    length = local.duration;
                }
            }
            long from = from(failedAt, startOver, pos, length);
            if (hls) player.setMediaSource(hls(item.build(), captions), from);
            else player.setMediaItem(item.setSubtitleConfigurations(captions).build(), from);
            if (from >= 1000) say("Continuing from " + Parse.clock(from / 1000), 3500);
            player.prepare();
            if (!audio) view.requestFocus();
            else if (!before) view.findViewById(androidx.media3.ui.R.id.exo_play_pause).requestFocus(); // from then on it stays where it's put
        });
    }

    /** Music shouldn't play at the speed chosen for a course. */
    private String speed() {
        return audio ? "speed_audio" : "speed";
    }

    /** Audio has nothing to watch, so its cover and the controls stay on the screen. */
    private void audio(boolean now) {
        audio = now;
        player.setPlaybackParameters(new PlaybackParameters(Store.prefs().getFloat(speed(), 1f)));
        int timeout = now ? 0 : CONTROLS_MS;
        if (view.getControllerShowTimeoutMs() != timeout) {
            view.setControllerShowTimeoutMs(timeout);
            if (!now) view.hideController();
        }
        if (!now) return;
        view.showController();
        if (coverAsked || thumb == null || thumb.isEmpty()) return;
        coverAsked = true;
        App.run(this, () -> ImageLoader.read(thumb, Ui.dp(this, 400)), (cover, err) -> {
            if (cover != null) view.setDefaultArtwork(new BitmapDrawable(getResources(), cover));
        });
    }

    /** The stream with its captions, minus the empty "Unknown" captions the library otherwise lists for every stream. */
    private MediaSource hls(MediaItem item, List<MediaItem.SubtitleConfiguration> captions) {
        MediaSource video = new HlsMediaSource.Factory(data).setExtractorFactory(new DefaultHlsExtractorFactory(0, false)).createMediaSource(item);
        if (captions.isEmpty()) return video;
        MediaSource[] all = new MediaSource[captions.size() + 1];
        all[0] = video;
        for (int i = 0; i < captions.size(); i++) {
            MediaItem.SubtitleConfiguration c = captions.get(i);
            Format f = new Format.Builder().setId("captions" + i).setSampleMimeType(c.mimeType).setLabel(c.label).build();
            all[i + 1] = new ProgressiveMediaSource.Factory(data, () -> new Extractor[]{new SubtitleExtractor(new DefaultSubtitleParserFactory().create(f), f)})
                    .createMediaSource(MediaItem.fromUri(c.uri));
        }
        return new MergingMediaSource(all);
    }

    private static String absolute(Uri base, String link) {
        return link.startsWith("/") ? base + link : link;
    }

    private void failed(String what, String why) {
        keepAwake();
        status.message(what, why, "Try again", (Runnable) () -> play(fileId), "Go back", (Runnable) this::finish);
    }

    private void ended() {
        save();
        int next = beside(videos, fileId, 1);
        if (next >= 0) play(videos.get(next).id);
        else finish();
    }

    private void save() {
        if (player == null || !started || watch == null) return;
        long duration = player.getDuration() == C.TIME_UNSET ? 0 : player.getDuration() / 1000;
        long pos = player.getPlaybackState() == Player.STATE_ENDED ? duration : player.getCurrentPosition() / 1000;
        if (pos < 3) return;
        final long at = Parse.finished(pos, duration) ? duration : pos;
        if (lastSaved != null && lastSaved.unchanged(at, duration)) return;
        Store.Watched w = new Store.Watched();
        w.fileId = fileId;
        w.token = token;
        w.product = product;
        w.title = index >= 0 ? videos.get(index).title : product;
        w.thumb = index >= 0 && !videos.get(index).thumb.isEmpty() ? videos.get(index).thumb : thumb;
        w.pos = at;
        w.duration = duration;
        w.audio = audio;
        w.time = System.currentTimeMillis();
        Store.save(w);
        lastSaved = w;
        final Gumroad.Watch current = watch;
        uploads.execute(Session.bind(() -> {
            // A newer save or sign-out supersedes queued work.
            if (Store.get(w.fileId) != w) return;
            try {
                Gumroad.savePosition(current, w.fileId, at, w.time);
            } catch (Exception ignored) { // it's kept on this TV either way
            }
        }));
    }

    private void skip(int by) {
        int i = beside(videos, fileId, by);
        if (i < 0) return;
        save();
        startOver = false; // that was asked for the file that was picked
        play(videos.get(i).id);
    }

    private void seek(long by) {
        long d = player.getDuration();
        long to = Math.max(0, player.getCurrentPosition() + by);
        if (d != C.TIME_UNSET) to = Math.min(to, Math.max(0, d - 1000));
        player.seekTo(to);
        say((by < 0 ? "◀◀  " : "▶▶  ") + Parse.clock(to / 1000) + (d == C.TIME_UNSET ? "" : " / " + Parse.clock(d / 1000)), 1200);
    }

    private void say(String s, long ms) {
        hint.setText(s);
        hint.setVisibility(View.VISIBLE);
        main.removeCallbacks(hideHint);
        main.postDelayed(hideHint, ms);
    }

    private final Runnable hideHint = () -> hint.setVisibility(View.GONE);

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (player == null) return super.dispatchKeyEvent(e);
        if (loading && waits(k)) return true;
        if (status.getVisibility() == View.VISIBLE) return super.dispatchKeyEvent(e);
        if (k == KeyEvent.KEYCODE_BACK && !audio && view.isControllerFullyVisible()) {
            if (!down) view.hideController();
            return true;
        }
        if (k == KeyEvent.KEYCODE_MEDIA_NEXT || k == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
            if (down && e.getRepeatCount() == 0) skip(k == KeyEvent.KEYCODE_MEDIA_NEXT ? 1 : -1);
            return true;
        }
        boolean back = k == KeyEvent.KEYCODE_MEDIA_REWIND, forward = k == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
        if (!view.isControllerFullyVisible()) {
            back |= k == KeyEvent.KEYCODE_DPAD_LEFT;
            forward |= k == KeyEvent.KEYCODE_DPAD_RIGHT;
        }
        if (back || forward) {
            // Holding the key goes faster.
            if (down) seek((back ? -1 : 1) * (e.getRepeatCount() > 20 ? 60_000L : e.getRepeatCount() > 5 ? 30_000L : 10_000L));
            return true;
        }
        return super.dispatchKeyEvent(e) || view.dispatchKeyEvent(e);
    }

    /**
     * What the controls are told. They redraw the time every second, even while it stands still, unless the player is
     * idle; and from idle their play button prepares the player, which does nothing to one that's ready, and plays.
     */
    static int shownState(int state, boolean play) {
        return state == Player.STATE_READY && !play ? Player.STATE_IDLE : state;
    }

    /** Keys that do nothing while a file's links load: they would bring up the controls of a player with nothing in it. */
    static boolean waits(int key) {
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_MEDIA_PLAY: case KeyEvent.KEYCODE_MEDIA_PAUSE: case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_REWIND: case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                return true;
            default:
                return false;
        }
    }

    /** Whether a file has played to its end. An empty player says so too when it's prepared. */
    static boolean over(int state, int items) {
        return state == Player.STATE_ENDED && items > 0;
    }

    /** Whether playing stopped at a place worth saving, not just to buffer after a seek. The end is saved by ended(). */
    static boolean paused(int state, boolean play) {
        return state != Player.STATE_ENDED && !(state == Player.STATE_BUFFERING && play);
    }

    private void keepAwake() {
        view.setKeepScreenOn(awake(loading, player.getPlaybackState(), player.getPlayWhenReady()));
    }

    /** A paused video or a message lets the TV go to sleep. */
    static boolean awake(boolean loading, int state, boolean play) {
        return loading || play && (state == Player.STATE_BUFFERING || state == Player.STATE_READY);
    }

    /** Until a file has begun, the loading message has the only spinner. */
    static int spinner(boolean started) {
        return started ? PlayerView.SHOW_BUFFERING_WHEN_PLAYING : PlayerView.SHOW_BUFFERING_NEVER;
    }

    /** The place in the list before or after a file, or -1. Counted from the file asked for last, even while it loads. */
    static int beside(List<Video> videos, String id, int by) {
        int at = Content.indexOf(videos, id);
        return at < 0 || at + by < 0 || at + by >= videos.size() ? -1 : at + by;
    }

    /** Links expire while a video is paused: one that was playing gets fresh ones before anything else is tried. */
    static boolean reload(boolean started, int error, int reloads) {
        return started && reloads < RELOADS && error >= PlaybackException.ERROR_CODE_IO_UNSPECIFIED
                && error < PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED;
    }

    /** Whether a failure (ms) is somewhere else than the one before. */
    static boolean gotPast(long before, long now) {
        return Math.abs(now - before) > 30_000;
    }

    /** The next attempt that plays something else than this one did, or -1. */
    static int fallback(int attempt, boolean captions, boolean hls, boolean file) {
        if (attempt == 0 && captions) return 1;
        return attempt < 2 && hls && file ? 2 : -1;
    }

    /** Where to begin (ms): where playback failed, else the saved place (seconds) unless that's the end. */
    static long from(long failedAt, boolean startOver, long pos, long length) {
        if (failedAt >= 0) return failedAt;
        return startOver || Parse.finished(pos, length) ? 0 : pos * 1000;
    }

    /** The library's own limit is about 144 MB, too much for a small TV box. */
    static DefaultLoadControl loadControl() {
        return new DefaultLoadControl.Builder().setTargetBufferBytes(BUFFER_BYTES).build();
    }

    /** Follows redirects for as long as the addresses have cookies. Each gets only its own; the answer is null when the last has none. */
    static Http.End follow(String address, String range, UnaryOperator<String> cookies, Http.Ask net) throws IOException {
        return Http.follow(address, 8, url -> {
            String own = cookies.apply(url.toString());
            if (own == null) return null;
            HttpURLConnection c = net.of(url);
            c.setRequestProperty("Cookie", own);
            if (range != null) c.setRequestProperty("Range", range);
            return c;
        }, (c, url) -> {});
    }

    /**
     * Gumroad's playlist and captions need the session, and may redirect to file storage, which mustn't get it. The
     * library's own source sends the same headers to every address, so it only opens those without cookies.
     */
    private static final class Links implements DataSource {
        private final DataSource files;
        private final Told told = new Told();
        private boolean elsewhere;
        private HttpURLConnection connection;
        private InputStream in;
        private DataSpec spec;
        private Uri uri;
        private long left;

        Links(DataSource files) {
            this.files = files;
        }

        /** Whichever of the two reads the bytes tells the speed meter. */
        @Override
        public void addTransferListener(TransferListener l) {
            files.addTransferListener(l);
            told.listeners.add(l);
        }

        @Override
        public long open(DataSpec asked) throws IOException {
            spec = asked;
            try {
                Http.End end = follow(asked.uri.toString(), HttpUtil.buildRangeRequestHeader(asked.position, asked.length),
                        CookieManager.getInstance()::getCookie, Http::connect);
                uri = Uri.parse(end.url().toString());
                connection = end.answer();
                elsewhere = connection == null;
                if (!elsewhere) return read(connection.getResponseCode());
            } catch (HttpDataSource.HttpDataSourceException e) {
                throw e;
            } catch (IOException e) {
                throw HttpDataSource.HttpDataSourceException.createForIOException(e, asked, HttpDataSource.HttpDataSourceException.TYPE_OPEN);
            }
            return files.open(asked.withUri(uri));
        }

        private long read(int code) throws IOException {
            if (code < 200 || code > 299)
                throw new HttpDataSource.InvalidResponseCodeException(code, connection.getResponseMessage(), null, connection.getHeaderFields(), spec, new byte[0]);
            in = connection.getInputStream();
            told.start(this, spec);
            long skip = code == 200 ? spec.position : 0; // it sent the whole file
            long length = HttpUtil.getContentLength(connection.getHeaderField("Content-Length"), connection.getHeaderField("Content-Range"));
            left = spec.length != C.LENGTH_UNSET ? spec.length : length != C.LENGTH_UNSET ? length - skip : C.LENGTH_UNSET;
            while (skip > 0) {
                long n = in.skip(skip);
                if (n <= 0 && in.read() < 0) throw new EOFException();
                skip -= Math.max(1, n);
            }
            return left;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (elsewhere) return files.read(buffer, offset, length);
            if (length == 0) return 0;
            if (left == 0) return C.RESULT_END_OF_INPUT;
            try {
                int n = in.read(buffer, offset, left == C.LENGTH_UNSET ? length : (int) Math.min(length, left));
                if (n < 0) return C.RESULT_END_OF_INPUT;
                told.bytes(n);
                if (left != C.LENGTH_UNSET) left -= n;
                return n;
            } catch (IOException e) {
                throw HttpDataSource.HttpDataSourceException.createForIOException(e, spec, HttpDataSource.HttpDataSourceException.TYPE_READ);
            }
        }

        @Override
        public Uri getUri() {
            return elsewhere ? files.getUri() : uri;
        }

        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return elsewhere ? files.getResponseHeaders() : connection == null ? Collections.emptyMap() : connection.getHeaderFields();
        }

        @Override
        public void close() throws IOException {
            if (elsewhere) files.close();
            if (connection != null) connection.disconnect();
            told.end();
            elsewhere = false;
            connection = null;
            in = null;
            uri = null;
        }
    }

    /** Tells the speed meter what a source reads over a connection of its own, as the library's sources do. */
    static final class Told {
        final List<TransferListener> listeners = new ArrayList<>(1);
        private DataSource source;
        private DataSpec spec;

        void start(DataSource source, DataSpec spec) {
            this.source = source;
            this.spec = spec;
            for (TransferListener l : listeners) {
                l.onTransferInitializing(source, spec, true);
                l.onTransferStart(source, spec, true);
            }
        }

        void bytes(int n) {
            if (source != null) for (TransferListener l : listeners) l.onBytesTransferred(source, spec, true, n);
        }

        /** Once for each start: a source is closed whether or not it opened. */
        void end() {
            if (source == null) return;
            for (TransferListener l : listeners) l.onTransferEnd(source, spec, true);
            source = null;
        }
    }

    /** Points the controller's next and previous buttons at the purchase's other files. */
    private final class Skipping extends ForwardingPlayer {
        Skipping(Player p) {
            super(p);
        }

        @Override
        public int getPlaybackState() {
            return shownState(super.getPlaybackState(), getPlayWhenReady());
        }

        /** The play button prepares an idle player, but an empty one would only report that it has ended. */
        @Override
        public void prepare() {
            if (getMediaItemCount() > 0) super.prepare();
        }

        @Override
        public Commands getAvailableCommands() {
            return super.getAvailableCommands().buildUpon()
                    .addIf(COMMAND_SEEK_TO_NEXT, beside(videos, fileId, 1) >= 0)
                    .addIf(COMMAND_SEEK_TO_PREVIOUS, beside(videos, fileId, -1) >= 0).build();
        }

        @Override
        public boolean isCommandAvailable(int c) {
            if (c == COMMAND_SEEK_TO_NEXT) return beside(videos, fileId, 1) >= 0;
            if (c == COMMAND_SEEK_TO_PREVIOUS) return beside(videos, fileId, -1) >= 0;
            return super.isCommandAvailable(c);
        }

        @Override
        public void seekToNext() {
            skip(1);
        }

        @Override
        public void seekToPrevious() {
            skip(-1);
        }
    }
}

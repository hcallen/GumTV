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
import android.view.WindowManager;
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
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.ResolvingDataSource;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Plays a purchase's videos and audio one after another, remembering where you stopped. */
@androidx.annotation.OptIn(markerClass = UnstableApi.class)
public class PlayerActivity extends Activity {
    private static final long SAVE_EVERY_MS = 10_000;
    private static final int CONTROLS_MS = 4000;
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
    /** Set once playback of this video has really begun, so a failed start can't overwrite the saved place. */
    private boolean started;
    /** "Start over" was chosen: ignore the saved place until this video has begun. */
    private boolean startOver;

    static void open(Context c, String token, String fileId, String product, String thumb) {
        open(c, token, fileId, product, thumb, false);
    }

    static void open(Context c, String token, String fileId, String product, String thumb, boolean startOver) {
        c.startActivity(new Intent(c, PlayerActivity.class).putExtra("token", token).putExtra("file", fileId)
                .putExtra("product", product).putExtra("thumb", thumb).putExtra("startOver", startOver));
    }

    /** Plays a video; one that's part-way through asks first whether to continue or start again. */
    static void ask(Activity a, String token, String fileId, String product, String thumb, String title, long pos, long duration) {
        if (pos <= 0 || Parse.finished(pos, duration)) {
            open(a, token, fileId, product, thumb);
            return;
        }
        new Sheet(a, title)
                .row("▶  Continue", "From " + Parse.clock(pos), () -> open(a, token, fileId, product, thumb, false))
                .row("⏮  Start from the beginning", "", () -> open(a, token, fileId, product, thumb, true))
                .show();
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
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        view = new PlayerView(this);
        view.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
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
        // Gumroad's playlist and captions need the session; the video files are on other hosts and get no cookies.
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory().setUserAgent(Http.UA);
        data = new ResolvingDataSource.Factory(http, spec -> {
            String cookies = CookieManager.getInstance().getCookie(spec.uri.toString());
            return cookies == null ? spec : spec.withAdditionalHeaders(Collections.singletonMap("Cookie", cookies));
        });
        player = new ExoPlayer.Builder(this)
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
                }
                if (state == Player.STATE_ENDED) ended();
            }

            @Override
            public void onIsPlayingChanged(boolean playing) {
                if (!playing && player != null && player.getPlaybackState() != Player.STATE_ENDED) save();
            }

            @Override
            public void onPlaybackParametersChanged(PlaybackParameters p) {
                Store.prefs().edit().putFloat(speed(), p.speed).apply();
            }

            @Override
            public void onPlayerError(PlaybackException e) {
                if (attempt < 2) {
                    attempt++;
                    load();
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
        load();
    }

    /** Asks for fresh links each time, because Gumroad's expire. */
    private void load() {
        final int r = ++request;
        final String id = fileId;
        started = false;
        player.stop();
        player.clearMediaItems();
        status.loading();
        App.run(this, () -> {
            if (content == null) content = Gumroad.cached(token, product);
            return Gumroad.watch(content, id);
        }, (w, err) -> {
            if (r != request || player == null) return;
            if (err != null) {
                failed("Can't play this", App.explain(err));
                return;
            }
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
            if (startOver || Parse.finished(pos, length)) pos = 0;
            if (hls) player.setMediaSource(hls(item.build(), captions), pos * 1000);
            else player.setMediaItem(item.setSubtitleConfigurations(captions).build(), pos * 1000);
            if (pos > 0) say("Continuing from " + Parse.clock(pos), 3500);
            player.prepare();
            player.play();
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
        status.message(what, why, "Try again", (Runnable) () -> play(fileId), "Go back", (Runnable) this::finish);
    }

    private void ended() {
        save();
        if (index >= 0 && index + 1 < videos.size()) play(videos.get(index + 1).id);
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

    private void skipTo(int i) {
        if (i < 0 || i >= videos.size()) return;
        save();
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
        if (player == null || status.getVisibility() == View.VISIBLE) return super.dispatchKeyEvent(e);
        if (k == KeyEvent.KEYCODE_BACK && !audio && view.isControllerFullyVisible()) {
            if (!down) view.hideController();
            return true;
        }
        if (k == KeyEvent.KEYCODE_MEDIA_NEXT || k == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
            if (down && e.getRepeatCount() == 0) skipTo(index + (k == KeyEvent.KEYCODE_MEDIA_NEXT ? 1 : -1));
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

    /** Points the controller's next and previous buttons at the purchase's other files. */
    private final class Skipping extends ForwardingPlayer {
        Skipping(Player p) {
            super(p);
        }

        @Override
        public int getPlaybackState() {
            return shownState(super.getPlaybackState(), getPlayWhenReady());
        }

        @Override
        public Commands getAvailableCommands() {
            return super.getAvailableCommands().buildUpon()
                    .addIf(COMMAND_SEEK_TO_NEXT, index + 1 < videos.size())
                    .addIf(COMMAND_SEEK_TO_PREVIOUS, index > 0).build();
        }

        @Override
        public boolean isCommandAvailable(int c) {
            if (c == COMMAND_SEEK_TO_NEXT) return index + 1 < videos.size();
            if (c == COMMAND_SEEK_TO_PREVIOUS) return index > 0;
            return super.isCommandAvailable(c);
        }

        @Override
        public void seekToNext() {
            skipTo(index + 1);
        }

        @Override
        public void seekToPrevious() {
            skipTo(index - 1);
        }
    }
}

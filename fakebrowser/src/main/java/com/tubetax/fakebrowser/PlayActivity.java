package com.tubetax.fakebrowser;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A stand-in browser tab playing a video from the site in the "site" extra (default m.youtube.com),
 * with a real media session + media notification, like Chrome. Used by tests and the demo video.
 */
public class PlayActivity extends Activity {
    private MediaSession session;
    private NotificationManager nm;
    private final Handler h = new Handler(Looper.getMainLooper());
    private View progress;
    private TextView state;
    private boolean playing = true;
    private int elapsed = 0;

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String site = getIntent().getStringExtra("site");
        if (site == null) site = "m.youtube.com";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        root.setFitsSystemWindows(true);

        TextView bar = new TextView(this);
        bar.setText(site);
        bar.setTextSize(16);
        bar.setTextColor(0xFF202124);
        bar.setPadding(dp(16), dp(10), dp(16), dp(10));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0xFFF1F3F4); pill.setCornerRadius(dp(22));
        bar.setBackground(pill);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, -2);
        barLp.setMargins(dp(12), dp(10), dp(12), dp(10));
        root.addView(bar, barLp);

        FrameLayout video = new FrameLayout(this);
        video.setBackgroundColor(0xFF0F0F0F);
        state = new TextView(this);
        state.setTextColor(Color.WHITE);
        state.setTextSize(40);
        state.setGravity(Gravity.CENTER);
        video.addView(state, new FrameLayout.LayoutParams(-1, -1));
        progress = new View(this);
        progress.setBackgroundColor(0xFFFF0033);
        FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(0, dp(4), Gravity.BOTTOM);
        video.addView(progress, pLp);
        int w = getResources().getDisplayMetrics().widthPixels;
        root.addView(video, new LinearLayout.LayoutParams(-1, w * 9 / 16));

        TextView title = new TextView(this);
        title.setText("Funny cat video");
        title.setTextSize(20);
        title.setTextColor(0xFF0F0F0F);
        title.setPadding(dp(16), dp(14), dp(16), 0);
        root.addView(title);
        TextView channel = new TextView(this);
        channel.setText("Cat Channel · 1.2M views");
        channel.setTextSize(14);
        channel.setTextColor(0xFF606060);
        channel.setPadding(dp(16), dp(4), dp(16), 0);
        root.addView(channel);
        setContentView(root);

        session = new MediaSession(this, "fakebrowser");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPause() { Log.i("FakeBrowser", "paused by controller"); setState(PlaybackState.STATE_PAUSED); }
            @Override public void onPlay() { setState(PlaybackState.STATE_PLAYING); }
        });
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Funny cat video")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Cat Channel")
                .build());
        session.setActive(true);
        setState(PlaybackState.STATE_PLAYING);

        nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("media", "Media", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "media")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Funny cat video")
                .setContentText(site)
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()))
                .setOngoing(true)
                .build();
        nm.notify(1, n);
        Log.i("FakeBrowser", "playing on " + site);
        h.post(tick);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (playing) elapsed++;
            int w = ((View) progress.getParent()).getWidth();
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) progress.getLayoutParams();
            lp.width = Math.min(w, w * elapsed / 300);
            progress.setLayoutParams(lp);
            state.setText(playing ? String.format("▶  %d:%02d", elapsed / 60, elapsed % 60) : "❚❚  paused");
            h.postDelayed(this, 1000);
        }
    };

    private void setState(int st) {
        playing = st == PlaybackState.STATE_PLAYING;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE)
                .setState(st, elapsed * 1000L, 1f).build());
        Log.i("FakeBrowser", "state=" + st);
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (nm != null) nm.cancel(1);
        if (session != null) session.release();
        super.onDestroy();
    }
}

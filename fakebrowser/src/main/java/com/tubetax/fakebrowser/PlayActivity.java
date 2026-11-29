package com.tubetax.fakebrowser;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

/** Plays a fake video from the site in the "site" extra (default m.youtube.com), like a browser tab. */
public class PlayActivity extends Activity {
    private MediaSession session;
    private NotificationManager nm;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String site = getIntent().getStringExtra("site");
        if (site == null) site = "m.youtube.com";
        TextView tv = new TextView(this);
        tv.setTextSize(24);
        tv.setPadding(40, 160, 40, 40);
        tv.setText("Fake browser\n" + site + "\n▶ Funny cat video");
        setContentView(tv);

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
    }

    private void setState(int st) {
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE)
                .setState(st, 0, 1f).build());
        Log.i("FakeBrowser", "state=" + st);
    }

    @Override
    protected void onDestroy() {
        if (nm != null) nm.cancel(1);
        if (session != null) session.release();
        super.onDestroy();
    }
}

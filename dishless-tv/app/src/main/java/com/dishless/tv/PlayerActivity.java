package com.dishless.tv;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Plays one channel or movie full screen, inside the app. */
public class PlayerActivity extends Activity {
    private PlayerView view;
    private LinearLayout errorBox;
    private TextView errorText;
    private ExoPlayer player;
    private String name;
    private String url;
    private long position;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        url = getIntent().getStringExtra("url");
        name = getIntent().getStringExtra("name");
        if (state != null) position = state.getLong("position");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        view = new PlayerView(this);
        view.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS);
        view.setShowNextButton(false);
        view.setShowPreviousButton(false);
        view.setShowSubtitleButton(true);
        root.addView(view, new FrameLayout.LayoutParams(-1, -1));

        errorBox = new LinearLayout(this);
        errorBox.setOrientation(LinearLayout.VERTICAL);
        errorBox.setGravity(Gravity.CENTER);
        errorBox.setBackgroundColor(0xFF10292E);
        errorBox.setPadding(64, 32, 64, 32);
        errorText = new TextView(this);
        errorText.setTextColor(0xFFF3F6F1);
        errorText.setTextSize(18);
        errorText.setGravity(Gravity.CENTER);
        errorText.setPadding(0, 0, 0, 32);
        errorBox.addView(errorText);
        LinearLayout.LayoutParams wrap = new LinearLayout.LayoutParams(-2, -2);
        Button retry = new Button(this);
        retry.setText("Try again");
        retry.setOnClickListener(v -> { release(); start(); });
        errorBox.addView(retry, wrap);
        Button back = new Button(this);
        back.setText("Choose another channel");
        back.setOnClickListener(v -> finish());
        errorBox.addView(back, wrap);
        errorBox.setVisibility(View.GONE);
        root.addView(errorBox, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
    }

    @Override protected void onStart() { super.onStart(); start(); }
    @Override protected void onStop() { release(); super.onStop(); }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        out.putLong("position", player == null || player.isCurrentMediaItemLive() ? position : player.getCurrentPosition());
        super.onSaveInstanceState(out);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void start() {
        errorBox.setVisibility(View.GONE);
        if (url == null) { fail("no link"); return; }
        final ExoPlayer p = new ExoPlayer.Builder(this).build();
        player = p;
        view.setPlayer(p);
        p.addListener(new Player.Listener() {
            @Override public void onPlayerError(PlaybackException e) { fail(e.getErrorCodeName()); }
        });
        p.setPlayWhenReady(true);
        if (!url.startsWith("archive:")) { play(p, url); return; }
        // Internet Archive films: look up the current video file, then play it.
        final String id = url.substring("archive:".length());
        new Thread(() -> {
            String found = null;
            try { found = archiveFile(id); } catch (Exception ignored) { }
            final String f = found;
            runOnUiThread(() -> {
                if (player != p) return; // closed or restarted meanwhile
                if (f == null) fail("film not found"); else play(p, f);
            });
        }).start();
    }

    private void play(ExoPlayer p, String u) {
        p.setMediaItem(MediaItem.fromUri(u));
        if (position > 0) p.seekTo(position);
        p.prepare();
    }

    private static String archiveFile(String id) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("https://archive.org/metadata/" + id).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        } finally { c.disconnect(); }
        JSONArray files = new JSONObject(out.toString("UTF-8")).getJSONArray("files");
        String best = null;
        long bestSize = 0;
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            String n = f.optString("name");
            long size = f.optLong("size");
            // Pick the biggest version under 1 GB so it starts quickly on mobile data.
            if (n.toLowerCase().endsWith(".mp4") && size > bestSize && size < 1_000_000_000L) { best = n; bestSize = size; }
        }
        return best == null ? null : "https://archive.org/download/" + id + "/" + Uri.encode(best, "/");
    }

    private void fail(String why) {
        errorText.setText(name + " isn't playing right now. Check your internet. If other channels work, this one may be off air or blocked in your country.\n\n(" + why + ")");
        errorBox.setVisibility(View.VISIBLE);
    }

    private void release() {
        if (player == null) return;
        if (!player.isCurrentMediaItemLive()) position = Math.max(position, player.getCurrentPosition());
        view.setPlayer(null);
        player.release();
        player = null;
    }
}

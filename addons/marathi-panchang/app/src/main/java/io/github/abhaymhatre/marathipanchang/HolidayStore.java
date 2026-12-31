package io.github.abhaymhatre.marathipanchang;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * The festival file: the copy that came with the app, replaced by a newer one from the address
 * in values/config.xml about once a week. It only downloads; a failed or damaged download changes nothing.
 */
final class HolidayStore {
    private static final String FILE = "marathi.txt", CHECKED = "holidays_checked", TRIED = "holidays_tried";
    private static final long WEEK = 7 * 86_400_000L, RETRY = 6 * 3_600_000L;
    private static final int LIMIT = 256 * 1024;

    private HolidayStore() { }

    static Holidays load(Context context) {
        File saved = new File(context.getFilesDir(), FILE);
        if (saved.exists()) {
            try (InputStream in = new FileInputStream(saved)) {
                return Holidays.parse(read(in));
            } catch (IOException | IllegalArgumentException ignored) { /* Fall back to the built-in copy. */ }
        }
        try (InputStream in = context.getAssets().open(FILE)) {
            return Holidays.parse(read(in));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Runs updated on a background thread, and only when a new file was saved. */
    static void refreshIfDue(Context context, Runnable updated) {
        Context app = context.getApplicationContext();
        String source = app.getString(R.string.festival_url);
        if (source.isEmpty()) return;
        SharedPreferences prefs = app.getSharedPreferences(PanchangActivity.PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (within(now, prefs.getLong(CHECKED, 0), WEEK) || within(now, prefs.getLong(TRIED, 0), RETRY)) return;
        prefs.edit().putLong(TRIED, now).apply();
        new Thread(() -> {
            try {
                String text = download(source);
                Holidays.parse(text);
                File part = new File(app.getFilesDir(), FILE + ".part");
                try (FileOutputStream out = new FileOutputStream(part)) {
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                }
                if (!part.renameTo(new File(app.getFilesDir(), FILE))) return;
                prefs.edit().putLong(CHECKED, now).apply();
                android.util.Log.i("Panchang", "Festival file updated, " + text.length() + " characters");
                updated.run();
            } catch (IOException | IllegalArgumentException e) {
                android.util.Log.w("Panchang", "Festival file not updated, will retry: " + e.getMessage());
            }
        }, "holidays").start();
    }

    /** A clock that was wrong at the last check must not block later ones. */
    private static boolean within(long now, long then, long span) { return then <= now && now - then < span; }

    private static String download(String source) throws IOException {
        HttpURLConnection link = (HttpURLConnection) new URL(source).openConnection();
        link.setConnectTimeout(10_000);
        link.setReadTimeout(10_000);
        link.setInstanceFollowRedirects(false);
        try {
            if (link.getResponseCode() != 200) throw new IOException("HTTP " + link.getResponseCode());
            try (InputStream in = link.getInputStream()) { return read(in); }
        } finally {
            link.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) > 0; ) {
            out.write(buffer, 0, n);
            if (out.size() > LIMIT) throw new IOException("Too large");
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}

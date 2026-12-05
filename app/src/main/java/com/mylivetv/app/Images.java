package com.mylivetv.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A tiny logo loader: three threads, a small memory cache, logos scaled down to row height. */
final class Images {
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };
    private static final Set<String> FAILED = Collections.synchronizedSet(new HashSet<>());
    private static final Set<String> PENDING = Collections.synchronizedSet(new HashSet<>());
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Images() {}

    static void load(ImageView v, String url, int targetPx) {
        v.setTag(url);
        Bitmap b = url == null ? null : CACHE.get(url);
        v.setImageBitmap(b);
        if (b != null || url == null || FAILED.contains(url) || !PENDING.add(url)) return;
        POOL.execute(() -> {
            Bitmap bm = fetch(url, targetPx);
            PENDING.remove(url);
            if (bm == null) { FAILED.add(url); return; }
            CACHE.put(url, bm);
            MAIN.post(() -> { if (url.equals(v.getTag())) v.setImageBitmap(bm); });
        });
    }

    private static Bitmap fetch(String url, int targetPx) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            if (c.getResponseCode() != 200) { Log.w("Images", "HTTP " + c.getResponseCode() + " " + url); return null; }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bytes.write(buf, 0, n);
                    if (bytes.size() > 3 * 1024 * 1024) return null;
                }
            }
            byte[] data = bytes.toByteArray();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int sample = 1;
            while (o.outHeight / (sample * 2) >= targetPx && o.outWidth / (sample * 2) >= targetPx) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (b == null) Log.w("Images", "cannot decode " + data.length + " bytes " + url);
            return b;
        } catch (Exception | OutOfMemoryError e) {
            Log.w("Images", url + ": " + e);
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}

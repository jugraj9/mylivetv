package com.mylivetv.app;

import android.content.Context;
import android.util.JsonReader;
import android.util.JsonToken;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Downloads and reads the public channel lists the original Live TV app uses. Runs off the main thread. */
final class Data {
    static final String BASE = "https://raw.githubusercontent.com/antgash/nuvio-livetv/data/";

    static final long HOUR = 3_600_000L;

    private Data() {}

    /** Returns a cached copy younger than maxAge, else downloads; falls back to an old copy when offline. */
    static File fetch(Context ctx, String path, long maxAgeMs) throws IOException {
        File dir = new File(ctx.getCacheDir(), "data");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("cannot create cache");
        File f = new File(dir, path.replace('/', '_'));
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < maxAgeMs) return f;
        File tmp = new File(dir, f.getName() + ".part");
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(BASE + path).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            if (f.exists() && !f.delete()) throw new IOException("cannot replace cache");
            if (!tmp.renameTo(f)) throw new IOException("cannot save cache");
            return f;
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            if (f.exists()) return f;
            throw e;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static JsonReader open(File f) throws IOException {
        return new JsonReader(new InputStreamReader(new BufferedInputStream(new FileInputStream(f), 65536), StandardCharsets.UTF_8));
    }

    private static String str(JsonReader r) throws IOException {
        if (r.peek() == JsonToken.NULL) { r.nextNull(); return null; }
        if (r.peek() == JsonToken.STRING || r.peek() == JsonToken.NUMBER) return r.nextString();
        r.skipValue();
        return null;
    }

    private static long num(JsonReader r) throws IOException {
        JsonToken t = r.peek();
        if (t == JsonToken.NUMBER) return r.nextLong();
        if (t == JsonToken.BOOLEAN) return r.nextBoolean() ? 1 : 0;
        if (t == JsonToken.STRING) {
            try { return Long.parseLong(r.nextString()); } catch (NumberFormatException e) { return 0; }
        }
        r.skipValue();
        return 0;
    }

    private static List<String> strings(JsonReader r) throws IOException {
        if (r.peek() != JsonToken.BEGIN_ARRAY) { r.skipValue(); return Collections.emptyList(); }
        List<String> out = new ArrayList<>(2);
        r.beginArray();
        while (r.hasNext()) {
            String s = str(r);
            if (s != null) out.add(s);
        }
        r.endArray();
        return out;
    }

    /** countries.json: code -> {name, flag}, only countries that have channels. */
    static LinkedHashMap<String, String[]> countries(File f) throws IOException {
        LinkedHashMap<String, String[]> out = new LinkedHashMap<>();
        try (JsonReader r = open(f)) {
            r.beginObject();
            while (r.hasNext()) {
                String code = r.nextName();
                String name = code.toUpperCase(), flag = "";
                long channels = 1;
                r.beginObject();
                while (r.hasNext()) {
                    switch (r.nextName()) {
                        case "name": name = str(r); break;
                        case "flag": flag = str(r); break;
                        case "channels": channels = num(r); break;
                        default: r.skipValue();
                    }
                }
                r.endObject();
                if (channels > 0) out.put(code, new String[] {name == null ? code : name, flag == null ? "" : flag});
            }
            r.endObject();
        }
        return out;
    }

    /** categories.json: key -> label. */
    static LinkedHashMap<String, String> categories(File f) throws IOException {
        LinkedHashMap<String, String> out = new LinkedHashMap<>();
        try (JsonReader r = open(f)) {
            r.beginObject();
            while (r.hasNext()) {
                String k = r.nextName();
                String v = str(r);
                out.put(k, v == null ? k : v);
            }
            r.endObject();
        }
        return out;
    }

    /** c/<country>.json: the channel list. Numbers follow the list order, like the original app. */
    static List<Channel> channels(File f) throws IOException {
        List<Channel> out = new ArrayList<>();
        try (JsonReader r = open(f)) {
            r.beginArray();
            while (r.hasNext()) {
                Channel ch = new Channel();
                r.beginObject();
                while (r.hasNext()) {
                    switch (r.nextName()) {
                        case "id": ch.id = str(r); break;
                        case "n": { String n = str(r); if (n != null) ch.name = n; break; }
                        case "l": ch.logo = str(r); break;
                        case "v": ch.working = num(r) == 1; break;
                        case "g": ch.hasGuide = num(r) == 1; break;
                        case "c": ch.categories = strings(r); break;
                        case "la": ch.languages = strings(r); break;
                        case "s": readStreams(r, ch.streams); break;
                        default: r.skipValue();
                    }
                }
                r.endObject();
                if (ch.id == null || ch.streams.isEmpty()) continue;
                // Streams marked as working first; keep the list's own order otherwise.
                List<Channel.Stream> good = new ArrayList<>(), rest = new ArrayList<>();
                for (Channel.Stream s : ch.streams) (s.ok ? good : rest).add(s);
                ch.streams.clear();
                ch.streams.addAll(good);
                ch.streams.addAll(rest);
                ch.number = out.size() + 1;
                out.add(ch);
            }
            r.endArray();
        }
        return out;
    }

    private static void readStreams(JsonReader r, List<Channel.Stream> into) throws IOException {
        if (r.peek() != JsonToken.BEGIN_ARRAY) { r.skipValue(); return; }
        r.beginArray();
        while (r.hasNext()) {
            Channel.Stream s = new Channel.Stream();
            r.beginObject();
            while (r.hasNext()) {
                switch (r.nextName()) {
                    case "u": s.url = str(r); break;
                    case "a": s.userAgent = str(r); break;
                    case "r": s.referrer = str(r); break;
                    case "k": s.ok = num(r) == 1; break;
                    default: r.skipValue();
                }
            }
            r.endObject();
            if (s.url != null) into.add(s);
        }
        r.endArray();
    }

    /**
     * now/<country>.json: guide entries per channel id. Keeps only the channels asked for and the
     * programmes that overlap [from, to], so a 4 MB file becomes a few hundred small objects.
     */
    static Map<String, List<Channel.Program>> guide(File f, Set<String> ids, long from, long to) throws IOException {
        Map<String, List<Channel.Program>> out = new HashMap<>();
        try (JsonReader r = open(f)) {
            r.beginObject();
            while (r.hasNext()) {
                if (!"p".equals(r.nextName())) { r.skipValue(); continue; }
                r.beginObject();
                while (r.hasNext()) {
                    String id = r.nextName();
                    if (!ids.contains(id) || r.peek() != JsonToken.BEGIN_ARRAY) { r.skipValue(); continue; }
                    List<Channel.Program> list = new ArrayList<>();
                    r.beginArray();
                    while (r.hasNext()) {
                        Channel.Program p = new Channel.Program();
                        r.beginObject();
                        while (r.hasNext()) {
                            switch (r.nextName()) {
                                case "s": p.start = num(r) * 1000L; break;
                                case "e": p.end = num(r) * 1000L; break;
                                case "t": p.title = str(r); break;
                                default: r.skipValue();
                            }
                        }
                        r.endObject();
                        if (p.end > from && p.start < to && p.end > p.start) list.add(p);
                    }
                    r.endArray();
                    if (!list.isEmpty()) {
                        Collections.sort(list, (a, b) -> Long.compare(a.start, b.start));
                        out.put(id, list);
                    }
                }
                r.endObject();
            }
            r.endObject();
        }
        return out;
    }
}

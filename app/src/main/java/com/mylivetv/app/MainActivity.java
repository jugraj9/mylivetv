package com.mylivetv.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaPlayer;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.VideoView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The whole app: a channel guide with a preview, and full-screen playback.
 * Remote: Up/Down picks a channel (it previews after a moment), OK goes full screen, Up/Down there
 * changes channel, Back returns to the guide. Phone: tap a channel to preview it, tap it again or tap
 * the video for full screen, swipe up/down on the video to change channel.
 */
public final class MainActivity extends Activity {
    private static final String ALL = "all";
    private static final long PREVIEW_DELAY = 700;
    private static final long STREAM_TIMEOUT = 20_000;
    private static final long OSD_TIME = 4_000;
    private static final long TICK = 30_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final SimpleDateFormat hhmm = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private SharedPreferences prefs;

    private LinearLayout guideRoot, info, middle;
    private View topBar, header;
    private ListView list;
    private Button pillCountry, pillCategory, pillLanguage, pillWorking;
    private TextView count, infoSub, infoTitle, infoTime, infoNext, playerMsg, osdSub, osdTitle, osdHint;
    private ProgressBar loadingBar, spinner;
    private View osd;
    private VideoView video;
    private ChannelAdapter adapter;

    private LinkedHashMap<String, String[]> countries = new LinkedHashMap<>();
    private LinkedHashMap<String, String> categories = new LinkedHashMap<>();
    private List<Channel> all = new ArrayList<>();
    private String country, category, language;
    private boolean workingOnly;
    private long guideLoadedAt;
    private int loadGeneration;

    private Channel playing;
    private int streamIndex;
    private boolean fullscreen;
    private boolean started;

    private final Runnable previewSelected = () -> {
        int pos = list.getSelectedItemPosition();
        if (pos >= 0 && pos < adapter.getCount() && adapter.getItem(pos) != playing) play(adapter.getItem(pos));
    };
    private final Runnable streamTimeout = () -> { streamIndex++; startStream(); };
    private final Runnable hideOsd = () -> osd.setVisibility(View.GONE);
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            header.invalidate();
            list.invalidateViews();
            showInfo(current());
            if (System.currentTimeMillis() - guideLoadedAt > 30 * 60_000L && !all.isEmpty()) loadGuide();
            main.postDelayed(this, TICK);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        country = prefs.getString("country", "us");
        category = prefs.getString("category", "news");
        language = prefs.getString("language", "eng");
        workingOnly = prefs.getBoolean("working", true);

        guideRoot = findViewById(R.id.guide);
        topBar = findViewById(R.id.topBar);
        middle = findViewById(R.id.middle);
        info = findViewById(R.id.info);
        header = findViewById(R.id.header);
        list = findViewById(R.id.list);
        pillCountry = findViewById(R.id.pillCountry);
        pillCategory = findViewById(R.id.pillCategory);
        pillLanguage = findViewById(R.id.pillLanguage);
        pillWorking = findViewById(R.id.pillWorking);
        count = findViewById(R.id.count);
        infoSub = findViewById(R.id.infoSub);
        infoTitle = findViewById(R.id.infoTitle);
        infoTime = findViewById(R.id.infoTime);
        infoNext = findViewById(R.id.infoNext);
        loadingBar = findViewById(R.id.loadingBar);
        spinner = findViewById(R.id.spinner);
        playerMsg = findViewById(R.id.playerMsg);
        osd = findViewById(R.id.osd);
        osdSub = findViewById(R.id.osdSub);
        osdTitle = findViewById(R.id.osdTitle);
        osdHint = findViewById(R.id.osdHint);
        video = findViewById(R.id.video);

        adapter = new ChannelAdapter(getLayoutInflater(), Math.round(28 * getResources().getDisplayMetrics().density));
        list.setAdapter(adapter);
        list.setItemsCanFocus(false);
        list.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                setActive(pos);
                main.removeCallbacks(previewSelected);
                main.postDelayed(previewSelected, PREVIEW_DELAY);
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        list.setOnItemClickListener((p, v, pos, id) -> {
            Channel ch = adapter.getItem(pos);
            setActive(pos);
            if (ch == playing) setFullscreen(true);
            else play(ch);
        });

        pillCountry.setOnClickListener(v -> pickCountry());
        pillCategory.setOnClickListener(v -> pickCategory());
        pillLanguage.setOnClickListener(v -> pickLanguage());
        pillWorking.setOnClickListener(v -> pickWorking());

        video.setOnPreparedListener(mp -> {
            main.removeCallbacks(streamTimeout);
            spinner.setVisibility(View.GONE);
            mp.setOnInfoListener((m, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) spinner.setVisibility(View.VISIBLE);
                else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END || what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) spinner.setVisibility(View.GONE);
                return false;
            });
        });
        video.setOnErrorListener((mp, what, extra) -> {
            main.removeCallbacks(streamTimeout);
            streamIndex++;
            startStream();
            return true;
        });
        // A live stream that "ends" has usually dropped; reconnect to it.
        video.setOnCompletionListener(mp -> startStream());

        GestureDetector gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (!fullscreen) {
                    if (playing != null) setFullscreen(true);
                } else if (osd.getVisibility() == View.VISIBLE) {
                    osd.setVisibility(View.GONE);
                } else {
                    showOsd();
                }
                return true;
            }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (!fullscreen || Math.abs(vy) < Math.abs(vx)) return false;
                step(vy < 0 ? 1 : -1);
                return true;
            }
        });
        findViewById(R.id.touchLayer).setOnTouchListener((v, e) -> gestures.onTouchEvent(e));

        updatePills();
        showMessage(getString(R.string.app_name), "Loading channels…", true);
        loadMeta();
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        if (playing != null) startStream();
        main.removeCallbacks(tick);
        main.postDelayed(tick, TICK);
    }

    @Override protected void onStop() {
        super.onStop();
        started = false;
        main.removeCallbacks(tick);
        main.removeCallbacks(previewSelected);
        main.removeCallbacks(streamTimeout);
        video.stopPlayback();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        worker.shutdownNow();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    // ---- Remote keys ----

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            int k = e.getKeyCode();
            if (fullscreen) {
                switch (k) {
                    case KeyEvent.KEYCODE_DPAD_UP:
                    case KeyEvent.KEYCODE_CHANNEL_UP:
                        step(-1);
                        return true;
                    case KeyEvent.KEYCODE_DPAD_DOWN:
                    case KeyEvent.KEYCODE_CHANNEL_DOWN:
                        step(1);
                        return true;
                    case KeyEvent.KEYCODE_DPAD_CENTER:
                    case KeyEvent.KEYCODE_ENTER:
                    case KeyEvent.KEYCODE_DPAD_LEFT:
                    case KeyEvent.KEYCODE_DPAD_RIGHT:
                    case KeyEvent.KEYCODE_INFO:
                        showOsd();
                        return true;
                    default:
                        break;
                }
            } else if (k == KeyEvent.KEYCODE_CHANNEL_UP || k == KeyEvent.KEYCODE_CHANNEL_DOWN) {
                int pos = Math.max(0, list.getSelectedItemPosition()) + (k == KeyEvent.KEYCODE_CHANNEL_UP ? -1 : 1);
                if (pos >= 0 && pos < adapter.getCount()) {
                    list.requestFocus();
                    list.setSelection(pos);
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (fullscreen) setFullscreen(false);
        else super.onBackPressed();
    }

    // ---- Loading ----

    private boolean online() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        @SuppressWarnings("deprecation") NetworkInfo n = cm == null ? null : cm.getActiveNetworkInfo();
        return n != null && n.isConnected();
    }

    private void loadMeta() {
        worker.execute(() -> {
            try {
                LinkedHashMap<String, String[]> cs = Data.countries(Data.fetch(this, "countries.json", 24 * Data.HOUR));
                LinkedHashMap<String, String> cats = Data.categories(Data.fetch(this, "categories.json", 24 * Data.HOUR));
                List<Map.Entry<String, String[]>> sorted = new ArrayList<>(cs.entrySet());
                Collections.sort(sorted, (a, b) -> a.getValue()[0].compareToIgnoreCase(b.getValue()[0]));
                LinkedHashMap<String, String[]> ordered = new LinkedHashMap<>();
                for (Map.Entry<String, String[]> en : sorted) ordered.put(en.getKey(), en.getValue());
                main.post(() -> {
                    countries = ordered;
                    categories = cats;
                    if (!countries.containsKey(country) && !countries.isEmpty()) country = countries.keySet().iterator().next();
                    loadCountry();
                });
            } catch (Exception e) {
                main.post(this::showLoadError);
            }
        });
    }

    private void showLoadError() {
        showMessage("Can't load channels", online()
                ? "The channel list didn't download. Press OK or tap here to try again."
                : "No internet connection. Press OK or tap here to try again.", false);
        infoTitle.setOnClickListener(v -> { infoTitle.setOnClickListener(null); retry(); });
        infoTitle.setFocusable(true);
        infoTitle.requestFocus();
    }

    private void retry() {
        infoTitle.setFocusable(false);
        showMessage(getString(R.string.app_name), "Loading channels…", true);
        if (countries.isEmpty()) loadMeta();
        else loadCountry();
    }

    private void loadCountry() {
        final String cc = country;
        final int gen = ++loadGeneration;
        stopPlayback();
        adapter.items = new ArrayList<>();
        adapter.notifyDataSetChanged();
        showMessage(countryLabel(), "Loading channels…", true);
        updatePills();
        worker.execute(() -> {
            try {
                List<Channel> chs = Data.channels(Data.fetch(this, "c/" + cc + ".json", 6 * Data.HOUR));
                Map<String, List<Channel.Program>> g = readGuide(cc, chs);
                main.post(() -> {
                    if (gen != loadGeneration) return;
                    for (Channel c : chs) {
                        List<Channel.Program> p = g.get(c.id);
                        if (p != null) c.programs = p;
                    }
                    all = chs;
                    guideLoadedAt = System.currentTimeMillis();
                    if (!ALL.equals(language) && !languages().containsKey(language)) language = ALL;
                    if (!ALL.equals(category) && !categories.containsKey(category)) category = ALL;
                    applyFilters(prefs.getString("last", null));
                });
            } catch (Exception e) {
                main.post(() -> { if (gen == loadGeneration) showLoadError(); });
            }
        });
    }

    /** Guide data is optional: without it the rows show channel names only. */
    private Map<String, List<Channel.Program>> readGuide(String cc, List<Channel> chs) {
        try {
            Set<String> ids = new HashSet<>();
            for (Channel c : chs) if (c.hasGuide) ids.add(c.id);
            if (ids.isEmpty()) return Collections.emptyMap();
            File f = Data.fetch(this, "now/" + cc + ".json", 30 * 60_000L);
            long from = Timeline.start();
            return Data.guide(f, ids, from, from + Timeline.WINDOW + 3 * Data.HOUR);
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    private void loadGuide() {
        guideLoadedAt = System.currentTimeMillis();
        final String cc = country;
        final List<Channel> chs = all;
        worker.execute(() -> {
            Map<String, List<Channel.Program>> g = readGuide(cc, chs);
            if (g.isEmpty()) return;
            main.post(() -> {
                if (chs != all) return;
                for (Channel c : chs) {
                    List<Channel.Program> p = g.get(c.id);
                    c.programs = p != null ? p : Collections.emptyList();
                }
                list.invalidateViews();
                showInfo(current());
                updateCount();
            });
        });
    }

    // ---- Filters ----

    private void applyFilters(String keepId) {
        List<Channel> shown = new ArrayList<>();
        for (Channel c : all) {
            if (workingOnly && !c.working) continue;
            if (!ALL.equals(category) && !c.categories.contains(category)) continue;
            if (!ALL.equals(language) && !c.languages.contains(language)) continue;
            shown.add(c);
        }
        adapter.items = shown;
        adapter.active = -1;
        adapter.notifyDataSetChanged();
        updatePills();
        updateCount();
        if (shown.isEmpty()) {
            stopPlayback();
            showMessage(countryLabel(), "No channels match these filters. Change a filter above.", false);
            pillCategory.requestFocus();
            return;
        }
        int pos = 0;
        if (keepId != null) {
            for (int i = 0; i < shown.size(); i++) if (keepId.equals(shown.get(i).id)) { pos = i; break; }
        }
        setActive(pos);
        list.setSelection(pos);
        list.requestFocus();
        if (!list.isInTouchMode()) list.setSelection(pos);
        play(shown.get(pos));
    }

    private void updateCount() {
        int guide = 0;
        for (Channel c : adapter.items) if (!c.programs.isEmpty()) guide++;
        count.setText(adapter.items.size() + " channels · " + guide + " with guide");
    }

    private String countryLabel() {
        String[] c = countries.get(country);
        if (c == null && "us".equals(country)) return "United States";
        return c == null ? country.toUpperCase(Locale.ROOT) : (c[1].isEmpty() ? c[0] : c[1] + "  " + c[0]);
    }

    private static String languageName(String code) {
        String n = new Locale(code).getDisplayLanguage(Locale.ENGLISH);
        return n == null || n.isEmpty() || n.equalsIgnoreCase(code) ? code.toUpperCase(Locale.ROOT) : n;
    }

    /** Languages used by this country's channels, most common first. */
    private LinkedHashMap<String, String> languages() {
        Map<String, Integer> n = new HashMap<>();
        for (Channel c : all) for (String l : c.languages) n.merge(l, 1, Integer::sum);
        List<String> codes = new ArrayList<>(n.keySet());
        Collections.sort(codes, (a, b) -> n.get(b) - n.get(a));
        LinkedHashMap<String, String> out = new LinkedHashMap<>();
        for (String c : codes) out.put(c, languageName(c));
        return out;
    }

    private void updatePills() {
        pillCountry.setText(countryLabel() + "  ▾");
        pillCategory.setText((ALL.equals(category) ? "All categories" : label(categories, category)) + "  ▾");
        pillLanguage.setText((ALL.equals(language) ? "All languages" : languageName(language)) + "  ▾");
        pillWorking.setText((workingOnly ? "✓ Working" : "All channels") + "  ▾");
    }

    private static String label(Map<String, String> m, String k) {
        String v = m.get(k);
        if (v != null) return v;
        return k.isEmpty() ? k : Character.toUpperCase(k.charAt(0)) + k.substring(1);
    }

    private void choose(String title, List<String> labels, int checked, java.util.function.IntConsumer onPick) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (d, which) -> {
                    d.dismiss();
                    onPick.accept(which);
                })
                .show();
    }

    private void pickCountry() {
        if (countries.isEmpty()) return;
        List<String> codes = new ArrayList<>(countries.keySet());
        List<String> labels = new ArrayList<>();
        for (String c : codes) {
            String[] v = countries.get(c);
            labels.add(v[1].isEmpty() ? v[0] : v[1] + "  " + v[0]);
        }
        choose("Country", labels, codes.indexOf(country), i -> {
            if (codes.get(i).equals(country)) return;
            country = codes.get(i);
            prefs.edit().putString("country", country).remove("last").apply();
            loadCountry();
        });
    }

    private void pickCategory() {
        Map<String, Integer> n = new HashMap<>();
        for (Channel c : all) for (String k : c.categories) n.merge(k, 1, Integer::sum);
        List<String> keys = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        keys.add(ALL);
        labels.add("All categories");
        for (String k : categories.keySet()) {
            if (!n.containsKey(k)) continue;
            keys.add(k);
            labels.add(categories.get(k) + "  (" + n.get(k) + ")");
        }
        choose("Category", labels, Math.max(0, keys.indexOf(category)), i -> {
            category = keys.get(i);
            prefs.edit().putString("category", category).apply();
            applyFilters(playing == null ? null : playing.id);
        });
    }

    private void pickLanguage() {
        LinkedHashMap<String, String> langs = languages();
        List<String> keys = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        keys.add(ALL);
        labels.add("All languages");
        for (Map.Entry<String, String> en : langs.entrySet()) {
            keys.add(en.getKey());
            labels.add(en.getValue());
        }
        choose("Language", labels, Math.max(0, keys.indexOf(language)), i -> {
            language = keys.get(i);
            prefs.edit().putString("language", language).apply();
            applyFilters(playing == null ? null : playing.id);
        });
    }

    private void pickWorking() {
        List<String> labels = new ArrayList<>();
        labels.add("✓ Working channels only");
        labels.add("All channels");
        choose("Show", labels, workingOnly ? 0 : 1, i -> {
            workingOnly = i == 0;
            prefs.edit().putBoolean("working", workingOnly).apply();
            applyFilters(playing == null ? null : playing.id);
        });
    }

    // ---- Guide and info ----

    private Channel current() {
        int a = adapter.active;
        if (a >= 0 && a < adapter.getCount()) return adapter.getItem(a);
        return playing;
    }

    private void setActive(int pos) {
        if (adapter.active != pos) {
            adapter.active = pos;
            list.invalidateViews();
        }
        if (pos >= 0 && pos < adapter.getCount()) showInfo(adapter.getItem(pos));
    }

    private void showMessage(String sub, String title, boolean loading) {
        infoSub.setText(sub);
        infoTitle.setText(title);
        infoTime.setText("");
        infoNext.setText("");
        loadingBar.setVisibility(loading ? View.VISIBLE : View.GONE);
    }

    private void showInfo(Channel c) {
        if (c == null) return;
        loadingBar.setVisibility(View.GONE);
        long t = System.currentTimeMillis();
        Channel.Program now = c.at(t), next = c.after(t);
        infoSub.setText(c.number + "  ·  " + c.name);
        infoTitle.setText(now != null && now.title != null ? now.title : c.name);
        infoTime.setText(now != null ? span(now) : "No listing for this time");
        infoNext.setText(next != null && next.title != null ? "Next  " + hhmm.format(new Date(next.start)) + "  " + next.title : "");
    }

    private String span(Channel.Program p) {
        return hhmm.format(new Date(p.start)) + " – " + hhmm.format(new Date(p.end));
    }

    // ---- Playback ----

    private void play(Channel c) {
        main.removeCallbacks(previewSelected);
        playing = c;
        streamIndex = 0;
        prefs.edit().putString("last", c.id).apply();
        startStream();
        if (fullscreen) showOsd();
    }

    private void startStream() {
        main.removeCallbacks(streamTimeout);
        if (playing == null || !started) return;
        if (streamIndex >= playing.streams.size()) {
            video.stopPlayback();
            spinner.setVisibility(View.GONE);
            playerMsg.setText(playing.name + " isn't working right now.\nTry another channel.");
            playerMsg.setVisibility(View.VISIBLE);
            return;
        }
        Channel.Stream s = playing.streams.get(streamIndex);
        Map<String, String> headers = new HashMap<>();
        if (s.userAgent != null) headers.put("User-Agent", s.userAgent);
        if (s.referrer != null) headers.put("Referer", s.referrer);
        playerMsg.setVisibility(View.GONE);
        spinner.setVisibility(View.VISIBLE);
        video.setVideoURI(Uri.parse(s.url), headers);
        video.start();
        video.setKeepScreenOn(true);
        main.postDelayed(streamTimeout, STREAM_TIMEOUT);
    }

    private void stopPlayback() {
        main.removeCallbacks(streamTimeout);
        main.removeCallbacks(previewSelected);
        playing = null;
        video.stopPlayback();
        video.setKeepScreenOn(false);
        spinner.setVisibility(View.GONE);
        playerMsg.setVisibility(View.GONE);
    }

    private void step(int d) {
        List<Channel> items = adapter.items;
        if (items.isEmpty()) return;
        int i = items.indexOf(playing);
        i = ((i < 0 ? 0 : i + d) % items.size() + items.size()) % items.size();
        setActive(i);
        list.setSelection(i);
        play(items.get(i));
    }

    private void setFullscreen(boolean on) {
        if (fullscreen == on) return;
        fullscreen = on;
        int vis = on ? View.GONE : View.VISIBLE;
        topBar.setVisibility(vis);
        info.setVisibility(vis);
        header.setVisibility(vis);
        list.setVisibility(vis);
        int pad = on ? 0 : Math.round(32 * getResources().getDisplayMetrics().density);
        int top = on ? 0 : Math.round(16 * getResources().getDisplayMetrics().density);
        guideRoot.setPadding(pad, top, pad, 0);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) middle.getLayoutParams();
        lp.topMargin = on ? 0 : Math.round(10 * getResources().getDisplayMetrics().density);
        middle.setLayoutParams(lp);
        if (on) {
            showOsd();
        } else {
            main.removeCallbacks(hideOsd);
            osd.setVisibility(View.GONE);
            int i = adapter.items.indexOf(playing);
            if (i >= 0) {
                setActive(i);
                list.setSelection(i);
            }
            list.requestFocus();
        }
    }

    private void showOsd() {
        if (!fullscreen || playing == null) return;
        Channel.Program now = playing.at(System.currentTimeMillis());
        osdSub.setText(playing.number + "  ·  " + playing.name);
        osdTitle.setText(now != null && now.title != null ? now.title : playing.name);
        osdHint.setText((now != null ? span(now) + "    " : "")
                + (list.isInTouchMode() ? "Swipe up/down to change channel" : "▲ ▼  change channel     Back  guide"));
        osd.setVisibility(View.VISIBLE);
        main.removeCallbacks(hideOsd);
        main.postDelayed(hideOsd, OSD_TIME);
    }
}

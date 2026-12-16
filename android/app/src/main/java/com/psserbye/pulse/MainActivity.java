package com.psserbye.pulse;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.TimePickerDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * ROAZ 0.5 - Le calme commence a l'interieur.
 * Live stress from heart rate variability, heart rate zones, guided breathing,
 * a journal of difficult moments and personal trends.
 *
 * (c) 2026 Eric Tshibangu Lubula. All rights reserved.
 */
public class MainActivity extends Activity {

    static final UUID HR_SERVICE = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb");
    static final UUID HR_MEASUREMENT = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb");
    static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    // Palette
    static final int BG = Color.rgb(11, 13, 16);
    static final int CARD = Color.rgb(21, 24, 29);
    static final int LINE = Color.rgb(35, 39, 46);
    static final int TRACK = Color.rgb(28, 32, 38);
    static final int INK = Color.rgb(237, 235, 230);
    static final int SOFT = Color.rgb(185, 190, 197);
    static final int MUTED = Color.rgb(154, 160, 168);
    static final int FAINT = Color.rgb(60, 66, 75);
    static final int SAGE = Color.rgb(124, 196, 164);
    static final int SAND = Color.rgb(226, 184, 102);
    static final int CORAL = Color.rgb(224, 122, 95);
    static final int BLUE = Color.rgb(143, 179, 217);
    static final int AMBER = Color.rgb(227, 154, 95);
    static final int RED = Color.rgb(201, 96, 90);

    static final String[] HR_ZONES = {"Repos", "Zone 1 · Léger", "Zone 2 · Endurance", "Zone 3 · Tempo", "Zone 4 · Seuil", "Zone 5 · Maximum"};
    static final int[] HR_COLORS = {BLUE, SAGE, SAND, AMBER, CORAL, RED};
    static final String[] PERIODS = {"0-4h", "4-8h", "8-12h", "12-16h", "16-20h", "20-24h"};
    static final String[] PERIOD_NAMES = {"la nuit", "tôt le matin", "le matin", "en début d'après-midi", "en fin d'après-midi", "le soir"};

    // Breathing patterns
    static final String[] PATTERN_NAMES = {"Cohérence", "Apaisement", "Carré"};
    static final String[] PATTERN_DESC = {
            "5 s pour inspirer, 5 s pour expirer. Six respirations par minute, le rythme qui aide le cœur à se poser.",
            "4 s pour inspirer, 6 s pour expirer. L'expiration plus longue invite le cœur à ralentir.",
            "4 s d'inspiration, 4 s de pause, 4 s d'expiration, 4 s de pause. Pour retrouver le calme et la clarté."};
    static final String[][] PHASE_LABELS = {{"Inspire", "Expire"}, {"Inspire", "Expire"}, {"Inspire", "Retiens", "Expire", "Retiens"}};
    static final float[][] PHASE_SECS = {{5, 5}, {4, 6}, {4, 4, 4, 4}};
    static final float[][] PHASE_FROM = {{0, 1}, {0, 1}, {0, 1, 1, 0}};
    static final float[][] PHASE_TO = {{1, 0}, {1, 0}, {1, 1, 0, 0}};
    static final int[] DURATIONS = {2, 5, 10};

    // Day record fields: 0 hrv sum, 1 hrv count, 2 resting hr, 3 stress sum, 4 stress count,
    // then 6 periods of 4 hours as (sum, count) from index 5.
    static final int F = 17;

    final Handler ui = new Handler(Looper.getMainLooper());

    BluetoothGatt gatt;
    boolean wantConnected = false;
    boolean connected = false;

    final ArrayList<long[]> hrLog = new ArrayList<>();
    final ArrayList<long[]> rrLog = new ArrayList<>();
    int lastHr = -1;
    int lastRmssd = -1;
    int lastStress = -1;
    long highStressSince = 0;
    long lastNudge = 0;
    long highHrSince = 0;
    long lastHrAlert = 0;
    boolean stressAlerted = false;
    long sportUntil = 0;
    boolean serviceOn = false;
    boolean askedNotif = false;
    TextView alertsChip, sportChip, quietText, alertsInfo;
    long lastRecord = 0;

    final TreeMap<String, double[]> days = new TreeMap<>();
    double[] hours = new double[48];
    String hoursDay = "";

    // UI
    FrameLayout content;
    final ScrollView[] pages = new ScrollView[4];
    final TextView[] navItems = new TextView[4];
    int tab = 0;

    TextView connPill, statusText, nowSentence, nowMessage, ageText;
    TextView tileHr, tileHrSub, tileHrv, tileHrvSub, tileRest, tileRestSub;
    LivingView living;
    DayBarsView dayBars;

    BreathView breathView;
    TextView breathDesc, breathResult, breathLive, btnBreathStart;
    final TextView[] patternChips = new TextView[3];
    final TextView[] durationChips = new TextView[3];
    int pattern = 0;
    int durationMin = 5;
    boolean breathing = false;
    long breathStart = 0;
    int startHr = -1, startRmssd = -1;
    long lastPhaseKey = -1;

    LinearLayout journalList;
    TextView journalSummary;

    int trendDays = 7;
    final TextView[] rangeChips = new TextView[3];
    TextView insightText, hrvTrendSub, restTrendSub, momentsValue, momentsSub;
    SeriesView hrvTrend, restTrend;
    HeatmapView heatmap;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        loadHistory();
        buildUi();
        showTab(0);
        renderAll();
        createChannels();
        handleIntent(getIntent());
        if (birthYear() <= 0) ui.postDelayed(this::askBirthDate, 500);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    void handleIntent(Intent intent) {
        if (intent != null && intent.getBooleanExtra("breathe", false)) {
            showTab(1);
            if (!breathing) startBreath();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (living != null) living.invalidate();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (tab != 0) showTab(0);
        else super.onBackPressed();
    }

    // ------------------------------------------------------------ Profile

    SharedPreferences prefs() {
        return getSharedPreferences("pulse", MODE_PRIVATE);
    }

    int birthYear() {
        return prefs().getInt("birth_y", -1);
    }

    int age() {
        int y = birthYear();
        if (y <= 0) return -1;
        Calendar now = Calendar.getInstance();
        int a = now.get(Calendar.YEAR) - y;
        int m = prefs().getInt("birth_m", 0), d = prefs().getInt("birth_d", 1);
        int nm = now.get(Calendar.MONTH), nd = now.get(Calendar.DAY_OF_MONTH);
        if (nm < m || (nm == m && nd < d)) a--;
        return a;
    }

    int hrMax() {
        int a = age();
        return a > 0 ? 220 - a : 180;
    }

    void askBirthDate() {
        int y = birthYear() > 0 ? birthYear() : 1990;
        int m = prefs().getInt("birth_m", 0), d = prefs().getInt("birth_d", 1);
        DatePickerDialog dlg = new DatePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog,
                (view, year, month, day) -> {
                    prefs().edit().putInt("birth_y", year).putInt("birth_m", month).putInt("birth_d", day).apply();
                    renderAge();
                    renderNow();
                }, y, m, d);
        dlg.setTitle("Ta date de naissance, pour calculer tes zones");
        dlg.getDatePicker().setMaxDate(System.currentTimeMillis());
        dlg.show();
    }

    void renderAge() {
        int a = age();
        ageText.setText(a > 0
                ? a + " ans · fréquence max estimée " + hrMax() + " bpm · modifier"
                : "Indique ta date de naissance pour personnaliser tes zones");
    }

    // ------------------------------------------------------------ History

    String dayKey(long t) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(t));
    }

    long dayStart(String key) {
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(key);
            return d == null ? 0 : d.getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    void loadHistory() {
        days.clear();
        String s = prefs().getString("days", "");
        if (s.isEmpty()) {
            // Bring over the HRV history of version 0.2
            String old = prefs().getString("hrv_days", "");
            for (String part : old.split(";")) {
                String[] kv = part.split("=");
                if (kv.length != 2) continue;
                String[] sc = kv[1].split(",");
                if (sc.length != 2) continue;
                try {
                    double[] d = new double[F];
                    d[0] = Double.parseDouble(sc[0]);
                    d[1] = Double.parseDouble(sc[1]);
                    days.put(kv[0], d);
                } catch (NumberFormatException ignored) {
                }
            }
        } else {
            for (String part : s.split(";")) {
                String[] kv = part.split("=");
                if (kv.length != 2) continue;
                String[] f = kv[1].split(",");
                double[] d = new double[F];
                try {
                    for (int i = 0; i < Math.min(F, f.length); i++) d[i] = Double.parseDouble(f[i]);
                    days.put(kv[0], d);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        hours = new double[48];
        hoursDay = dayKey(System.currentTimeMillis());
        String[] hp = prefs().getString("hours", "").split("\\|");
        if (hp.length == 49 && hp[0].equals(hoursDay)) {
            for (int i = 0; i < 48; i++) {
                try {
                    hours[i] = Double.parseDouble(hp[i + 1]);
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    void saveHistory() {
        while (days.size() > 100) days.remove(days.firstKey());
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, double[]> e : days.entrySet()) {
            if (sb.length() > 0) sb.append(';');
            sb.append(e.getKey()).append('=');
            double[] d = e.getValue();
            for (int i = 0; i < F; i++) {
                if (i > 0) sb.append(',');
                sb.append(Math.round(d[i]));
            }
        }
        StringBuilder hb = new StringBuilder(hoursDay);
        for (double v : hours) hb.append('|').append(Math.round(v));
        prefs().edit().putString("days", sb.toString()).putString("hours", hb.toString()).apply();
    }

    /** Saves a resting snapshot at most every 30 seconds. */
    void record(long now) {
        if (now - lastRecord < 30000) return;
        if (lastHr <= 0 || hrZone(lastHr) != 0) return;
        lastRecord = now;
        String k = dayKey(now);
        if (!k.equals(hoursDay)) {
            hoursDay = k;
            hours = new double[48];
        }
        double[] d = days.get(k);
        if (d == null) {
            d = new double[F];
            days.put(k, d);
        }
        if (lastRmssd > 0) {
            d[0] += lastRmssd;
            d[1] += 1;
        }
        int avg = avgHr(now, 60000);
        if (avg > 0 && (d[2] <= 0 || avg < d[2])) d[2] = avg;
        if (lastStress >= 0) {
            d[3] += lastStress;
            d[4] += 1;
            int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            int p = hour / 4;
            d[5 + p * 2] += lastStress;
            d[6 + p * 2] += 1;
            hours[hour * 2] += lastStress;
            hours[hour * 2 + 1] += 1;
        }
        saveHistory();
    }

    int avgHr(long now, long window) {
        double s = 0;
        int n = 0;
        for (long[] p : hrLog) {
            if (now - p[0] <= window) {
                s += p[1];
                n++;
            }
        }
        return n >= 20 ? (int) Math.round(s / n) : -1;
    }

    /** Personal HRV baseline: mean of daily averages over the last 14 days with data, excluding today. */
    double hrvBaseline() {
        String t = dayKey(System.currentTimeMillis());
        double sum = 0;
        int n = 0;
        for (Map.Entry<String, double[]> e : days.descendingMap().entrySet()) {
            if (e.getKey().equals(t)) continue;
            double[] d = e.getValue();
            if (d[1] < 1) continue;
            sum += d[0] / d[1];
            n++;
            if (n >= 14) break;
        }
        return n >= 3 ? sum / n : -1;
    }

    /** Day keys from oldest to today. */
    ArrayList<String> lastDays(int n, int offset) {
        ArrayList<String> keys = new ArrayList<>();
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, -(n - 1 + offset));
        for (int i = 0; i < n; i++) {
            keys.add(dayKey(c.getTimeInMillis()));
            c.add(Calendar.DAY_OF_YEAR, 1);
        }
        return keys;
    }

    // ------------------------------------------------------------ Levels

    int hrZone(int hr) {
        double p = hr / (double) hrMax();
        if (p < 0.5) return 0;
        if (p < 0.6) return 1;
        if (p < 0.7) return 2;
        if (p < 0.8) return 3;
        if (p < 0.9) return 4;
        return 5;
    }

    int stressScore(int rmssd) {
        double base = hrvBaseline();
        double score;
        if (base > 0) {
            // 0 when HRV is 40 % above your baseline, 100 when it is 60 % below
            double ratio = rmssd / base;
            score = (1.4 - ratio) / (1.4 - 0.4) * 100.0;
        } else {
            double ln = Math.log(Math.max(1, rmssd));
            score = (4.5 - ln) / (4.5 - 2.5) * 100.0;
        }
        return (int) Math.max(0, Math.min(100, Math.round(score)));
    }

    static int stressColor(double s) {
        return s < 34 ? SAGE : (s < 67 ? SAND : CORAL);
    }

    static String stressLabel(double s) {
        return s < 34 ? "Calme" : (s < 67 ? "Modéré" : "Élevé");
    }

    static int alpha(int color, int a) {
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
    }

    // ------------------------------------------------------------ UI helpers

    int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    TextView text(String s, float size, int color, int weight) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        String family = weight >= 500 ? "sans-serif-medium" : (weight <= 300 ? "sans-serif-light" : "sans-serif");
        t.setTypeface(Typeface.create(family, Typeface.NORMAL));
        return t;
    }

    GradientDrawable rounded(int fill, int stroke, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    GradientDrawable dot(int color, int size) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        d.setSize(dp(size), dp(size));
        return d;
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout.LayoutParams lp(int w, int h, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = top;
        return p;
    }

    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    LinearLayout card() {
        LinearLayout c = column();
        c.setPadding(dp(16), dp(14), dp(16), dp(16));
        c.setBackground(rounded(CARD, LINE, 20));
        c.setLayoutParams(lp(MATCH, WRAP, dp(12)));
        return c;
    }

    void cardTitle(LinearLayout card, String title, String sub) {
        card.addView(text(title, 15, INK, 500));
        if (sub != null) {
            TextView s = text(sub, 13, MUTED, 400);
            s.setPadding(0, dp(2), 0, dp(10));
            card.addView(s);
        }
    }

    TextView pageTitle(String s) {
        TextView t = text(s, 28, INK, 300);
        t.setPadding(0, dp(8), 0, 0);
        return t;
    }

    TextView button(String s, boolean primary) {
        TextView b = text(s, 16, primary ? BG : INK, 500);
        b.setGravity(Gravity.CENTER);
        b.setBackground(rounded(primary ? SAGE : CARD, primary ? 0 : LINE, 18));
        b.setClickable(true);
        b.setLayoutParams(lp(MATCH, dp(54), dp(10)));
        return b;
    }

    TextView chip(String s) {
        TextView c = text(s, 14, MUTED, 500);
        c.setPadding(dp(14), dp(9), dp(14), dp(9));
        c.setClickable(true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(WRAP, WRAP);
        p.rightMargin = dp(8);
        c.setLayoutParams(p);
        return c;
    }

    void styleChip(TextView c, boolean on, boolean enabled) {
        c.setTextColor(on ? SAGE : MUTED);
        c.setBackground(rounded(on ? alpha(SAGE, 36) : CARD, on ? alpha(SAGE, 120) : LINE, 20));
        c.setAlpha(enabled || on ? 1f : 0.45f);
    }

    LinearLayout tile(String label, TextView value, TextView sub) {
        LinearLayout t = column();
        t.setPadding(dp(12), dp(12), dp(12), dp(13));
        t.setBackground(rounded(CARD, LINE, 18));
        t.addView(text(label, 12, MUTED, 400));
        value.setPadding(0, dp(2), 0, 0);
        t.addView(value);
        t.addView(sub);
        return t;
    }

    View footer() {
        LinearLayout f = column();
        f.setGravity(Gravity.CENTER_HORIZONTAL);
        f.setPadding(0, dp(28), 0, dp(8));
        TextView slogan = text("Le calme commence à l'intérieur.", 14, SOFT, 300);
        slogan.setGravity(Gravity.CENTER);
        f.addView(slogan);
        TextView note = text("Outil d'écoute de soi, pas un appareil médical. Les niveaux sont indicatifs.\n© 2026 Éric Tshibangu Lubula", 12, MUTED, 400);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, dp(8), 0, 0);
        f.addView(note);
        return f;
    }

    ScrollView page(LinearLayout inner) {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.setBackgroundColor(BG);
        inner.setPadding(dp(20), dp(18), dp(20), dp(28));
        s.addView(inner);
        return s;
    }

    String capital(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.FRANCE) + s.substring(1);
    }

    // ------------------------------------------------------------ Build

    void buildUi() {
        LinearLayout root = column();
        root.setBackgroundColor(BG);
        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(MATCH, 0, 1));
        pages[0] = page(buildNow());
        pages[1] = page(buildBreathe());
        pages[2] = page(buildJournal());
        pages[3] = page(buildTrends());
        for (ScrollView p : pages) content.addView(p, new FrameLayout.LayoutParams(MATCH, MATCH));

        View divider = new View(this);
        divider.setBackgroundColor(LINE);
        root.addView(divider, new LinearLayout.LayoutParams(MATCH, dp(1)));
        LinearLayout nav = row();
        nav.setBackgroundColor(BG);
        nav.setPadding(0, dp(4), 0, dp(8));
        String[] names = {"Maintenant", "Respirer", "Journal", "Tendances"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView t = text(names[i], 13, MUTED, 500);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(8), 0, dp(6));
            t.setCompoundDrawablePadding(dp(5));
            t.setOnClickListener(v -> showTab(idx));
            navItems[i] = t;
            nav.addView(t, new LinearLayout.LayoutParams(0, WRAP, 1));
        }
        root.addView(nav);
        setContentView(root);
    }

    LinearLayout buildNow() {
        LinearLayout c = column();
        LinearLayout head = row();
        LinearLayout brandCol = column();
        WordmarkView brand = new WordmarkView(this);
        brand.setContentDescription("ROAZ");
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(26 * 618f / 146f), dp(26));
        blp.bottomMargin = dp(4);
        brandCol.addView(brand, blp);
        String today = new SimpleDateFormat("EEEE d MMMM", Locale.FRANCE).format(new Date());
        brandCol.addView(text(capital(today), 13, MUTED, 400));
        head.addView(brandCol, new LinearLayout.LayoutParams(0, WRAP, 1));
        connPill = text("Bracelet déconnecté", 12, SOFT, 500);
        connPill.setPadding(dp(12), dp(7), dp(12), dp(7));
        connPill.setCompoundDrawablePadding(dp(8));
        connPill.setBackground(rounded(CARD, LINE, 20));
        connPill.setClickable(true);
        connPill.setOnClickListener(v -> {
            if (wantConnected) disconnect();
            else connect();
        });
        head.addView(connPill);
        c.addView(head);

        statusText = text("Touche la pastille pour connecter ton bracelet.", 13, MUTED, 400);
        statusText.setGravity(Gravity.END);
        statusText.setPadding(0, dp(6), 0, 0);
        c.addView(statusText);

        living = new LivingView(this);
        c.addView(living, lp(MATCH, dp(290), dp(4)));

        nowSentence = text("", 15, SOFT, 400);
        nowSentence.setGravity(Gravity.CENTER);
        nowSentence.setLineSpacing(dp(3), 1f);
        nowSentence.setPadding(dp(12), 0, dp(12), 0);
        c.addView(nowSentence);

        LinearLayout tiles = row();
        tiles.setGravity(Gravity.TOP);
        tileHr = text("--", 26, INK, 300);
        tileHrSub = text("", 11, MUTED, 500);
        tileHrv = text("--", 26, INK, 300);
        tileHrvSub = text("", 11, MUTED, 500);
        tileRest = text("--", 26, INK, 300);
        tileRestSub = text("", 11, MUTED, 500);
        View[] ts = {tile("Pouls", tileHr, tileHrSub), tile("HRV", tileHrv, tileHrvSub), tile("Au repos", tileRest, tileRestSub)};
        for (int i = 0; i < 3; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, 1);
            if (i > 0) p.leftMargin = dp(10);
            tiles.addView(ts[i], p);
        }
        c.addView(tiles, lp(MATCH, WRAP, dp(18)));

        LinearLayout dayCard = card();
        cardTitle(dayCard, "Ta journée", "Stress au repos, heure par heure");
        dayBars = new DayBarsView(this);
        dayCard.addView(dayBars, new LinearLayout.LayoutParams(MATCH, dp(92)));
        c.addView(dayCard);

        TextView b1 = button("Respirer", true);
        b1.setOnClickListener(v -> {
            showTab(1);
            if (!breathing) startBreath();
        });
        TextView b2 = button("Je me sens angoissé", false);
        b2.setOnClickListener(v -> markAnxious());
        b1.setLayoutParams(lp(MATCH, dp(54), dp(16)));
        c.addView(b1);
        c.addView(b2);
        c.addView(buildAlertsCard());

        nowMessage = text("", 15, SAGE, 400);
        nowMessage.setGravity(Gravity.CENTER);
        nowMessage.setPadding(0, dp(12), 0, 0);
        c.addView(nowMessage);

        ageText = text("", 13, MUTED, 400);
        ageText.setGravity(Gravity.CENTER);
        ageText.setPadding(0, dp(14), 0, 0);
        ageText.setOnClickListener(v -> askBirthDate());
        c.addView(ageText);

        c.addView(footer());
        return c;
    }

    LinearLayout buildBreathe() {
        LinearLayout c = column();
        c.addView(pageTitle("Respirer"));
        TextView sub = text("Choisis un rythme, puis laisse le cercle guider ton souffle.", 14, MUTED, 400);
        sub.setPadding(0, dp(4), 0, 0);
        c.addView(sub);

        breathView = new BreathView(this);
        c.addView(breathView, lp(MATCH, dp(310), dp(8)));
        breathLive = text("", 14, MUTED, 400);
        breathLive.setGravity(Gravity.CENTER);
        c.addView(breathLive);

        TextView l1 = text("Rythme", 13, MUTED, 500);
        l1.setPadding(0, dp(18), 0, dp(8));
        c.addView(l1);
        LinearLayout pr = row();
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            patternChips[i] = chip(PATTERN_NAMES[i]);
            patternChips[i].setOnClickListener(v -> {
                if (breathing) return;
                pattern = idx;
                renderBreathOptions();
            });
            pr.addView(patternChips[i]);
        }
        c.addView(pr);
        breathDesc = text("", 14, SOFT, 400);
        breathDesc.setLineSpacing(dp(2), 1f);
        breathDesc.setPadding(0, dp(10), 0, 0);
        c.addView(breathDesc);

        TextView l2 = text("Durée", 13, MUTED, 500);
        l2.setPadding(0, dp(18), 0, dp(8));
        c.addView(l2);
        LinearLayout dr = row();
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            durationChips[i] = chip(DURATIONS[i] + " min");
            durationChips[i].setOnClickListener(v -> {
                if (breathing) return;
                durationMin = DURATIONS[idx];
                renderBreathOptions();
            });
            dr.addView(durationChips[i]);
        }
        c.addView(dr);

        btnBreathStart = button("Commencer", true);
        btnBreathStart.setLayoutParams(lp(MATCH, dp(54), dp(20)));
        btnBreathStart.setOnClickListener(v -> {
            if (breathing) stopBreath(false);
            else startBreath();
        });
        c.addView(btnBreathStart);

        breathResult = text("", 15, SAGE, 400);
        breathResult.setGravity(Gravity.CENTER);
        breathResult.setLineSpacing(dp(3), 1f);
        breathResult.setPadding(0, dp(14), 0, 0);
        c.addView(breathResult);
        return c;
    }

    LinearLayout buildJournal() {
        LinearLayout c = column();
        c.addView(pageTitle("Journal"));
        TextView sub = text("Note les moments difficiles. ROAZ garde ce que ton corps disait à cet instant.", 14, MUTED, 400);
        sub.setPadding(0, dp(4), 0, 0);
        c.addView(sub);
        TextView b = button("Je me sens angoissé", false);
        b.setLayoutParams(lp(MATCH, dp(54), dp(18)));
        b.setOnClickListener(v -> markAnxious());
        c.addView(b);
        journalSummary = text("", 13, MUTED, 400);
        journalSummary.setPadding(0, dp(18), 0, dp(2));
        c.addView(journalSummary);
        journalList = column();
        c.addView(journalList);
        return c;
    }

    LinearLayout buildTrends() {
        LinearLayout c = column();
        c.addView(pageTitle("Tendances"));
        LinearLayout rr = row();
        rr.setPadding(0, dp(14), 0, 0);
        String[] labels = {"7 jours", "30 jours", "3 mois"};
        final int[] values = {7, 30, 90};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            rangeChips[i] = chip(labels[i]);
            rangeChips[i].setOnClickListener(v -> {
                trendDays = values[idx];
                renderTrends();
            });
            rr.addView(rangeChips[i]);
        }
        c.addView(rr);

        LinearLayout ins = card();
        ins.setBackground(rounded(alpha(SAGE, 22), alpha(SAGE, 70), 20));
        TextView it = text("À retenir", 13, SAGE, 500);
        ins.addView(it);
        insightText = text("", 16, INK, 400);
        insightText.setLineSpacing(dp(3), 1f);
        insightText.setPadding(0, dp(6), 0, 0);
        ins.addView(insightText);
        c.addView(ins);

        LinearLayout hc = card();
        cardTitle(hc, "Variabilité cardiaque (HRV)", "Moyenne par jour, au repos. La bande montre ta zone habituelle.");
        hrvTrend = new SeriesView(this, false, SAGE, "ms");
        hc.addView(hrvTrend, new LinearLayout.LayoutParams(MATCH, dp(150)));
        hrvTrendSub = text("", 13, SOFT, 400);
        hrvTrendSub.setPadding(0, dp(8), 0, 0);
        hc.addView(hrvTrendSub);
        c.addView(hc);

        LinearLayout rc = card();
        cardTitle(rc, "Pouls au repos", "Le pouls le plus bas mesuré au repos chaque jour.");
        restTrend = new SeriesView(this, true, BLUE, "bpm");
        rc.addView(restTrend, new LinearLayout.LayoutParams(MATCH, dp(120)));
        restTrendSub = text("", 13, SOFT, 400);
        restTrendSub.setPadding(0, dp(8), 0, 0);
        rc.addView(restTrendSub);
        c.addView(rc);

        LinearLayout mc = card();
        cardTitle(mc, "Moments d'angoisse", null);
        momentsValue = text("0", 34, INK, 300);
        mc.addView(momentsValue);
        momentsSub = text("", 13, SOFT, 400);
        mc.addView(momentsSub);
        c.addView(mc);

        LinearLayout sc = card();
        cardTitle(sc, "Stress par moment", "Les 7 derniers jours, par tranche de 4 heures.");
        heatmap = new HeatmapView(this);
        sc.addView(heatmap, new LinearLayout.LayoutParams(MATCH, dp(7 * 28 + 22)));
        c.addView(sc);

        c.addView(footer());
        return c;
    }

    void showTab(int i) {
        tab = i;
        for (int k = 0; k < 4; k++) {
            pages[k].setVisibility(k == i ? View.VISIBLE : View.GONE);
            navItems[k].setTextColor(k == i ? INK : MUTED);
            navItems[k].setCompoundDrawablesWithIntrinsicBounds(null, dot(k == i ? SAGE : Color.TRANSPARENT, 5), null, null);
        }
        if (i == 0) living.invalidate();
        if (i == 2) renderJournal();
        if (i == 3) renderTrends();
    }

    // ------------------------------------------------------------ Render

    void renderAll() {
        renderAlerts();
        renderConn();
        renderNow();
        renderAge();
        renderBreathOptions();
        renderJournal();
        renderTrends();
    }

    void setStatus(String s) {
        ui.post(() -> statusText.setText(s));
    }

    void renderConn() {
        String label;
        int color;
        if (connected) {
            label = "Bracelet connecté";
            color = SAGE;
        } else if (wantConnected) {
            label = "Connexion…";
            color = SAND;
        } else {
            label = "Bracelet déconnecté";
            color = FAINT;
        }
        connPill.setText(label);
        connPill.setCompoundDrawablesWithIntrinsicBounds(dot(color, 7), null, null, null);
    }

    void renderNow() {
        if (lastHr > 0) {
            int z = hrZone(lastHr);
            tileHr.setText(String.valueOf(lastHr));
            tileHrSub.setText(HR_ZONES[z]);
            tileHrSub.setTextColor(HR_COLORS[z]);
        } else {
            tileHr.setText("--");
            tileHrSub.setText("bpm");
            tileHrSub.setTextColor(MUTED);
        }

        double base = hrvBaseline();
        if (lastRmssd > 0) {
            tileHrv.setText(String.valueOf(lastRmssd));
            if (base > 0) {
                int pct = (int) Math.round((lastRmssd - base) / base * 100);
                tileHrvSub.setText((pct >= 0 ? "+" : "") + pct + " % vs moyenne");
                tileHrvSub.setTextColor(pct < -20 ? CORAL : SAGE);
            } else {
                tileHrvSub.setText("ms · moyenne en cours");
                tileHrvSub.setTextColor(MUTED);
            }
        } else {
            tileHrv.setText(rrLog.isEmpty() ? "--" : "…");
            tileHrvSub.setText(rrLog.isEmpty() ? "ms" : "calcul en cours");
            tileHrvSub.setTextColor(MUTED);
        }

        double[] d = days.get(dayKey(System.currentTimeMillis()));
        if (d != null && d[2] > 0) {
            tileRest.setText(String.valueOf(Math.round(d[2])));
            tileRestSub.setText("bpm · le plus bas");
            tileRestSub.setTextColor(BLUE);
        } else {
            tileRest.setText("--");
            tileRestSub.setText("bpm · au calme");
            tileRestSub.setTextColor(MUTED);
        }

        String s;
        if (!connected && lastHr < 0) s = "Connecte ton bracelet pour que ROAZ écoute ton cœur.";
        else if (lastStress < 0) s = "ROAZ écoute ton cœur. Ton niveau de stress apparaît après une minute de mesure.";
        else if (hrZone(lastHr) > 0) s = "Ton cœur est en mouvement. Le stress se lit mieux quand tu es au repos.";
        else if (lastStress < 34) s = "Ton système nerveux est au repos. Profite de ce moment.";
        else if (lastStress < 67) s = "Un peu de tension. Quelques respirations lentes peuvent t'aider.";
        else s = "Ton stress est élevé. Et si on respirait ensemble ?";
        nowSentence.setText(s);

        living.invalidate();
        dayBars.invalidate();
    }

    void renderBreathOptions() {
        for (int i = 0; i < 3; i++) {
            styleChip(patternChips[i], pattern == i, !breathing);
            styleChip(durationChips[i], durationMin == DURATIONS[i], !breathing);
        }
        breathDesc.setText(PATTERN_DESC[pattern]);
    }

    // ------------------------------------------------------------ Journal

    ArrayList<long[]> journalEntries() {
        ArrayList<long[]> list = new ArrayList<>();
        String j = prefs().getString("journal2", "");
        if (j.isEmpty()) return list;
        for (String line : j.split("\n")) {
            String[] f = line.split("\\|");
            if (f.length != 4) continue;
            try {
                list.add(new long[]{Long.parseLong(f[0]), Long.parseLong(f[1]), Long.parseLong(f[2]), Long.parseLong(f[3])});
            } catch (NumberFormatException ignored) {
            }
        }
        return list;
    }

    void saveJournal(ArrayList<long[]> list) {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < Math.min(list.size(), 300); k++) {
            long[] e = list.get(k);
            if (k > 0) sb.append('\n');
            sb.append(e[0]).append('|').append(e[1]).append('|').append(e[2]).append('|').append(e[3]);
        }
        prefs().edit().putString("journal2", sb.toString()).apply();
    }

    void markAnxious() {
        ArrayList<long[]> list = journalEntries();
        list.add(0, new long[]{System.currentTimeMillis(), lastHr, lastRmssd, lastStress});
        saveJournal(list);
        renderJournal();
        renderTrends();
        nowMessage.setText("Moment noté. Si tu veux, respire avec le cercle.");
        Toast.makeText(this, "Moment noté", Toast.LENGTH_SHORT).show();
    }

    int countMoments(long from, long to) {
        int n = 0;
        for (long[] e : journalEntries()) if (e[0] >= from && e[0] < to) n++;
        return n;
    }

    void renderJournal() {
        journalList.removeAllViews();
        ArrayList<long[]> list = journalEntries();
        long now = System.currentTimeMillis();
        int week = countMoments(now - 7L * 86400000L, now + 1);
        if (list.isEmpty()) {
            journalSummary.setText("Aucun moment noté pour l'instant.");
        } else {
            String w = week == 0 ? "Aucun moment ces 7 derniers jours." : (week + (week > 1 ? " moments" : " moment") + " ces 7 derniers jours.");
            journalSummary.setText(w + " Appui long sur un moment pour l'effacer.");
        }
        SimpleDateFormat fmt = new SimpleDateFormat("EEEE d MMMM · HH:mm", Locale.FRANCE);
        for (int k = 0; k < list.size(); k++) {
            final long[] e = list.get(k);
            LinearLayout cd = card();
            cd.setLayoutParams(lp(MATCH, WRAP, dp(10)));
            cd.addView(text(capital(fmt.format(new Date(e[0]))), 15, INK, 500));
            LinearLayout r = row();
            r.setPadding(0, dp(10), 0, 0);
            r.addView(stat("Pouls", e[1] > 0 ? e[1] + " bpm" : "--", e[1] > 0 ? HR_COLORS[hrZone((int) e[1])] : MUTED));
            r.addView(stat("HRV", e[2] > 0 ? e[2] + " ms" : "--", SOFT));
            r.addView(stat("Stress", e[3] >= 0 ? String.valueOf(e[3]) : "--", e[3] >= 0 ? stressColor(e[3]) : MUTED));
            cd.addView(r);
            cd.setOnLongClickListener(v -> {
                confirmDelete(e[0]);
                return true;
            });
            journalList.addView(cd);
        }
        String old = prefs().getString("journal", "");
        if (!old.isEmpty()) {
            TextView h = text("Avant ROAZ", 13, MUTED, 500);
            h.setPadding(0, dp(22), 0, 0);
            journalList.addView(h);
            LinearLayout cd = card();
            TextView t = text(old, 13, SOFT, 400);
            t.setLineSpacing(dp(4), 1f);
            cd.addView(t);
            journalList.addView(cd);
        }
    }

    LinearLayout stat(String label, String value, int color) {
        LinearLayout s = column();
        s.addView(text(label, 12, MUTED, 400));
        s.addView(text(value, 16, color, 500));
        s.setLayoutParams(new LinearLayout.LayoutParams(0, WRAP, 1));
        return s;
    }

    void confirmDelete(long t) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Effacer ce moment ?")
                .setMessage("Il disparaîtra de ton journal et de tes tendances.")
                .setPositiveButton("Effacer", (dlg, w) -> {
                    ArrayList<long[]> list = journalEntries();
                    for (int k = 0; k < list.size(); k++) {
                        if (list.get(k)[0] == t) {
                            list.remove(k);
                            break;
                        }
                    }
                    saveJournal(list);
                    renderJournal();
                    renderTrends();
                })
                .setNegativeButton("Garder", null)
                .show();
    }

    // ------------------------------------------------------------ Trends

    void renderTrends() {
        int[] values = {7, 30, 90};
        for (int i = 0; i < 3; i++) styleChip(rangeChips[i], trendDays == values[i], true);

        int n = trendDays;
        ArrayList<String> keys = lastDays(n, 0);
        ArrayList<String> prevKeys = lastDays(n, n);
        float[] hrv = new float[n];
        float[] rest = new float[n];
        double hSum = 0, rSum = 0;
        int hN = 0, rN = 0;
        double[] per = new double[12];
        for (int i = 0; i < n; i++) {
            double[] d = days.get(keys.get(i));
            hrv[i] = -1;
            rest[i] = -1;
            if (d == null) continue;
            if (d[1] > 0) {
                hrv[i] = (float) (d[0] / d[1]);
                hSum += hrv[i];
                hN++;
            }
            if (d[2] > 0) {
                rest[i] = (float) d[2];
                rSum += d[2];
                rN++;
            }
            for (int p = 0; p < 12; p++) per[p] += d[5 + p];
        }
        double pSum = 0, prSum = 0;
        int pN = 0, prN = 0;
        for (String k : prevKeys) {
            double[] d = days.get(k);
            if (d == null) continue;
            if (d[1] > 0) {
                pSum += d[0] / d[1];
                pN++;
            }
            if (d[2] > 0) {
                prSum += d[2];
                prN++;
            }
        }
        double mean = hN > 0 ? hSum / hN : -1;
        double prev = pN > 0 ? pSum / pN : -1;
        double base = hrvBaseline();

        SimpleDateFormat lab = new SimpleDateFormat("d MMM", Locale.FRANCE);
        String first = lab.format(new Date(dayStart(keys.get(0))));
        String last = "Aujourd'hui";
        hrvTrend.set(hrv, base > 0 ? (float) (base * 0.8) : -1, base > 0 ? (float) (base * 1.2) : -1, first, last);
        restTrend.set(rest, -1, -1, first, last);

        if (hN == 0) hrvTrendSub.setText("Pas encore de mesure sur cette période.");
        else hrvTrendSub.setText("Moyenne " + Math.round(mean) + " ms"
                + (base > 0 ? " · zone habituelle " + Math.round(base * 0.8) + " à " + Math.round(base * 1.2) + " ms"
                : " · ta zone habituelle apparaît après 3 jours"));

        if (rN == 0) restTrendSub.setText("Pas encore de mesure sur cette période.");
        else {
            long rm = Math.round(rSum / rN);
            String t = "Moyenne " + rm + " bpm";
            if (prN > 0) {
                long diff = rm - Math.round(prSum / prN);
                if (diff <= -2) t += " · " + (-diff) + " bpm plus bas qu'avant";
                else if (diff >= 2) t += " · " + diff + " bpm plus haut qu'avant";
                else t += " · stable";
            }
            restTrendSub.setText(t);
        }

        long now = System.currentTimeMillis();
        long from = dayStart(keys.get(0));
        long prevFrom = dayStart(prevKeys.get(0));
        int moments = countMoments(from, now + 1);
        int prevMoments = countMoments(prevFrom, from);
        momentsValue.setText(String.valueOf(moments));
        if (moments == 0 && prevMoments == 0) momentsSub.setText("Aucun moment noté sur cette période.");
        else momentsSub.setText("Contre " + prevMoments + " sur la période précédente.");

        // Heatmap: last 7 days
        ArrayList<String> hk = lastDays(7, 0);
        float[][] grid = new float[7][6];
        String[] rowLabels = new String[7];
        SimpleDateFormat rl = new SimpleDateFormat("EEE d", Locale.FRANCE);
        for (int r = 0; r < 7; r++) {
            String k = hk.get(6 - r);
            rowLabels[r] = r == 0 ? "Auj." : rl.format(new Date(dayStart(k)));
            double[] d = days.get(k);
            for (int p = 0; p < 6; p++) {
                grid[r][p] = (d != null && d[6 + p * 2] > 0) ? (float) (d[5 + p * 2] / d[6 + p * 2]) : -1;
            }
        }
        heatmap.set(grid, rowLabels);

        // Insight
        int withData = Math.max(hN, rN);
        String insight;
        if (withData < 2) {
            insight = "Garde ROAZ ouvert avec ton bracelet quelques jours : tes tendances vont se dessiner ici, jour après jour.";
        } else {
            StringBuilder sb = new StringBuilder();
            if (mean > 0 && prev > 0) {
                int pct = (int) Math.round((mean - prev) / prev * 100);
                if (pct >= 5) sb.append("Ta HRV moyenne monte de ").append(pct).append(" % par rapport à la période précédente : ton corps récupère mieux.");
                else if (pct <= -5) sb.append("Ta HRV moyenne baisse de ").append(-pct).append(" % par rapport à la période précédente. Accorde-toi un peu plus de repos.");
                else sb.append("Ta HRV reste stable par rapport à la période précédente.");
            } else if (mean > 0) {
                sb.append("Ta HRV moyenne est de ").append(Math.round(mean)).append(" ms sur cette période.");
            }
            int best = -1;
            double bestAvg = -1;
            for (int p = 0; p < 6; p++) {
                if (per[p * 2 + 1] >= 2) {
                    double a = per[p * 2] / per[p * 2 + 1];
                    if (a > bestAvg) {
                        bestAvg = a;
                        best = p;
                    }
                }
            }
            if (best >= 0) {
                if (sb.length() > 0) sb.append(' ');
                if (bestAvg >= 34) sb.append("Ton stress monte surtout ").append(PERIOD_NAMES[best]).append('.');
                else sb.append("Ton stress reste plutôt calme tout au long de la journée.");
            }
            insight = sb.length() > 0 ? sb.toString() : "Continue de porter ton bracelet : chaque jour affine ce que ROAZ comprend de toi.";
        }
        insightText.setText(insight);
    }

    // ------------------------------------------------------------ Stress nudge

    void vibrate(long ms) {
        try {
            Vibrator vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vib != null) vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------ Alerts

    static final String CH_ALERTS = "alerts";

    void createChannels() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel a = new NotificationChannel(CH_ALERTS, "Alertes de stress et de pouls", NotificationManager.IMPORTANCE_HIGH);
        a.setDescription("Te prévient quand ton stress ou ton pouls restent élevés.");
        nm.createNotificationChannel(a);
        NotificationChannel m = new NotificationChannel(MonitorService.CHANNEL, "Écoute en arrière-plan", NotificationManager.IMPORTANCE_LOW);
        m.setDescription("Garde ROAZ connecté à ton bracelet quand l'écran est éteint.");
        nm.createNotificationChannel(m);
    }

    boolean alertsOn() {
        return prefs().getBoolean("alerts_on", true);
    }

    int quietFrom() {
        return prefs().getInt("quiet_from", 23);
    }

    int quietTo() {
        return prefs().getInt("quiet_to", 7);
    }

    boolean isQuiet() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        int f = quietFrom(), t = quietTo();
        if (f == t) return false;
        return f > t ? (h >= f || h < t) : (h >= f && h < t);
    }

    int hrAlertThreshold() {
        return (int) Math.round(hrMax() * 0.7);
    }

    boolean sportMode() {
        return System.currentTimeMillis() < sportUntil;
    }

    void notifyUser(int id, String title, String body, boolean openBreath) {
        if (!alertsOn() || isQuiet()) return;
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            if (openBreath) i.putExtra("breathe", true);
            PendingIntent pi = PendingIntent.getActivity(this, id, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n = new Notification.Builder(this, CH_ALERTS)
                    .setSmallIcon(R.drawable.ic_stat_roaz)
                    .setColor(SAGE)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(new Notification.BigTextStyle().bigText(body))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(id, n);
        } catch (Exception ignored) {
        }
    }

    void checkAlerts() {
        long now = System.currentTimeMillis();
        boolean resting = lastHr > 0 && hrZone(lastHr) == 0;

        // Stress in the red, at rest, for 5 minutes
        if (lastStress >= 67 && resting && !breathing) {
            if (highStressSince == 0) highStressSince = now;
            if (now - highStressSince > 300000 && now - lastNudge > 1800000) {
                lastNudge = now;
                stressAlerted = true;
                nowMessage.setText("Ton stress est élevé depuis quelques minutes. Et si on respirait ensemble ?");
                notifyUser(2, "Ton stress est dans le rouge", "Depuis 5 minutes. Et si on respirait ensemble ? Touche ici pour commencer.", true);
            }
        } else {
            highStressSince = 0;
        }

        // Back to calm after an alert
        if (stressAlerted && lastStress >= 0 && lastStress < 34) {
            stressAlerted = false;
            notifyUser(3, "Ton stress est redescendu", "Bien joué. Ton corps a retrouvé son calme.", false);
        }

        // Heart rate above the personal threshold for 10 minutes, outside sport mode
        if (lastHr >= hrAlertThreshold() && !sportMode()) {
            if (highHrSince == 0) highHrSince = now;
            if (now - highHrSince > 600000 && now - lastHrAlert > 1800000) {
                lastHrAlert = now;
                notifyUser(4, "Ton pouls reste élevé", "Au-dessus de " + hrAlertThreshold()
                        + " bpm depuis 10 minutes. Si tu ne fais pas de sport, pose-toi un instant et respire.", true);
            }
        } else {
            highHrSince = 0;
        }
    }

    LinearLayout buildAlertsCard() {
        LinearLayout cd = card();
        cd.setLayoutParams(lp(MATCH, WRAP, dp(16)));
        cardTitle(cd, "Alertes", null);
        alertsInfo = text("", 13, MUTED, 400);
        alertsInfo.setLineSpacing(dp(2), 1f);
        alertsInfo.setPadding(0, dp(2), 0, dp(10));
        cd.addView(alertsInfo);
        LinearLayout r = row();
        alertsChip = chip("");
        alertsChip.setOnClickListener(v -> {
            prefs().edit().putBoolean("alerts_on", !alertsOn()).apply();
            renderAlerts();
        });
        sportChip = chip("");
        sportChip.setOnClickListener(v -> {
            sportUntil = sportMode() ? 0 : System.currentTimeMillis() + 2 * 3600000L;
            highHrSince = 0;
            renderAlerts();
        });
        r.addView(alertsChip);
        r.addView(sportChip);
        cd.addView(r);
        quietText = text("", 13, SOFT, 400);
        quietText.setPadding(0, dp(12), 0, 0);
        quietText.setOnClickListener(v -> askQuietHours());
        cd.addView(quietText);
        return cd;
    }

    void renderAlerts() {
        if (alertsChip == null) return;
        styleChip(alertsChip, alertsOn(), true);
        alertsChip.setText(alertsOn() ? "Alertes actives" : "Alertes coupées");
        boolean sport = sportMode();
        styleChip(sportChip, sport, true);
        sportChip.setText(sport ? "Mode sport, 2 h" : "Mode sport");
        alertsInfo.setText("Stress dans le rouge pendant 5 min, au repos. Pouls au-dessus de "
                + hrAlertThreshold() + " bpm pendant 10 min. Une pause de 30 min entre deux alertes.");
        quietText.setText(String.format(Locale.FRANCE, "Silence de %d h à %d h · modifier", quietFrom(), quietTo()));
    }

    void askQuietHours() {
        TimePickerDialog from = new TimePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog, (v1, h1, m1) -> {
            TimePickerDialog to = new TimePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog, (v2, h2, m2) -> {
                prefs().edit().putInt("quiet_from", h1).putInt("quiet_to", h2).apply();
                renderAlerts();
            }, quietTo(), 0, true);
            to.setTitle("Fin du silence");
            to.show();
        }, quietFrom(), 0, true);
        from.setTitle("Début du silence");
        from.show();
    }

    void startMonitor() {
        if (serviceOn) return;
        try {
            startForegroundService(new Intent(this, MonitorService.class));
            serviceOn = true;
        } catch (Exception ignored) {
        }
    }

    void stopMonitor() {
        try {
            stopService(new Intent(this, MonitorService.class));
        } catch (Exception ignored) {
        }
        serviceOn = false;
    }

    // ------------------------------------------------------------ Bluetooth

    boolean hasBtPermission() {
        if (Build.VERSION.SDK_INT >= 31) {
            return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        askedNotif = true;
        if (hasBtPermission()) connect();
        else setStatus("Sans l'autorisation « Appareils à proximité », ROAZ ne peut pas parler au bracelet.");
    }

    BluetoothDevice findStrap(BluetoothAdapter adapter) {
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            for (BluetoothDevice d : bonded) {
                String n = d.getName();
                if (n != null && (n.startsWith("WHOOP") || n.startsWith("W "))) return d;
            }
        } catch (SecurityException e) {
            return null;
        }
        return null;
    }

    void connect() {
        boolean needNotif = Build.VERSION.SDK_INT >= 33 && !askedNotif
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
        if (!hasBtPermission() || needNotif) {
            ArrayList<String> perms = new ArrayList<>();
            if (!hasBtPermission()) perms.add(Manifest.permission.BLUETOOTH_CONNECT);
            if (needNotif) perms.add(Manifest.permission.POST_NOTIFICATIONS);
            askedNotif = true;
            requestPermissions(perms.toArray(new String[0]), 1);
            return;
        }
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            setStatus("Active le Bluetooth du téléphone, puis réessaie.");
            return;
        }
        BluetoothDevice strap = findStrap(adapter);
        if (strap == null) {
            setStatus("Aucun bracelet appairé trouvé. Appaire-le une fois dans les réglages Bluetooth.");
            return;
        }
        wantConnected = true;
        renderConn();
        startMonitor();
        try {
            setStatus("Connexion au bracelet…");
            if (gatt != null) {
                gatt.close();
                gatt = null;
            }
            gatt = strap.connectGatt(this, false, callback, BluetoothDevice.TRANSPORT_LE);
        } catch (SecurityException e) {
            setStatus("Autorisation Bluetooth refusée.");
        }
    }

    void disconnect() {
        wantConnected = false;
        connected = false;
        try {
            if (gatt != null) {
                gatt.disconnect();
                gatt.close();
            }
        } catch (SecurityException ignored) {
        }
        gatt = null;
        stopMonitor();
        renderConn();
        renderNow();
        setStatus("Bracelet déconnecté.");
    }

    final BluetoothGattCallback callback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int st, int newState) {
            try {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    setStatus("Recherche du signal cardiaque…");
                    g.discoverServices();
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    ui.post(() -> {
                        connected = false;
                        renderConn();
                    });
                    if (wantConnected) {
                        setStatus("Connexion perdue. Nouvelle tentative…");
                        ui.postDelayed(() -> {
                            if (wantConnected) connect();
                        }, 3000);
                    }
                }
            } catch (SecurityException e) {
                setStatus("Autorisation Bluetooth refusée.");
            }
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onServicesDiscovered(BluetoothGatt g, int st) {
            try {
                BluetoothGattService s = g.getService(HR_SERVICE);
                BluetoothGattCharacteristic c = s == null ? null : s.getCharacteristic(HR_MEASUREMENT);
                if (c == null) {
                    setStatus("Le bracelet ne montre pas de signal cardiaque.");
                    return;
                }
                g.setCharacteristicNotification(c, true);
                BluetoothGattDescriptor d = c.getDescriptor(CCCD);
                if (d != null) {
                    if (Build.VERSION.SDK_INT >= 33) {
                        g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    } else {
                        d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                        g.writeDescriptor(d);
                    }
                }
                setStatus("Écoute de ton cœur…");
            } catch (SecurityException e) {
                setStatus("Autorisation Bluetooth refusée.");
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            onHeartData(value);
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            onHeartData(c.getValue());
        }
    };

    void onHeartData(byte[] v) {
        if (v == null || v.length < 2) return;
        int flags = v[0] & 0xff;
        int i;
        int hr;
        if ((flags & 1) != 0) {
            if (v.length < 3) return;
            hr = (v[1] & 0xff) | ((v[2] & 0xff) << 8);
            i = 3;
        } else {
            hr = v[1] & 0xff;
            i = 2;
        }
        if ((flags & 8) != 0) i += 2;
        long now = System.currentTimeMillis();
        ArrayList<Integer> rrs = new ArrayList<>();
        if ((flags & 16) != 0) {
            while (i + 1 < v.length) {
                int raw = (v[i] & 0xff) | ((v[i + 1] & 0xff) << 8);
                rrs.add(Math.round(raw * 1000f / 1024f));
                i += 2;
            }
        }
        final int fhr = hr;
        ui.post(() -> addSample(now, fhr, rrs));
    }

    void addSample(long now, int hr, ArrayList<Integer> rrs) {
        if (hr <= 0) return;
        if (!connected) {
            connected = true;
            renderConn();
            statusText.setText("");
        }
        lastHr = hr;
        hrLog.add(new long[]{now, hr});
        while (!hrLog.isEmpty() && now - hrLog.get(0)[0] > 300000) hrLog.remove(0);
        for (int ms : rrs) rrLog.add(new long[]{now, ms});
        while (!rrLog.isEmpty() && now - rrLog.get(0)[0] > 120000) rrLog.remove(0);

        lastRmssd = rmssd(now);
        lastStress = lastRmssd > 0 ? stressScore(lastRmssd) : -1;
        record(now);
        renderNow();
        checkAlerts();
    }

    int rmssd(long now) {
        ArrayList<Integer> w = new ArrayList<>();
        for (long[] r : rrLog) {
            if (now - r[0] < 60000 && r[1] > 300 && r[1] < 2000) w.add((int) r[1]);
        }
        if (w.size() < 10) return -1;
        double s = 0;
        int n = 0;
        for (int k = 1; k < w.size(); k++) {
            int d = w.get(k) - w.get(k - 1);
            if (Math.abs(d) > 250) continue;
            s += (double) d * d;
            n++;
        }
        if (n < 5) return -1;
        return (int) Math.round(Math.sqrt(s / n));
    }

    // ------------------------------------------------------------ Breathing

    /** Returns {phase index, eased progress 0..1, seconds left in phase}. */
    float[] phaseState(long elapsed) {
        float[] secs = PHASE_SECS[pattern];
        float cycle = 0;
        for (float s : secs) cycle += s;
        float t = (elapsed / 1000f) % cycle;
        int i = 0;
        while (i < secs.length - 1 && t >= secs[i]) {
            t -= secs[i];
            i++;
        }
        float q = Math.min(1f, t / secs[i]);
        float e = (float) ((1 - Math.cos(Math.PI * q)) / 2);
        return new float[]{i, e, (float) Math.ceil(secs[i] - t)};
    }

    final Runnable breathTick = new Runnable() {
        @Override
        public void run() {
            if (!breathing) return;
            long el = System.currentTimeMillis() - breathStart;
            long total = durationMin * 60000L;
            if (el >= total) {
                stopBreath(true);
                return;
            }
            float cycle = 0;
            for (float s : PHASE_SECS[pattern]) cycle += s;
            long key = (long) (el / 1000f / cycle) * 10 + (long) phaseState(el)[0];
            if (key != lastPhaseKey) {
                if (lastPhaseKey >= 0) vibrate(25);
                lastPhaseKey = key;
            }
            long left = (total - el) / 1000;
            breathLive.setText(String.format(Locale.FRANCE, "%d:%02d restantes", left / 60, left % 60)
                    + (lastHr > 0 ? " · " + lastHr + " bpm" : ""));
            ui.postDelayed(this, 100);
        }
    };

    void startBreath() {
        breathing = true;
        breathStart = System.currentTimeMillis();
        startHr = lastHr;
        startRmssd = lastRmssd;
        lastPhaseKey = -1;
        breathResult.setText("");
        btnBreathStart.setText("Terminer la séance");
        btnBreathStart.setTextColor(INK);
        btnBreathStart.setBackground(rounded(CARD, LINE, 18));
        renderBreathOptions();
        breathView.invalidate();
        ui.post(breathTick);
    }

    void stopBreath(boolean completed) {
        if (!breathing) return;
        breathing = false;
        ui.removeCallbacks(breathTick);
        long el = System.currentTimeMillis() - breathStart;
        if (completed) vibrate(300);
        btnBreathStart.setText("Commencer");
        btnBreathStart.setTextColor(BG);
        btnBreathStart.setBackground(rounded(SAGE, 0, 18));
        StringBuilder r = new StringBuilder();
        if (completed) r.append("Séance terminée. ");
        if (startHr > 0 && lastHr > 0) {
            int d = startHr - lastHr;
            if (d > 0) r.append("Ton cœur est passé de ").append(startHr).append(" à ").append(lastHr).append(" bpm.");
            else r.append("Ton cœur est à ").append(lastHr).append(" bpm.");
        }
        if (startRmssd > 0 && lastRmssd > startRmssd) {
            r.append(" Ta HRV est montée de ").append(startRmssd).append(" à ").append(lastRmssd).append(" ms.");
        }
        if (startHr <= 0 || lastHr <= 0) {
            long mins = Math.round(el / 60000.0);
            r.append(mins >= 1 ? mins + " min de calme offertes à toi-même." : "Chaque souffle compte.");
        }
        String result = r.toString().trim();
        breathResult.setText(result);
        nowMessage.setText(result);
        breathLive.setText("");
        renderBreathOptions();
        breathView.invalidate();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        wantConnected = false;
        breathing = false;
        ui.removeCallbacksAndMessages(null);
        stopMonitor();
        try {
            if (gatt != null) gatt.close();
        } catch (SecurityException ignored) {
        }
    }

    // ------------------------------------------------------------ Views

    /** The living circle: stress score on a 270 degree arc, with a slowly breathing core. */
    class LivingView extends View {
        final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF box = new RectF();

        LivingView(Context c) {
            super(c);
            track.setStyle(Paint.Style.STROKE);
            track.setStrokeCap(Paint.Cap.ROUND);
            track.setColor(TRACK);
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeCap(Paint.Cap.ROUND);
            ring.setStyle(Paint.Style.STROKE);
            big.setColor(INK);
            big.setTextAlign(Paint.Align.CENTER);
            big.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            small.setTextAlign(Paint.Align.CENTER);
            small.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float r = Math.min(w, h) / 2f - dp(14);
            int col = lastStress >= 0 ? stressColor(lastStress) : FAINT;

            double t = SystemClock.uptimeMillis() / 1000.0;
            float b = (float) ((1 - Math.cos(2 * Math.PI * t / 10.0)) / 2);
            float br = r * (0.74f + 0.06f * b);
            glow.setShader(new RadialGradient(cx, cy - r * 0.05f, br,
                    new int[]{alpha(col, 80), alpha(col, 24), alpha(col, 0)},
                    new float[]{0f, 0.7f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, br, glow);
            ring.setStrokeWidth(dp(1));
            ring.setColor(alpha(col, 46));
            cv.drawCircle(cx, cy, r * 0.78f, ring);

            float stroke = dp(10);
            track.setStrokeWidth(stroke);
            arc.setStrokeWidth(stroke);
            box.set(cx - r, cy - r, cx + r, cy + r);
            cv.drawArc(box, 135, 270, false, track);
            if (lastStress >= 0) {
                arc.setColor(col);
                cv.drawArc(box, 135, Math.max(3f, 270f * lastStress / 100f), false, arc);
            }

            small.setTextSize(dp(12));
            small.setColor(MUTED);
            small.setLetterSpacing(0.08f);
            cv.drawText("Stress", cx, cy - dp(46), small);
            small.setLetterSpacing(0f);
            big.setTextSize(dp(74));
            cv.drawText(lastStress >= 0 ? String.valueOf(lastStress) : "--", cx, cy + dp(24), big);
            small.setTextSize(dp(15));
            String label;
            if (lastStress >= 0) {
                label = stressLabel(lastStress);
                small.setColor(col);
            } else {
                label = lastHr > 0 ? "Calcul en cours" : "En attente";
                small.setColor(MUTED);
            }
            cv.drawText(label, cx, cy + dp(54), small);
            if (isShown()) postInvalidateDelayed(50);
        }
    }

    /** The ROAZ wordmark: heavy forward-leaning letters and a heartbeat that settles. */
    class WordmarkView extends View {
        final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint pulse = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path letters = new Path();
        final Path zed = new Path();
        final Path beat = new Path();

        WordmarkView(Context c) {
            super(c);
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(28);
            ink.setStrokeCap(Paint.Cap.BUTT);
            ink.setStrokeJoin(Paint.Join.MITER);
            ink.setStrokeMiter(4);
            ink.setColor(INK);
            pulse.setStyle(Paint.Style.STROKE);
            pulse.setStrokeWidth(9);
            pulse.setStrokeCap(Paint.Cap.ROUND);
            pulse.setStrokeJoin(Paint.Join.ROUND);
            pulse.setColor(SAGE);
            letters.moveTo(14, 100);
            letters.lineTo(14, 0);
            letters.moveTo(14, 48);
            letters.cubicTo(14, 22, 32, 14, 62, 14);
            letters.addCircle(122, 50, 36, Path.Direction.CW);
            letters.addCircle(230, 50, 36, Path.Direction.CW);
            letters.moveTo(266, 0);
            letters.lineTo(266, 100);
            zed.moveTo(294, 14);
            zed.lineTo(364, 14);
            zed.lineTo(302, 86);
            zed.lineTo(372, 86);
            float[] pts = {386, 86, 398, 86, 410, 22, 424, 116, 434, 86, 454, 86, 462, 52, 472, 108, 479, 86,
                    499, 86, 504, 70, 510, 100, 514, 86, 584, 86};
            beat.moveTo(pts[0], pts[1]);
            for (int i = 2; i < pts.length; i += 2) beat.lineTo(pts[i], pts[i + 1]);
        }

        @Override
        protected void onDraw(Canvas cv) {
            float s = getHeight() / 146f;
            cv.save();
            cv.scale(s, s);
            cv.translate(26, 18);
            cv.skew(-0.2493f, 0);
            cv.drawPath(letters, ink);
            cv.drawPath(zed, ink);
            cv.drawPath(beat, pulse);
            cv.restore();
        }
    }

    /** Breathing guide: the circle grows and shrinks with the chosen rhythm. */
    class BreathView extends View {
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint cue = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);

        BreathView(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
            cue.setColor(INK);
            cue.setTextAlign(Paint.Align.CENTER);
            cue.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            small.setTextAlign(Paint.Align.CENTER);
            small.setColor(SOFT);
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float rMax = Math.min(w, h) / 2f - dp(10);
            float rMin = rMax * 0.48f;
            float k;
            String label;
            String count = "";
            if (breathing) {
                long el = System.currentTimeMillis() - breathStart;
                float[] st = phaseState(el);
                int i = (int) st[0];
                float from = PHASE_FROM[pattern][i], to = PHASE_TO[pattern][i];
                k = from + (to - from) * st[1];
                label = PHASE_LABELS[pattern][i];
                count = String.valueOf((int) st[2]);
            } else {
                double t = SystemClock.uptimeMillis() / 1000.0;
                k = 0.25f + 0.08f * (float) ((1 - Math.cos(2 * Math.PI * t / 8.0)) / 2);
                label = "Prêt";
            }
            float r = rMin + (rMax - rMin) * k;

            ring.setStrokeWidth(dp(1));
            ring.setColor(alpha(SAGE, 60));
            cv.drawCircle(cx, cy, rMax, ring);
            ring.setColor(alpha(SAGE, 30));
            cv.drawCircle(cx, cy, rMin, ring);
            fill.setShader(new RadialGradient(cx, cy, Math.max(1f, r),
                    new int[]{alpha(SAGE, 120), alpha(SAGE, 60), alpha(SAGE, 18)},
                    new float[]{0f, 0.75f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, r, fill);

            cue.setTextSize(dp(30));
            cv.drawText(label, cx, cy + dp(8), cue);
            if (!count.isEmpty()) {
                small.setTextSize(dp(15));
                cv.drawText(count, cx, cy + dp(36), small);
            }
            if (breathing) postInvalidateOnAnimation();
            else if (isShown()) postInvalidateDelayed(60);
        }
    }

    /** Hourly stress bars for today. */
    class DayBarsView extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);

        DayBarsView(Context c) {
            super(c);
            t.setColor(MUTED);
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float labelH = dp(20);
            float chartH = h - labelH;
            float gap = dp(3);
            float bw = (w - gap * 23) / 24f;
            boolean today = hoursDay.equals(dayKey(System.currentTimeMillis()));
            int cur = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            for (int i = 0; i < 24; i++) {
                float x = i * (bw + gap);
                double n = today ? hours[i * 2 + 1] : 0;
                if (n > 0) {
                    double v = hours[i * 2] / n;
                    float bh = Math.max(dp(4), (float) (chartH * (0.15 + 0.85 * v / 100.0)));
                    p.setColor(stressColor(v));
                    cv.drawRoundRect(x, chartH - bh, x + bw, chartH, dp(2), dp(2), p);
                } else {
                    p.setColor(alpha(FAINT, 150));
                    cv.drawRoundRect(x, chartH - dp(3), x + bw, chartH, dp(1.5f), dp(1.5f), p);
                }
                if (i == cur) {
                    p.setColor(INK);
                    cv.drawCircle(x + bw / 2f, chartH + dp(5), dp(2), p);
                }
            }
            t.setTextSize(dp(11));
            String[] labels = {"0h", "6h", "12h", "18h"};
            for (int k = 0; k < 4; k++) {
                float x = k * 6 * (bw + gap);
                cv.drawText(labels[k], x, h - dp(1), t);
            }
        }
    }

    /** Daily series as a line with a usual band, or as bars. */
    class SeriesView extends View {
        final boolean bars;
        final int color;
        final String unit;
        float[] vals = new float[0];
        float lo = -1, hi = -1;
        String first = "", last = "";
        final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path = new Path();

        SeriesView(Context c, boolean bars, int color, String unit) {
            super(c);
            this.bars = bars;
            this.color = color;
            this.unit = unit;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
            t.setColor(MUTED);
        }

        void set(float[] v, float lo, float hi, String first, String last) {
            this.vals = v;
            this.lo = lo;
            this.hi = hi;
            this.first = first;
            this.last = last;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            t.setTextSize(dp(11));
            float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
            int present = 0;
            for (float v : vals) {
                if (v < 0) continue;
                min = Math.min(min, v);
                max = Math.max(max, v);
                present++;
            }
            if (present == 0) {
                t.setTextAlign(Paint.Align.CENTER);
                t.setTextSize(dp(13));
                cv.drawText("Pas encore de données", w / 2f, h / 2f, t);
                return;
            }
            float dMin = min, dMax = max;
            if (lo > 0) min = Math.min(min, lo);
            if (hi > 0) max = Math.max(max, hi);
            float span = Math.max(6f, max - min);
            min -= span * 0.15f;
            max += span * 0.15f;
            if (bars) min = Math.max(0, min - span * 0.3f);

            float left = 0, right = w - dp(44), top = dp(8), bottom = h - dp(22);
            int n = vals.length;
            float step = n > 1 ? (right - left) / (n - 1) : 0;

            if (lo > 0 && hi > 0) {
                fill.setColor(alpha(color, 30));
                float y1 = bottom - (hi - min) / (max - min) * (bottom - top);
                float y2 = bottom - (lo - min) / (max - min) * (bottom - top);
                cv.drawRoundRect(left, y1, right, y2, dp(6), dp(6), fill);
            }

            if (bars) {
                float slot = (right - left) / n;
                float bw = Math.max(dp(2), slot * 0.6f);
                fill.setColor(color);
                for (int i = 0; i < n; i++) {
                    if (vals[i] < 0) continue;
                    float x = left + slot * i + (slot - bw) / 2f;
                    float y = bottom - (vals[i] - min) / (max - min) * (bottom - top);
                    cv.drawRoundRect(x, y, x + bw, bottom, Math.min(bw / 2f, dp(4)), Math.min(bw / 2f, dp(4)), fill);
                }
            } else {
                line.setColor(color);
                line.setStrokeWidth(dp(2.5f));
                path.reset();
                boolean started = false;
                fill.setColor(color);
                for (int i = 0; i < n; i++) {
                    if (vals[i] < 0) continue;
                    float x = n > 1 ? left + step * i : (left + right) / 2f;
                    float y = bottom - (vals[i] - min) / (max - min) * (bottom - top);
                    if (!started) {
                        path.moveTo(x, y);
                        started = true;
                    } else path.lineTo(x, y);
                    if (n <= 31) cv.drawCircle(x, y, dp(3), fill);
                }
                cv.drawPath(path, line);
            }

            t.setTextAlign(Paint.Align.LEFT);
            float yMax = bottom - (dMax - min) / (max - min) * (bottom - top);
            float yMin = bottom - (dMin - min) / (max - min) * (bottom - top);
            cv.drawText(Math.round(dMax) + " " + unit, right + dp(6), yMax + dp(4), t);
            if (Math.abs(yMin - yMax) > dp(14)) cv.drawText(Math.round(dMin) + " " + unit, right + dp(6), yMin + dp(4), t);
            cv.drawText(first, left, h - dp(2), t);
            t.setTextAlign(Paint.Align.RIGHT);
            cv.drawText(last, right, h - dp(2), t);
        }
    }

    /** Stress by time of day over the last 7 days. */
    class HeatmapView extends View {
        float[][] grid = new float[0][0];
        String[] rows = new String[0];
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);

        HeatmapView(Context c) {
            super(c);
            t.setColor(MUTED);
        }

        void set(float[][] g, String[] r) {
            grid = g;
            rows = r;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            if (grid.length == 0) return;
            float w = getWidth(), h = getHeight();
            float labelW = dp(52), headerH = dp(20), gap = dp(4);
            int nr = grid.length;
            float cw = (w - labelW - gap * 5) / 6f;
            float ch = (h - headerH - gap * (nr - 1)) / nr;
            t.setTextSize(dp(10));
            t.setTextAlign(Paint.Align.CENTER);
            for (int c = 0; c < 6; c++) {
                cv.drawText(PERIODS[c], labelW + c * (cw + gap) + cw / 2f, dp(12), t);
            }
            t.setTextSize(dp(12));
            for (int r = 0; r < nr; r++) {
                float y = headerH + r * (ch + gap);
                t.setTextAlign(Paint.Align.LEFT);
                cv.drawText(rows[r], 0, y + ch / 2f + dp(4), t);
                for (int c = 0; c < 6; c++) {
                    float x = labelW + c * (cw + gap);
                    float v = grid[r][c];
                    p.setColor(v < 0 ? alpha(FAINT, 60) : alpha(stressColor(v), 70 + (int) (v * 1.6f)));
                    cv.drawRoundRect(x, y, x + cw, y + ch, dp(6), dp(6), p);
                }
            }
        }
    }
}

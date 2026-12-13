package com.psserbye.pulse;

import android.Manifest;
import android.app.Activity;
import android.app.DatePickerDialog;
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
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * PULSE 0.2
 * Live heart rate with personal zones, HRV compared to a personal baseline,
 * indicative stress level, guided breathing, gentle stress reminder and journal.
 *
 * (c) 2026 Eric Tshibangu Lubula. All rights reserved.
 */
public class MainActivity extends Activity {

    static final UUID HR_SERVICE = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb");
    static final UUID HR_MEASUREMENT = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb");
    static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    // Calm, contemporary palette
    static final int BG = Color.rgb(18, 20, 23);
    static final int SURFACE = Color.rgb(27, 30, 35);
    static final int LINE = Color.rgb(42, 46, 53);
    static final int INK = Color.rgb(232, 230, 225);
    static final int MUTED = Color.rgb(140, 145, 153);
    static final int ACCENT = Color.rgb(143, 184, 170);

    // Level colours, soft and readable
    static final int C_BLUE = Color.rgb(122, 154, 186);
    static final int C_SAGE = Color.rgb(127, 179, 160);
    static final int C_SAND = Color.rgb(214, 185, 128);
    static final int C_AMBER = Color.rgb(214, 156, 104);
    static final int C_CORAL = Color.rgb(210, 128, 110);
    static final int C_RED = Color.rgb(190, 98, 98);

    final Handler ui = new Handler(Looper.getMainLooper());

    BluetoothGatt gatt;
    boolean wantConnected = false;

    final ArrayList<long[]> hrLog = new ArrayList<>();
    final ArrayList<long[]> rrLog = new ArrayList<>();
    int lastHr = -1;
    int lastRmssd = -1;
    int lastStress = -1;
    long highStressSince = 0;
    long lastNudge = 0;
    long lastBaselineSave = 0;

    TextView status, sessionText, journalText, ageText;
    TextView hrValue, hrLevel, hrvValue, hrvLevel, stressValue, stressLevel;
    MeterView hrMeter, hrvMeter, stressMeter;
    Button btnConnect, btnBreath, btnAnxious;
    GaugeView gauge;
    ChartView chart;

    boolean breathing = false;
    long breathStart = 0;
    int breathStartHr = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        buildUi();
        renderJournal();
        renderAge();
        if (birthYear() <= 0) ui.postDelayed(this::askBirthDate, 400);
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
                    if (lastHr > 0) refreshLevels();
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

    // ------------------------------------------------------------ UI helpers

    int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    TextView text(String s, float size, int color, int weight) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        String family = weight >= 600 ? "sans-serif-medium" : (weight <= 300 ? "sans-serif-light" : "sans-serif");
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

    Button button(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(primary ? BG : INK);
        b.setBackground(rounded(primary ? ACCENT : SURFACE, primary ? 0 : LINE, 16));
        b.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    LinearLayout metricCard(String title, TextView value, String unit, TextView level, MeterView meter) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(rounded(SURFACE, LINE, 18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        card.setLayoutParams(lp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = text(title, 14, MUTED, 400);
        top.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        level.setPadding(dp(10), dp(3), dp(10), dp(3));
        level.setBackground(rounded(LINE, 0, 20));
        top.addView(level);
        card.addView(top);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.BOTTOM);
        row.addView(value);
        TextView u = text(" " + unit, 14, MUTED, 400);
        u.setPadding(0, 0, 0, dp(6));
        row.addView(u);
        card.addView(row);

        meter.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10)));
        card.addView(meter);
        return card;
    }

    void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(24), dp(20), dp(40));
        scroll.addView(root);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = text("PULSE", 20, INK, 600);
        brand.setLetterSpacing(0.12f);
        header.addView(brand, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        String today = new SimpleDateFormat("EEEE d MMMM", Locale.FRANCE).format(new Date());
        header.addView(text(today.substring(0, 1).toUpperCase(Locale.FRANCE) + today.substring(1), 14, MUTED, 400));
        root.addView(header);

        gauge = new GaugeView(this);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(290));
        glp.topMargin = dp(8);
        root.addView(gauge, glp);

        status = text("Touche « Connecter le bracelet » pour commencer.", 14, MUTED, 400);
        status.setGravity(Gravity.CENTER);
        root.addView(status);

        hrValue = text("--", 34, INK, 300);
        hrLevel = text("--", 13, INK, 600);
        hrMeter = new MeterView(this, new int[]{C_BLUE, C_SAGE, C_SAND, C_AMBER, C_CORAL, C_RED});
        root.addView(metricCard("Pouls", hrValue, "bpm", hrLevel, hrMeter));

        hrvValue = text("--", 34, INK, 300);
        hrvLevel = text("--", 13, INK, 600);
        hrvMeter = new MeterView(this, new int[]{C_CORAL, C_SAND, C_SAGE});
        root.addView(metricCard("Variabilité cardiaque (HRV)", hrvValue, "ms", hrvLevel, hrvMeter));

        stressValue = text("--", 34, INK, 300);
        stressLevel = text("--", 13, INK, 600);
        stressMeter = new MeterView(this, new int[]{C_SAGE, C_SAND, C_CORAL});
        root.addView(metricCard("Stress", stressValue, "/ 100", stressLevel, stressMeter));

        ageText = text("", 13, MUTED, 400);
        ageText.setPadding(0, dp(10), 0, 0);
        ageText.setOnClickListener(v -> askBirthDate());
        root.addView(ageText);

        btnConnect = button("Connecter le bracelet", false);
        btnBreath = button("Respirer", true);
        btnAnxious = button("Je me sens angoissé", false);
        root.addView(btnConnect);
        root.addView(btnBreath);
        root.addView(btnAnxious);

        sessionText = text("", 15, ACCENT, 400);
        sessionText.setGravity(Gravity.CENTER);
        sessionText.setPadding(0, dp(12), 0, 0);
        root.addView(sessionText);

        TextView chartTitle = text("Pouls, 5 dernières minutes", 14, MUTED, 400);
        chartTitle.setPadding(0, dp(22), 0, dp(8));
        root.addView(chartTitle);
        chart = new ChartView(this);
        root.addView(chart, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(140)));

        TextView jTitle = text("Journal des moments d'angoisse", 14, MUTED, 400);
        jTitle.setPadding(0, dp(24), 0, dp(8));
        root.addView(jTitle);
        journalText = text("", 14, INK, 400);
        journalText.setLineSpacing(dp(4), 1f);
        journalText.setPadding(dp(16), dp(14), dp(16), dp(14));
        journalText.setBackground(rounded(SURFACE, LINE, 18));
        root.addView(journalText);

        TextView note = text("Outil d'écoute de soi, pas un appareil médical. Les niveaux sont indicatifs.\n© 2026 Éric Tshibangu Lubula", 12, MUTED, 400);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, dp(24), 0, 0);
        root.addView(note);

        setContentView(scroll);

        btnConnect.setOnClickListener(v -> {
            if (wantConnected) disconnect();
            else connect();
        });
        btnBreath.setOnClickListener(v -> {
            if (breathing) stopBreath();
            else startBreath();
        });
        btnAnxious.setOnClickListener(v -> markAnxious());
    }

    void setStatus(String s) {
        ui.post(() -> status.setText(s));
    }

    // ------------------------------------------------------------ Levels

    static final String[] HR_ZONES = {"Repos", "Zone 1 · Léger", "Zone 2 · Endurance", "Zone 3 · Tempo", "Zone 4 · Seuil", "Zone 5 · Maximum"};
    static final int[] HR_COLORS = {C_BLUE, C_SAGE, C_SAND, C_AMBER, C_CORAL, C_RED};

    int hrZone(int hr) {
        double p = hr / (double) hrMax();
        if (p < 0.5) return 0;
        if (p < 0.6) return 1;
        if (p < 0.7) return 2;
        if (p < 0.8) return 3;
        if (p < 0.9) return 4;
        return 5;
    }

    /** Personal HRV baseline: mean of daily averages over the last 14 days, or -1 if fewer than 3 days. */
    double hrvBaseline() {
        String s = prefs().getString("hrv_days", "");
        if (s.isEmpty()) return -1;
        String today = dayKey();
        double sum = 0;
        int n = 0;
        for (String part : s.split(";")) {
            String[] kv = part.split("=");
            if (kv.length != 2 || kv[0].equals(today)) continue;
            String[] sc = kv[1].split(",");
            if (sc.length != 2) continue;
            double total = Double.parseDouble(sc[0]);
            int count = Integer.parseInt(sc[1]);
            if (count > 0) {
                sum += total / count;
                n++;
            }
        }
        return n >= 3 ? sum / n : -1;
    }

    String dayKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    void saveHrvSample(int rmssd) {
        long now = System.currentTimeMillis();
        if (now - lastBaselineSave < 30000) return;
        lastBaselineSave = now;
        String today = dayKey();
        String s = prefs().getString("hrv_days", "");
        ArrayList<String> kept = new ArrayList<>();
        double total = rmssd;
        int count = 1;
        for (String part : s.split(";")) {
            if (part.isEmpty()) continue;
            String[] kv = part.split("=");
            if (kv.length != 2) continue;
            if (kv[0].equals(today)) {
                String[] sc = kv[1].split(",");
                if (sc.length == 2) {
                    total += Double.parseDouble(sc[0]);
                    count += Integer.parseInt(sc[1]);
                }
            } else kept.add(part);
        }
        while (kept.size() > 13) kept.remove(0);
        kept.add(today + "=" + Math.round(total) + "," + count);
        prefs().edit().putString("hrv_days", String.join(";", kept)).apply();
    }

    int stressScore(int rmssd) {
        double base = hrvBaseline();
        double ln = Math.log(Math.max(1, rmssd));
        double score;
        if (base > 0) {
            // 0 when HRV is 40 % above your baseline, 100 when it is 60 % below
            double ratio = rmssd / base;
            score = (1.4 - ratio) / (1.4 - 0.4) * 100.0;
        } else {
            score = (4.5 - ln) / (4.5 - 2.5) * 100.0;
        }
        return (int) Math.max(0, Math.min(100, Math.round(score)));
    }

    void setLevel(TextView chip, String label, int color) {
        chip.setText(label);
        chip.setTextColor(color);
        chip.setBackground(rounded(Color.argb(40, Color.red(color), Color.green(color), Color.blue(color)), 0, 20));
    }

    void refreshLevels() {
        if (lastHr > 0) {
            int z = hrZone(lastHr);
            hrValue.setText(String.valueOf(lastHr));
            setLevel(hrLevel, HR_ZONES[z], HR_COLORS[z]);
            hrMeter.set(Math.min(1f, Math.max(0f, (lastHr - 40f) / (hrMax() - 40f))), HR_COLORS[z]);
            gauge.zoneColor = HR_COLORS[z];
            gauge.zoneLabel = HR_ZONES[z];
        }
        if (lastRmssd > 0) {
            hrvValue.setText(String.valueOf(lastRmssd));
            double base = hrvBaseline();
            String label;
            int color;
            float pos;
            if (base > 0) {
                double r = lastRmssd / base;
                if (r < 0.8) { label = "Sous ta moyenne"; color = C_CORAL; }
                else if (r <= 1.2) { label = "Dans ta moyenne"; color = C_SAND; }
                else { label = "Au-dessus de ta moyenne"; color = C_SAGE; }
                pos = (float) Math.min(1, Math.max(0, (r - 0.4) / 1.2));
            } else {
                if (lastRmssd < 20) { label = "Basse"; color = C_CORAL; }
                else if (lastRmssd <= 45) { label = "Moyenne"; color = C_SAND; }
                else { label = "Bonne"; color = C_SAGE; }
                pos = Math.min(1f, lastRmssd / 80f);
            }
            setLevel(hrvLevel, label, color);
            hrvMeter.set(pos, color);

            lastStress = stressScore(lastRmssd);
            stressValue.setText(String.valueOf(lastStress));
            if (lastStress < 34) setLevel(stressLevel, "Calme", C_SAGE);
            else if (lastStress < 67) setLevel(stressLevel, "Modéré", C_SAND);
            else setLevel(stressLevel, "Élevé", C_CORAL);
            stressMeter.set(lastStress / 100f, lastStress < 34 ? C_SAGE : (lastStress < 67 ? C_SAND : C_CORAL));
        } else if (!rrLog.isEmpty()) {
            hrvValue.setText("…");
            setLevel(hrvLevel, "Calcul en cours", MUTED);
        }
        gauge.invalidate();
    }

    void checkStressNudge() {
        long now = System.currentTimeMillis();
        boolean resting = lastHr > 0 && hrZone(lastHr) == 0;
        if (lastStress >= 67 && resting && !breathing) {
            if (highStressSince == 0) highStressSince = now;
            if (now - highStressSince > 180000 && now - lastNudge > 1200000) {
                lastNudge = now;
                sessionText.setText("Ton stress est élevé depuis quelques minutes. Et si on respirait ensemble ?");
                try {
                    Vibrator vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                    if (vib != null) vib.vibrate(VibrationEffect.createOneShot(350, VibrationEffect.DEFAULT_AMPLITUDE));
                } catch (Exception ignored) {
                }
            }
        } else {
            highStressSince = 0;
        }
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
        if (hasBtPermission()) connect();
        else setStatus("Sans l'autorisation « Appareils à proximité », PULSE ne peut pas parler au bracelet.");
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
        if (!hasBtPermission()) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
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
        btnConnect.setText("Déconnecter le bracelet");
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
        btnConnect.setText("Connecter le bracelet");
        try {
            if (gatt != null) {
                gatt.disconnect();
                gatt.close();
            }
        } catch (SecurityException ignored) {
        }
        gatt = null;
        setStatus("Bracelet déconnecté.");
    }

    final BluetoothGattCallback callback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int st, int newState) {
            try {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    setStatus("Connecté. Recherche du signal cardiaque…");
                    g.discoverServices();
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED && wantConnected) {
                    setStatus("Connexion perdue. Nouvelle tentative…");
                    ui.postDelayed(() -> {
                        if (wantConnected) connect();
                    }, 3000);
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
        lastHr = hr;
        hrLog.add(new long[]{now, hr});
        while (!hrLog.isEmpty() && now - hrLog.get(0)[0] > 300000) hrLog.remove(0);
        for (int ms : rrs) rrLog.add(new long[]{now, ms});
        while (!rrLog.isEmpty() && now - rrLog.get(0)[0] > 120000) rrLog.remove(0);

        lastRmssd = rmssd(now);
        if (lastRmssd > 0 && hrZone(hr) == 0) saveHrvSample(lastRmssd);

        String st = status.getText().toString();
        if (st.startsWith("Écoute") || st.startsWith("Connecté") || st.startsWith("Connexion")) {
            status.setText("Ton cœur arrive en direct.");
        }
        gauge.bpm = hr;
        refreshLevels();
        checkStressNudge();
        chart.invalidate();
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

    void startBreath() {
        breathing = true;
        breathStart = System.currentTimeMillis();
        breathStartHr = lastHr;
        sessionText.setText("");
        btnBreath.setText("Terminer la séance");
        gauge.startBreath(breathStart);
    }

    void stopBreath() {
        breathing = false;
        gauge.stopBreath();
        btnBreath.setText("Respirer");
        long mins = Math.round((System.currentTimeMillis() - breathStart) / 60000.0);
        if (breathStartHr > 0 && lastHr > 0) {
            int d = breathStartHr - lastHr;
            if (d > 0) sessionText.setText("Ton cœur est passé de " + breathStartHr + " à " + lastHr + " bpm. " + d + " battements plus calme.");
            else sessionText.setText("Séance terminée. Ton cœur est à " + lastHr + " bpm.");
        } else {
            sessionText.setText(mins >= 1 ? mins + " min de calme offertes à toi-même." : "Chaque souffle compte.");
        }
    }

    // ------------------------------------------------------------ Journal

    void markAnxious() {
        String time = new SimpleDateFormat("EEE d MMM, HH:mm", Locale.FRANCE).format(new Date());
        String line = time + "   pouls " + (lastHr > 0 ? lastHr : "--")
                + "   HRV " + (lastRmssd > 0 ? lastRmssd + " ms" : "--")
                + "   stress " + (lastStress >= 0 ? lastStress : "--");
        String old = prefs().getString("journal", "");
        String all = line + (old.isEmpty() ? "" : "\n" + old);
        String[] lines = all.split("\n");
        StringBuilder keep = new StringBuilder();
        for (int k = 0; k < Math.min(lines.length, 200); k++) {
            if (k > 0) keep.append("\n");
            keep.append(lines[k]);
        }
        prefs().edit().putString("journal", keep.toString()).apply();
        renderJournal();
        sessionText.setText("Moment noté. Si tu veux, respire avec le cercle.");
    }

    void renderJournal() {
        String j = prefs().getString("journal", "");
        journalText.setText(j.isEmpty() ? "Aucun moment noté pour l'instant." : j);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        wantConnected = false;
        try {
            if (gatt != null) gatt.close();
        } catch (SecurityException ignored) {
        }
    }

    // ------------------------------------------------------------ Views

    /** Ring gauge: heart rate on a 270 degree arc, breathing circle inside. */
    class GaugeView extends View {
        int bpm = -1;
        int zoneColor = MUTED;
        String zoneLabel = "";
        boolean running = false;
        long t0 = 0;
        final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF box = new RectF();

        GaugeView(Context c) {
            super(c);
            track.setStyle(Paint.Style.STROKE);
            track.setStrokeCap(Paint.Cap.ROUND);
            track.setColor(LINE);
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeCap(Paint.Cap.ROUND);
            big.setColor(INK);
            big.setTextAlign(Paint.Align.CENTER);
            big.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            small.setTextAlign(Paint.Align.CENTER);
        }

        void startBreath(long t) {
            t0 = t;
            running = true;
            invalidate();
        }

        void stopBreath() {
            running = false;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f + dp(6);
            float r = Math.min(w, h) / 2f - dp(16);
            float stroke = dp(12);
            track.setStrokeWidth(stroke);
            arc.setStrokeWidth(stroke);
            box.set(cx - r, cy - r, cx + r, cy + r);
            cv.drawArc(box, 135, 270, false, track);
            if (bpm > 0) {
                float p = Math.min(1f, Math.max(0f, (bpm - 40f) / (hrMax() - 40f)));
                arc.setColor(zoneColor);
                cv.drawArc(box, 135, Math.max(2f, 270 * p), false, arc);
            }

            // breathing disc
            float k = 0.55f;
            String cue = null;
            if (running) {
                double t = ((System.currentTimeMillis() - t0) % 10000) / 1000.0;
                boolean in = t < 5;
                double q = in ? t / 5.0 : (t - 5) / 5.0;
                double e = (1 - Math.cos(Math.PI * q)) / 2;
                k = (float) (in ? 0.55 + 0.25 * e : 0.80 - 0.25 * e);
                cue = in ? "Inspire" : "Expire";
            }
            fill.setColor(Color.argb(running ? 46 : 22, Color.red(ACCENT), Color.green(ACCENT), Color.blue(ACCENT)));
            cv.drawCircle(cx, cy, r * k, fill);

            big.setTextSize(dp(64));
            cv.drawText(bpm > 0 ? String.valueOf(bpm) : "--", cx, cy + dp(14), big);
            small.setTextSize(dp(14));
            small.setColor(MUTED);
            cv.drawText("bpm", cx, cy + dp(38), small);
            small.setTextSize(dp(16));
            if (cue != null) {
                small.setColor(ACCENT);
                cv.drawText(cue, cx, cy + dp(66), small);
            } else if (bpm > 0) {
                small.setColor(zoneColor);
                cv.drawText(zoneLabel, cx, cy + dp(66), small);
            }
            if (running) postInvalidateOnAnimation();
        }
    }

    /** Thin horizontal meter with coloured segments and a marker. */
    class MeterView extends View {
        final int[] colors;
        float pos = -1;
        int markColor = INK;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        MeterView(Context c, int[] colors) {
            super(c);
            this.colors = colors;
        }

        void set(float pos, int color) {
            this.pos = pos;
            this.markColor = color;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float bar = dp(4), y = h / 2f;
            float gap = dp(3);
            float seg = (w - gap * (colors.length - 1)) / colors.length;
            for (int i = 0; i < colors.length; i++) {
                float x0 = i * (seg + gap);
                p.setColor(Color.argb(pos < 0 ? 40 : 90, Color.red(colors[i]), Color.green(colors[i]), Color.blue(colors[i])));
                cv.drawRoundRect(x0, y - bar / 2, x0 + seg, y + bar / 2, bar, bar, p);
            }
            if (pos >= 0) {
                p.setColor(markColor);
                cv.drawCircle(Math.max(h / 2f, Math.min(w - h / 2f, pos * w)), y, h / 2f - dp(0.5f), p);
            }
        }
    }

    /** Heart rate line for the last 5 minutes, coloured by zone. */
    class ChartView extends View {
        final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);

        ChartView(Context c) {
            super(c);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(dp(2.5f));
            line.setStrokeCap(Paint.Cap.ROUND);
            text.setColor(MUTED);
            text.setTextSize(dp(12));
            bg.setColor(SURFACE);
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            cv.drawRoundRect(0, 0, w, h, dp(18), dp(18), bg);
            if (hrLog.size() < 2) {
                text.setTextAlign(Paint.Align.CENTER);
                cv.drawText("La courbe de ton cœur apparaîtra ici", w / 2f, h / 2f + dp(4), text);
                return;
            }
            long now = System.currentTimeMillis();
            long lo = Long.MAX_VALUE, hi = Long.MIN_VALUE;
            for (long[] p : hrLog) {
                lo = Math.min(lo, p[1]);
                hi = Math.max(hi, p[1]);
            }
            float min = lo - 4, max = hi + 4;
            float pad = dp(14);
            float px = -1, py = -1;
            for (long[] p : hrLog) {
                float x = pad + (w - 2 * pad) * (1 - (now - p[0]) / 300000f);
                float y = h - pad - (p[1] - min) / (max - min) * (h - 2 * pad);
                if (px >= 0) {
                    line.setColor(HR_COLORS[hrZone((int) p[1])]);
                    cv.drawLine(px, py, x, y, line);
                }
                px = x;
                py = y;
            }
            text.setTextAlign(Paint.Align.RIGHT);
            cv.drawText(hi + " bpm", w - pad, pad + dp(4), text);
            cv.drawText(lo + " bpm", w - pad, h - pad + dp(4), text);
        }
    }
}

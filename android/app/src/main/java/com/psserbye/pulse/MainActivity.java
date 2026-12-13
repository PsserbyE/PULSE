package com.psserbye.pulse;

import android.Manifest;
import android.app.Activity;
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
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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
import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * PULSE, version 0.1
 * Reads the standard Bluetooth heart rate profile from a WHOOP strap,
 * shows live heart rate, HRV (RMSSD) and a simple stress gauge,
 * guides a 5 s / 5 s breathing exercise and keeps a journal of anxiety moments.
 */
public class MainActivity extends Activity {

    static final UUID HR_SERVICE = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb");
    static final UUID HR_MEASUREMENT = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb");
    static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    static final int BG = Color.rgb(11, 13, 20);
    static final int INK = Color.rgb(217, 212, 204);
    static final int DIM = Color.rgb(125, 122, 134);
    static final int GLOW = Color.rgb(242, 163, 127);
    static final int CARD = Color.rgb(16, 19, 29);

    final Handler ui = new Handler(Looper.getMainLooper());

    BluetoothGatt gatt;
    boolean wantConnected = false;

    // Data
    final ArrayList<long[]> hrLog = new ArrayList<>();   // {time, bpm}
    final ArrayList<long[]> rrLog = new ArrayList<>();   // {time, ms}
    int lastHr = -1;
    int lastRmssd = -1;

    // Views
    TextView status, hrText, hrvText, stressText, journalText, sessionText;
    Button btnConnect, btnBreath, btnAnxious;
    BreathView breath;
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
    }

    // ---------------------------------------------------------------- UI

    int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    TextView label(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        else t.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        return t;
    }

    Button button(String s, boolean main) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(main ? GLOW : INK);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(main ? Color.rgb(42, 26, 26) : Color.rgb(22, 26, 39));
        d.setCornerRadius(dp(28));
        d.setStroke(dp(1), main ? Color.rgb(90, 48, 38) : Color.rgb(29, 33, 48));
        b.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    View statCard(TextView value, String caption) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(8), dp(12), dp(8), dp(12));
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(CARD);
        d.setCornerRadius(dp(14));
        d.setStroke(dp(1), Color.rgb(29, 33, 48));
        c.setBackground(d);
        c.addView(value);
        c.addView(label(caption, 12, DIM, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.setMargins(dp(4), 0, dp(4), 0);
        c.setLayoutParams(lp);
        return c;
    }

    void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(40));
        scroll.addView(root);

        root.addView(label("PULSE", 30, INK, false));
        root.addView(label("Ton cœur, ton souffle, ton calme", 14, DIM, false));

        breath = new BreathView(this);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300));
        blp.topMargin = dp(12);
        breath.setLayoutParams(blp);
        root.addView(breath);

        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        hrText = label("--", 22, INK, true);
        hrvText = label("--", 22, INK, true);
        stressText = label("--", 22, INK, true);
        stats.addView(statCard(hrText, "pouls"));
        stats.addView(statCard(hrvText, "HRV (ms)"));
        stats.addView(statCard(stressText, "stress"));
        root.addView(stats);

        status = label("Touche « Connecter le bracelet » pour commencer.", 14, DIM, false);
        status.setPadding(0, dp(14), 0, dp(4));
        root.addView(status);

        btnConnect = button("Connecter le bracelet", false);
        btnBreath = button("Commencer à respirer", true);
        btnAnxious = button("Je me sens angoissé", false);
        root.addView(btnConnect);
        root.addView(btnBreath);
        root.addView(btnAnxious);

        sessionText = label("", 15, GLOW, false);
        sessionText.setPadding(0, dp(10), 0, 0);
        root.addView(sessionText);

        TextView chartTitle = label("Ton pouls, 5 dernières minutes", 13, DIM, false);
        chartTitle.setPadding(0, dp(18), 0, dp(6));
        root.addView(chartTitle);
        chart = new ChartView(this);
        chart.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(130)));
        root.addView(chart);

        TextView jTitle = label("Journal des moments d'angoisse", 13, DIM, false);
        jTitle.setPadding(0, dp(22), 0, dp(6));
        root.addView(jTitle);
        journalText = label("", 14, INK, false);
        journalText.setGravity(Gravity.START);
        root.addView(journalText);

        TextView note = label("Outil d'écoute de soi, pas un appareil médical. Le score de stress est indicatif.", 12, DIM, false);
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

    // ---------------------------------------------------------------- Bluetooth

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
            setStatus("Aucun bracelet WHOOP appairé trouvé. Appaire-le une fois dans les réglages Bluetooth ou avec nRF Connect.");
            return;
        }
        wantConnected = true;
        btnConnect.setText("Déconnecter le bracelet");
        try {
            setStatus("Connexion à " + strap.getName() + "…");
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
                    setStatus("Connecté. Recherche du service cardiaque…");
                    g.discoverServices();
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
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
                if (s == null) {
                    setStatus("Le bracelet ne montre pas de service cardiaque.");
                    return;
                }
                BluetoothGattCharacteristic c = s.getCharacteristic(HR_MEASUREMENT);
                if (c == null) {
                    setStatus("Mesure cardiaque introuvable.");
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
        int i = 1;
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
        hrText.setText(String.valueOf(hr));
        hrvText.setText(lastRmssd > 0 ? String.valueOf(lastRmssd) : (rrLog.isEmpty() ? "--" : "…"));
        if (lastRmssd > 0) {
            int score = stressScore(lastRmssd);
            stressText.setText(score + "");
        }
        if (status.getText().toString().startsWith("Écoute") || status.getText().toString().startsWith("Connecté")) {
            status.setText("Ton cœur arrive en direct.");
        }
        breath.bpm = hr;
        breath.invalidate();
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
            if (Math.abs(d) > 250) continue; // ignore artefacts
            s += (double) d * d;
            n++;
        }
        if (n < 5) return -1;
        return (int) Math.round(Math.sqrt(s / n));
    }

    /** Indicative stress score 0 to 100, from ln(RMSSD): about 90 ms gives 0, about 12 ms gives 100. */
    int stressScore(int rmssd) {
        double ln = Math.log(Math.max(1, rmssd));
        double score = (4.5 - ln) / (4.5 - 2.5) * 100.0;
        return (int) Math.max(0, Math.min(100, Math.round(score)));
    }

    // ---------------------------------------------------------------- Breathing

    void startBreath() {
        breathing = true;
        breathStart = System.currentTimeMillis();
        breathStartHr = lastHr;
        sessionText.setText("");
        btnBreath.setText("Terminer la séance");
        breath.start(breathStart);
    }

    void stopBreath() {
        breathing = false;
        breath.stop();
        btnBreath.setText("Commencer à respirer");
        long mins = Math.round((System.currentTimeMillis() - breathStart) / 60000.0);
        if (breathStartHr > 0 && lastHr > 0) {
            int d = breathStartHr - lastHr;
            if (d > 0) sessionText.setText("Ton cœur est passé de " + breathStartHr + " à " + lastHr + ". " + d + " battements plus calme.");
            else sessionText.setText("Séance terminée. Ton cœur est à " + lastHr + ".");
        } else {
            sessionText.setText(mins >= 1 ? mins + " min de calme offertes à toi-même." : "Chaque souffle compte.");
        }
    }

    // ---------------------------------------------------------------- Journal

    SharedPreferences prefs() {
        return getSharedPreferences("pulse", MODE_PRIVATE);
    }

    void markAnxious() {
        String time = new SimpleDateFormat("EEE d MMM, HH:mm", Locale.FRANCE).format(new Date());
        String line = time + "  ·  pouls " + (lastHr > 0 ? lastHr : "--") + "  ·  HRV " + (lastRmssd > 0 ? lastRmssd + " ms" : "--");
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

    // ---------------------------------------------------------------- Views

    class BreathView extends View {
        int bpm = -1;
        boolean running = false;
        long t0 = 0;
        final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);

        BreathView(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(dp(1.5f));
            ring.setColor(GLOW);
            big.setColor(GLOW);
            big.setTextAlign(Paint.Align.CENTER);
            big.setTextSize(dp(64));
            big.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            small.setColor(DIM);
            small.setTextAlign(Paint.Align.CENTER);
            small.setTextSize(dp(14));
        }

        void start(long t) {
            t0 = t;
            running = true;
            invalidate();
        }

        void stop() {
            running = false;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float max = Math.min(w, h) / 2f - dp(6);
            float k = 0.6f;
            String cue = "Prêt quand tu l'es";
            if (running) {
                double t = ((System.currentTimeMillis() - t0) % 10000) / 1000.0;
                boolean in = t < 5;
                double p = in ? t / 5.0 : (t - 5) / 5.0;
                double e = (1 - Math.cos(Math.PI * p)) / 2; // ease in out
                k = (float) (in ? 0.6 + 0.4 * e : 1.0 - 0.4 * e);
                cue = in ? "Inspire" : "Expire";
            } else if (sessionText != null && sessionText.getText().length() > 0) {
                cue = "Bien joué";
            }
            float r = max * k;
            halo.setShader(new RadialGradient(cx, cy, Math.max(1, r * 1.25f),
                    new int[]{Color.argb(90, 242, 163, 127), Color.argb(30, 224, 112, 90), Color.argb(0, 0, 0, 0)},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, r * 1.25f, halo);
            ring.setAlpha(running ? 220 : 130);
            cv.drawCircle(cx, cy, r * 0.8f, ring);
            cv.drawText(bpm > 0 ? String.valueOf(bpm) : "--", cx, cy + dp(10), big);
            cv.drawText("battements par minute", cx, cy + dp(34), small);
            small.setColor(INK);
            small.setTextSize(dp(17));
            cv.drawText(cue, cx, cy + dp(62), small);
            small.setColor(DIM);
            small.setTextSize(dp(14));
            if (running) postInvalidateOnAnimation();
        }
    }

    class ChartView extends View {
        final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);

        ChartView(Context c) {
            super(c);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(dp(2));
            line.setColor(GLOW);
            line.setStrokeJoin(Paint.Join.ROUND);
            text.setColor(DIM);
            text.setTextSize(dp(12));
            bg.setColor(CARD);
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            cv.drawRoundRect(0, 0, w, h, dp(14), dp(14), bg);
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
            Path path = new Path();
            boolean first = true;
            for (long[] p : hrLog) {
                float x = w - (now - p[0]) / 300000f * w;
                float y = h - dp(10) - (p[1] - min) / (max - min) * (h - dp(20));
                if (first) {
                    path.moveTo(x, y);
                    first = false;
                } else path.lineTo(x, y);
            }
            cv.drawPath(path, line);
            text.setTextAlign(Paint.Align.LEFT);
            cv.drawText(String.valueOf(hi), dp(8), dp(16), text);
            cv.drawText(String.valueOf(lo), dp(8), h - dp(6), text);
        }
    }
}

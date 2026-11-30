package de.ha.wettertablet;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

/**
 * Bluetooth-Proxy für Home Assistant: Das Tablet gibt sich als ESPHome-Gerät mit
 * passivem Bluetooth-Proxy aus (Native API, Port 6053, unverschlüsselt) und leitet alle
 * empfangenen BLE-Werbepakete roh an HA weiter. HA (und damit z. B. Bermuda) nutzt das
 * Tablet dann wie einen weiteren Bluetooth-Empfänger.
 *
 * Läuft als Singleton für die Lebensdauer des App-Prozesses (die App ist Startbildschirm).
 * Gescannt wird nur, solange HA die Pakete abonniert hat.
 *
 * Auf dem Odys Sense 7 Plus 3G teilen sich WLAN (2,4 GHz) und Bluetooth einen Funkchip.
 * Gemessen: Scan-Stufe „ausgewogen“ ohne WLAN-Verlust, aber nur ~2–3 Pakete/s (ohne WLAN-Last
 * ~60/s). Einmal fiel das WLAN während eines Dauer-Scans komplett aus – daher die Sicherung
 * {@link #reportNetwork}: Hat die Wetteranzeige keine Verbindung, pausiert der Scan.
 */
final class BtProxy {
    private static final String TAG = "BtProxy";
    static final int PORT = 6053;
    static final String NAME = "wetter-tablet";

    // Nachrichtentypen der ESPHome Native API (api.proto)
    private static final int HELLO_REQ = 1, HELLO_RESP = 2, AUTH_REQ = 3, AUTH_RESP = 4;
    private static final int DISCONNECT_REQ = 5, DISCONNECT_RESP = 6, PING_REQ = 7, PING_RESP = 8;
    private static final int DEVICE_INFO_REQ = 9, DEVICE_INFO_RESP = 10;
    private static final int LIST_ENTITIES_REQ = 11, LIST_ENTITIES_DONE = 19;
    private static final int SUBSCRIBE_BLE_ADV = 66, UNSUBSCRIBE_BLE_ADV = 87;
    private static final int BLE_RAW_ADV_RESP = 93;

    /** Feature-Flags: PASSIVE_SCAN (1) | RAW_ADVERTISEMENTS (32). */
    private static final int FEATURE_FLAGS = 1 | 32;
    private static final int BATCH = 16;
    private static final long FLUSH_MS = 100;

    private static BtProxy instance;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();
    private final List<byte[]> pending = new ArrayList<>(); // fertig kodierte Einzel-Adverts
    private volatile Socket client;
    private volatile OutputStream out;
    private volatile boolean subscribed = false;
    private volatile long forwarded = 0;
    private BluetoothLeScanner scanner;
    private boolean scanning = false;
    /** Sicherung: Bekommt die Wetteranzeige keine Daten mehr, pausiert der Scan. */
    private static final long PAUSE_MS = 10 * 60_000;
    private int failures = 0;
    private long pausedUntil = 0;

    static synchronized BtProxy get(Context c) {
        if (instance == null) instance = new BtProxy(c.getApplicationContext());
        return instance;
    }

    private BtProxy(Context c) {
        ctx = c;
    }

    /** Startet den Server-Thread (mehrfacher Aufruf ist harmlos). */
    private boolean started = false;

    synchronized void start() {
        if (started) return;
        started = true;
        Thread t = new Thread(this::serve, "BtProxy-Server");
        t.setDaemon(true);
        t.start();
        main.postDelayed(flusher, FLUSH_MS);
    }

    /**
     * Von der Wetteranzeige nach jedem Abruf gemeldet. Zwei Fehlschläge in Folge →
     * Scan für 10 Minuten pausieren, damit das WLAN (gemeinsamer Funkchip) frei wird.
     */
    void reportNetwork(boolean ok) {
        main.post(() -> {
            if (ok) {
                failures = 0;
                return;
            }
            failures++;
            if (failures >= 2 && scanning) {
                pausedUntil = android.os.SystemClock.elapsedRealtime() + PAUSE_MS;
                Log.w(TAG, "Wetteranzeige ohne Verbindung – Bluetooth-Scan pausiert für 10 min");
                stopScanning();
                main.postDelayed(this::updateScan, PAUSE_MS + 1000);
            }
        });
    }

    long forwardedCount() {
        return forwarded;
    }

    boolean isConnected() {
        return client != null;
    }

    // ------------------------------------------------------------------ Server

    private void serve() {
        while (true) {
            try (ServerSocket ss = new ServerSocket()) {
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(PORT));
                Log.i(TAG, "lauscht auf Port " + PORT);
                while (true) {
                    Socket s = ss.accept();
                    s.setTcpNoDelay(true);
                    s.setKeepAlive(true);
                    closeClient(); // nur eine Verbindung (HA) gleichzeitig
                    Thread t = new Thread(() -> handle(s), "BtProxy-Client");
                    t.setDaemon(true);
                    t.start();
                }
            } catch (IOException e) {
                Log.w(TAG, "Server-Fehler: " + e.getMessage());
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException ignored) {
                    return;
                }
            }
        }
    }

    private void handle(Socket s) {
        Log.i(TAG, "Verbindung von " + s.getInetAddress().getHostAddress());
        try {
            client = s;
            out = s.getOutputStream();
            InputStream in = new BufferedInputStream(s.getInputStream());
            while (true) {
                int pre = in.read();
                if (pre < 0) break;
                if (pre != 0) {
                    Log.w(TAG, "verschlüsselte Verbindung wird nicht unterstützt");
                    break;
                }
                int len = (int) readVarint(in);
                int type = (int) readVarint(in);
                byte[] payload = new byte[len];
                int off = 0;
                while (off < len) {
                    int n = in.read(payload, off, len - off);
                    if (n < 0) throw new IOException("Verbindung zu");
                    off += n;
                }
                if (!onMessage(type)) break;
            }
        } catch (IOException e) {
            Log.i(TAG, "Verbindung beendet: " + e.getMessage());
        } finally {
            if (client == s) {
                subscribed = false;
                client = null;
                out = null;
                main.post(this::updateScan);
            }
            try {
                s.close();
            } catch (IOException ignored) {
                // egal
            }
        }
    }

    /** @return false, wenn die Verbindung beendet werden soll */
    private boolean onMessage(int type) throws IOException {
        switch (type) {
            case HELLO_REQ: {
                Proto p = new Proto();
                p.uint(1, 1);   // api_version_major
                p.uint(2, 14);  // api_version_minor
                p.str(3, "Wetter-Tablet (Android)");
                p.str(4, NAME);
                send(HELLO_RESP, p);
                return true;
            }
            case AUTH_REQ:
                send(AUTH_RESP, new Proto()); // kein Passwort
                return true;
            case DEVICE_INFO_REQ:
                send(DEVICE_INFO_RESP, deviceInfo());
                return true;
            case LIST_ENTITIES_REQ:
                send(LIST_ENTITIES_DONE, new Proto()); // keine Entitäten
                return true;
            case PING_REQ:
                send(PING_RESP, new Proto());
                return true;
            case DISCONNECT_REQ:
                send(DISCONNECT_RESP, new Proto());
                return false;
            case SUBSCRIBE_BLE_ADV:
                Log.i(TAG, "HA abonniert Bluetooth-Pakete");
                subscribed = true;
                main.post(this::updateScan);
                return true;
            case UNSUBSCRIBE_BLE_ADV:
                subscribed = false;
                main.post(this::updateScan);
                return true;
            default:
                // Alles andere (Zustände, Logs, Dienste, Zeit …) braucht ein reiner Proxy nicht.
                return true;
        }
    }

    private Proto deviceInfo() {
        String wifiMac = wifiMac();
        String btMac = btMac();
        Proto p = new Proto();
        p.str(2, NAME);
        p.str(3, wifiMac);
        p.str(4, "2026.11.1");
        p.str(5, "Android-App");
        p.str(6, Build.MANUFACTURER + " " + Build.MODEL);
        p.str(8, "ha.wetter-tablet");
        p.str(9, "1.2");
        p.str(12, "Odys");
        p.str(13, "Wetter-Tablet");
        p.uint(15, FEATURE_FLAGS);
        p.str(18, btMac);
        return p;
    }

    private void send(int type, Proto p) throws IOException {
        byte[] body = p.bytes();
        ByteArrayOutputStream f = new ByteArrayOutputStream(body.length + 8);
        f.write(0);
        writeVarint(f, body.length);
        writeVarint(f, type);
        f.write(body, 0, body.length);
        OutputStream o = out;
        if (o == null) throw new IOException("keine Verbindung");
        synchronized (lock) {
            o.write(f.toByteArray());
            o.flush();
        }
    }

    private void closeClient() {
        Socket c = client;
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
                // egal
            }
        }
    }

    // ------------------------------------------------------------------ Bluetooth

    private final ScanCallback cb = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult r) {
            queue(r);
        }

        @Override
        public void onBatchScanResults(List<ScanResult> results) {
            for (ScanResult r : results) queue(r);
        }

        @Override
        public void onScanFailed(int errorCode) {
            Log.w(TAG, "Scan fehlgeschlagen: " + errorCode);
            scanning = false;
            main.postDelayed(BtProxy.this::updateScan, 10_000);
        }
    };

    /** Scannt genau dann, wenn HA verbunden ist und Pakete abonniert hat. */
    private void updateScan() {
        BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter a = bm == null ? null : bm.getAdapter();
        if (a == null) return;
        boolean paused = android.os.SystemClock.elapsedRealtime() < pausedUntil;
        if (subscribed && !scanning && !paused) {
            if (!a.isEnabled()) {
                a.enable();
                main.postDelayed(this::updateScan, 2000);
                return;
            }
            scanner = a.getBluetoothLeScanner();
            if (scanner == null) {
                main.postDelayed(this::updateScan, 2000);
                return;
            }
            int mode = ScanSettings.SCAN_MODE_BALANCED;
            ScanSettings s = new ScanSettings.Builder()
                    .setScanMode(mode)
                    .setReportDelay(0)
                    .build();
            Log.i(TAG, "Scan-Modus " + mode);
            try {
                scanner.startScan(null, s, cb);
                scanning = true;
                Log.i(TAG, "Bluetooth-Scan gestartet");
            } catch (Exception e) {
                Log.w(TAG, "Scan-Start fehlgeschlagen: " + e.getMessage());
                main.postDelayed(this::updateScan, 10_000);
            }
        } else if (!subscribed && scanning) {
            stopScanning();
        }
    }

    private void stopScanning() {
        try {
            if (scanner != null) scanner.stopScan(cb);
        } catch (Exception ignored) {
            // Bluetooth evtl. aus
        }
        scanning = false;
        synchronized (pending) {
            pending.clear();
        }
        Log.i(TAG, "Bluetooth-Scan gestoppt");
    }

    private volatile long seen = 0, lastStat = 0;

    private void queue(ScanResult r) {
        seen++;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastStat > 300_000) {
            lastStat = now;
            Log.i(TAG, "Statistik: empfangen " + seen + ", weitergeleitet " + forwarded);
        }
        if (!subscribed) return;
        ScanRecord rec = r.getScanRecord();
        byte[] data = trimAdvertisement(rec == null ? null : rec.getBytes());
        Proto adv = new Proto();
        adv.uint64(1, macToLong(r.getDevice().getAddress()));
        adv.sint(2, r.getRssi());
        adv.bytes(4, data);
        byte[] enc = adv.bytes();
        synchronized (pending) {
            if (pending.size() < 2000) pending.add(enc);
        }
    }

    private final Runnable flusher = new Runnable() {
        @Override
        public void run() {
            List<byte[]> batch;
            synchronized (pending) {
                batch = new ArrayList<>(pending);
                pending.clear();
            }
            if (!batch.isEmpty() && subscribed) {
                final List<byte[]> b = batch;
                new Thread(() -> sendBatches(b), "BtProxy-Send").start();
            }
            main.postDelayed(this, FLUSH_MS);
        }
    };

    private void sendBatches(List<byte[]> advs) {
        try {
            for (int i = 0; i < advs.size(); i += BATCH) {
                Proto p = new Proto();
                for (int j = i; j < Math.min(advs.size(), i + BATCH); j++) p.bytes(1, advs.get(j));
                send(BLE_RAW_ADV_RESP, p);
            }
            forwarded += advs.size();
        } catch (IOException e) {
            closeClient();
        }
    }

    /**
     * Android liefert 62 Bytes (Werbepaket + Scan-Antwort, mit Nullen aufgefüllt).
     * Wir geben nur die tatsächlich belegten AD-Strukturen weiter.
     */
    static byte[] trimAdvertisement(byte[] raw) {
        if (raw == null) return new byte[0];
        ByteArrayOutputStream o = new ByteArrayOutputStream(raw.length);
        int i = 0;
        while (i < raw.length) {
            int len = raw[i] & 0xff;
            if (len == 0) {
                if (i < 31) {
                    i = 31; // Rest des Werbepakets leer → weiter mit der Scan-Antwort
                    continue;
                }
                break;
            }
            if (i + 1 + len > raw.length) break;
            o.write(raw, i, len + 1);
            i += len + 1;
        }
        return o.toByteArray();
    }

    static long macToLong(String mac) {
        long v = 0;
        for (String part : mac.split(":")) v = (v << 8) | Integer.parseInt(part, 16);
        return v;
    }

    private String btMac() {
        String m = null;
        try {
            m = Settings.Secure.getString(ctx.getContentResolver(), "bluetooth_address");
        } catch (Exception ignored) {
            // nicht lesbar
        }
        return m == null ? "" : m.toUpperCase();
    }

    private static String wifiMac() {
        try (BufferedReader r = new BufferedReader(new FileReader("/sys/class/net/wlan0/address"))) {
            String l = r.readLine();
            if (l != null && l.length() == 17) return l.trim().toUpperCase();
        } catch (Exception ignored) {
            // weiter mit NetworkInterface
        }
        try {
            NetworkInterface ni = NetworkInterface.getByName("wlan0");
            byte[] a = ni == null ? null : ni.getHardwareAddress();
            if (a != null) {
                StringBuilder b = new StringBuilder();
                for (byte x : a) {
                    if (b.length() > 0) b.append(':');
                    b.append(String.format("%02X", x));
                }
                return b.toString();
            }
        } catch (Exception ignored) {
            // keine MAC
        }
        return "00:00:00:00:00:00";
    }

    // ------------------------------------------------------------------ Protobuf

    private static long readVarint(InputStream in) throws IOException {
        long v = 0;
        int shift = 0;
        while (true) {
            int b = in.read();
            if (b < 0) throw new IOException("Verbindung zu");
            v |= (long) (b & 0x7f) << shift;
            if ((b & 0x80) == 0) return v;
            shift += 7;
            if (shift > 63) throw new IOException("ungültiges Varint");
        }
    }

    static void writeVarint(ByteArrayOutputStream o, long v) {
        while ((v & ~0x7fL) != 0) {
            o.write((int) ((v & 0x7f) | 0x80));
            v >>>= 7;
        }
        o.write((int) v);
    }

    /** Minimaler Protobuf-Encoder für die wenigen benötigten Feldtypen. */
    static final class Proto {
        private final ByteArrayOutputStream b = new ByteArrayOutputStream();

        void uint(int field, long v) {
            if (v == 0) return;
            writeVarint(b, (long) field << 3);
            writeVarint(b, v);
        }

        void uint64(int field, long v) {
            writeVarint(b, (long) field << 3);
            writeVarint(b, v);
        }

        void sint(int field, int v) {
            writeVarint(b, (long) field << 3);
            writeVarint(b, ((v << 1) ^ (v >> 31)) & 0xffffffffL); // ZigZag (sint32)
        }

        void str(int field, String s) {
            if (s == null || s.isEmpty()) return;
            try {
                bytes(field, s.getBytes("UTF-8"));
            } catch (Exception ignored) {
                // UTF-8 gibt es immer
            }
        }

        void bytes(int field, byte[] d) {
            writeVarint(b, ((long) field << 3) | 2);
            writeVarint(b, d.length);
            b.write(d, 0, d.length);
        }

        byte[] bytes() {
            return b.toByteArray();
        }
    }
}

package de.ha.wettertablet;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Bluetooth-Test (Einstellungen → „Bluetooth testen“): scannt BLE-Werbepakete und zeigt,
 * wie viele Geräte und Pakete pro Sekunde ankommen. Vorstufe für einen Bluetooth-Proxy.
 * Achtung: Auf dem Odys Sense 7 stört eingeschaltetes Bluetooth das WLAN – während des Tests
 * hat die Wetteranzeige keine Verbindung. Beim Verlassen wird Bluetooth wieder ausgeschaltet.
 * Log-Tag "BleTest", lesbar per: adb logcat -s BleTest
 */
public class BleTestActivity extends Activity {
    private static final String TAG = "BleTest";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, int[]> devices = new HashMap<>(); // Adresse → {Pakete, letzter RSSI}
    private final Map<String, String> names = new HashMap<>();
    private long packets = 0, start = 0;
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private TextView summary, list;
    private boolean scanning = false;
    /** War Bluetooth vor dem Test aus, wird es danach wieder ausgeschaltet (WLAN-Störung!). */
    private boolean enabledByTest = false;

    private final ScanCallback cb = new ScanCallback() {
        @Override
        public void onScanResult(int type, ScanResult r) {
            handle(r);
        }

        @Override
        public void onBatchScanResults(List<ScanResult> results) {
            for (ScanResult r : results) handle(r);
        }

        @Override
        public void onScanFailed(int errorCode) {
            Log.i(TAG, "Scan fehlgeschlagen, Code " + errorCode);
            ui.post(() -> summary.setText("Scan fehlgeschlagen, Fehlercode " + errorCode));
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            render();
            ui.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        float d = getResources().getDisplayMetrics().density;
        int pad = Math.round(16 * d);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(pad, pad, pad, pad);
        summary = new TextView(this);
        summary.setTextSize(18);
        summary.setText("Starte Bluetooth …");
        l.addView(summary);
        list = new TextView(this);
        list.setTextSize(14);
        list.setPadding(0, pad / 2, 0, 0);
        l.addView(list);
        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        setContentView(sv);

        BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        adapter = bm == null ? null : bm.getAdapter();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adapter == null) {
            summary.setText("Kein Bluetooth-Adapter gefunden");
            Log.i(TAG, "kein Adapter");
            return;
        }
        if (!adapter.isEnabled()) {
            Log.i(TAG, "Bluetooth aus – schalte ein");
            enabledByTest = true;
            adapter.enable();
        }
        ui.post(tick);
        ui.postDelayed(this::startScan, 1500);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacksAndMessages(null);
        stopScan();
        if (enabledByTest && adapter != null) {
            Log.i(TAG, "Test beendet – schalte Bluetooth wieder aus");
            adapter.disable();
            enabledByTest = false;
        }
    }

    private void startScan() {
        if (scanning) return;
        if (!adapter.isEnabled()) {
            summary.setText("Warte auf Bluetooth …");
            ui.postDelayed(this::startScan, 1500);
            return;
        }
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            summary.setText("BLE-Scanner nicht verfügbar");
            Log.i(TAG, "getBluetoothLeScanner() = null");
            return;
        }
        ScanSettings s = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setReportDelay(0)
                .build();
        start = SystemClock.elapsedRealtime();
        scanner.startScan(null, s, cb);
        scanning = true;
        Log.i(TAG, "Scan gestartet; offloaded filtering=" + adapter.isOffloadedFilteringSupported()
                + " batching=" + adapter.isOffloadedScanBatchingSupported()
                + " advertise=" + adapter.isMultipleAdvertisementSupported());
    }

    private void stopScan() {
        if (scanning && scanner != null) {
            try {
                scanner.stopScan(cb);
            } catch (Exception ignored) {
                // Bluetooth evtl. schon aus
            }
        }
        scanning = false;
    }

    private synchronized void handle(ScanResult r) {
        String a = r.getDevice().getAddress();
        int[] v = devices.get(a);
        if (v == null) {
            v = new int[2];
            devices.put(a, v);
            String n = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName();
            if (n != null) names.put(a, n);
        }
        v[0]++;
        v[1] = r.getRssi();
        packets++;
    }

    private synchronized void render() {
        if (!scanning) return;
        double secs = Math.max(1, (SystemClock.elapsedRealtime() - start) / 1000.0);
        String s = String.format(Locale.GERMANY, "%d Geräte · %d Pakete in %.0f s (%.1f/s)",
                devices.size(), packets, secs, packets / secs);
        summary.setText(s);
        List<String> keys = new ArrayList<>(devices.keySet());
        Collections.sort(keys, (x, y) -> devices.get(y)[1] - devices.get(x)[1]);
        StringBuilder b = new StringBuilder();
        for (String k : keys) {
            int[] v = devices.get(k);
            b.append(String.format(Locale.GERMANY, "%s  %4d dBm  %5d×  %s%n", k, v[1], v[0],
                    names.containsKey(k) ? names.get(k) : ""));
        }
        list.setText(b.toString());
        Log.i(TAG, s);
    }
}

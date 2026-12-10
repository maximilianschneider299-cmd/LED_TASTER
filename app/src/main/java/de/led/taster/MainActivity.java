package de.led.taster;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Random;
import java.util.UUID;

@SuppressLint("MissingPermission")
public class MainActivity extends Activity {

    static final UUID SERVICE = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e");
    static final UUID RX      = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e");

    static final int GRUEN = 0xFF66FF66, ROT = 0xFFFF6666, GRAU = 0xFFCCCCCC;

    BluetoothAdapter adapter;
    BluetoothLeScanner scanner;
    BluetoothGatt gatt;
    BluetoothDevice ziel;
    final Handler handler = new Handler(Looper.getMainLooper());

    Button knopf;
    TextView status;
    SharedPreferences prefs;
    boolean beschaeftigt = false;
    int nummer, versuch;

    final Runnable timeout = () -> fertig("Empfänger nicht gefunden (Reichweite? Nacht/Wochenende?)", false);

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(Color.parseColor("#111111"));

        TextView titel = new TextView(this);
        titel.setText("LED");
        titel.setTextSize(32);
        titel.setLetterSpacing(0.15f);
        titel.setTextColor(Color.parseColor("#EEEEEE"));

        knopf = new Button(this);
        knopf.setText("DRÜCKEN");
        knopf.setTextSize(26);
        knopf.setTextColor(Color.parseColor("#111111"));
        GradientDrawable kreis = new GradientDrawable();
        kreis.setShape(GradientDrawable.OVAL);
        kreis.setColor(Color.parseColor("#F5B800"));
        knopf.setBackground(kreis);
        knopf.setOnClickListener(v -> senden());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(260), dp(260));
        lp.setMargins(0, dp(40), 0, dp(40));

        status = new TextView(this);
        status.setTextSize(18);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(20), 0, dp(20), 0);

        l.addView(titel);
        l.addView(knopf, lp);
        l.addView(status);
        setContentView(l);

        prefs = getSharedPreferences("led", MODE_PRIVATE);
        nummer = prefs.getInt("nr", new Random().nextInt(10000));
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = bm != null ? bm.getAdapter() : null;

        zeige("Bereit", GRAU);
        if (!hatRechte()) requestPermissions(rechte(), 1);
    }

    int dp(int v) {
        float d = getResources().getDisplayMetrics().density;
        return Math.round(v / (1f / d));
    }

    void zeige(String text, int farbe) {
        status.setText(text);
        status.setTextColor(farbe);
    }

    String[] rechte() {
        if (Build.VERSION.SDK_INT >= 31)
            return new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT};
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    boolean hatRechte() {
        for (String r : rechte())
            if (checkSelfPermission(r) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    void senden() {
        if (beschaeftigt) return;
        if (!hatRechte()) { requestPermissions(rechte(), 1); zeige("Bitte Berechtigung erlauben", ROT); return; }
        if (adapter == null) { zeige("Kein Bluetooth vorhanden", ROT); return; }
        if (!adapter.isEnabled()) {
            startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            return;
        }

        beschaeftigt = true;
        versuch = 1;
        knopf.setEnabled(false);
        knopf.setAlpha(0.5f);
        zeige("Suche Empfänger ...", GRAU);

        scanner = adapter.getBluetoothLeScanner();
        ScanFilter filter = new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SERVICE)).build();
        ScanSettings einst = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
        scanner.startScan(Collections.singletonList(filter), einst, scanCb);
        handler.postDelayed(timeout, 15000);
    }

    void stopScan() {
        try { if (scanner != null && adapter.isEnabled()) scanner.stopScan(scanCb); } catch (Exception ignored) {}
    }

    void verbinde() {
        if (!beschaeftigt || ziel == null) return;
        gatt = ziel.connectGatt(this, false, gattCb, BluetoothDevice.TRANSPORT_LE);
    }

    final ScanCallback scanCb = new ScanCallback() {
        @Override public void onScanResult(int typ, ScanResult r) {
            if (!beschaeftigt || ziel != null) return;
            stopScan();
            ziel = r.getDevice();
            zeige("Verbinde ...", GRAU);
            verbinde();
        }
        @Override public void onScanFailed(int code) {
            fertig("Suche fehlgeschlagen (" + code + ")", false);
        }
    };

    final BluetoothGattCallback gattCb = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int st, int neu) {
            if (neu == BluetoothProfile.STATE_CONNECTED && st == BluetoothGatt.GATT_SUCCESS) {
                g.discoverServices();
                return;
            }
            g.close();
            runOnUiThread(() -> {
                if (!beschaeftigt) return;
                gatt = null;
                if (versuch < 3) {
                    versuch++;
                    zeige("Verbinde ... Versuch " + versuch, GRAU);
                    handler.postDelayed(MainActivity.this::verbinde, 400);
                } else {
                    fertig("Verbindung fehlgeschlagen (" + st + ")", false);
                }
            });
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int st) {
            BluetoothGattService s = g.getService(SERVICE);
            BluetoothGattCharacteristic c = (s == null) ? null : s.getCharacteristic(RX);
            if (c == null) { fertig("Empfänger-Dienst nicht gefunden", false); return; }

            nummer = (nummer + 1) % 1000000;
            prefs.edit().putInt("nr", nummer).apply();

            c.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            c.setValue(("T:" + nummer).getBytes(StandardCharsets.UTF_8));
            if (!g.writeCharacteristic(c)) fertig("Senden fehlgeschlagen", false);
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int st) {
            boolean ok = (st == BluetoothGatt.GATT_SUCCESS);
            fertig(ok ? "Gesendet OK" : "Senden fehlgeschlagen (" + st + ")", ok);
        }
    };

    void fertig(String text, boolean ok) {
        runOnUiThread(() -> {
            if (!beschaeftigt) return;
            beschaeftigt = false;
            handler.removeCallbacksAndMessages(null);
            stopScan();
            if (gatt != null) { gatt.disconnect(); gatt.close(); gatt = null; }
            ziel = null;
            knopf.setEnabled(true);
            knopf.setAlpha(1f);
            zeige(text, ok ? GRUEN : ROT);
            if (ok) vibrieren();
        });
    }

    void vibrieren() {
        Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (v == null) return;
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE));
        else v.vibrate(80);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] erg) {
        zeige(hatRechte() ? "Bereit" : "Ohne Berechtigung geht es nicht", hatRechte() ? GRAU : ROT);
    }

    @Override
    protected void onDestroy() {
        fertig("", false);
        super.onDestroy();
    }
}

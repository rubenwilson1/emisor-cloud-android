package com.serviciosderadio.emisorcloud;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Aviso de versión nueva desde el canal del servicio.
 *
 * Se consulta como mucho una vez cada 24 horas, que es la regla de la casa, y
 * solo avisa: la descarga la abre el navegador y la instalación la confirma la
 * persona. Si el canal no está o no contesta, no se dice nada.
 */
final class CloudUpdates {

    interface Listener {
        void onUpdateAvailable(String version, String url);
    }

    private static final String TAG = "CloudUpdates";
    private static final String CHANNEL =
            "https://serviciosderadio.com/software/updates/serviciosderadiobroadcaster/emisor/android/dev/latest.json";
    private static final long DAY = 24L * 60L * 60L * 1000L;

    private CloudUpdates() {
    }

    static void check(final Context context, final Listener listener) {
        final SharedPreferences prefs = context.getSharedPreferences("emisor_cloud", Context.MODE_PRIVATE);
        long last = prefs.getLong("update_check", 0L);
        long now = System.currentTimeMillis();
        if (now - last < DAY) return;
        prefs.edit().putLong("update_check", now).apply();

        final Handler main = new Handler(Looper.getMainLooper());
        Thread thread = new Thread(() -> {
            try {
                JSONObject release = fetch(CHANNEL);
                if (release == null) return;
                final String version = release.optString("version", "").trim();
                final String url = release.optString("url", "").trim();
                if (version.isEmpty() || url.isEmpty()) return;
                if (compare(version, currentVersion(context)) > 0) {
                    main.post(() -> listener.onUpdateAvailable(version, url));
                }
            } catch (Exception e) {
                Log.i(TAG, "Sin canal de actualizaciones: " + e.getMessage());
            }
        }, "actualizaciones");
        thread.setDaemon(true);
        thread.start();
    }

    private static String currentVersion(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    private static JSONObject fetch(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(6000);
        connection.setRequestProperty("Cache-Control", "no-cache");
        try {
            if (connection.getResponseCode() != 200) return null;
            StringBuilder text = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) text.append(line);
            }
            return new JSONObject(text.toString());
        } finally {
            connection.disconnect();
        }
    }

    /** Compara versiones tipo 1.0.10 con 1.0.9 por partes numéricas. */
    static int compare(String left, String right) {
        String[] a = left.split("[^0-9]+");
        String[] b = right.split("[^0-9]+");
        int size = Math.max(a.length, b.length);
        for (int i = 0; i < size; i++) {
            int x = i < a.length && !a[i].isEmpty() ? Integer.parseInt(a[i]) : 0;
            int y = i < b.length && !b[i].isEmpty() ? Integer.parseInt(b[i]) : 0;
            if (x != y) return x < y ? -1 : 1;
        }
        return 0;
    }
}

package com.serviciosderadio.emisorcloud;

import android.util.Log;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.SSLSocket;

/**
 * Receptor: pide la suscripción al flujo 1 de una emisora y reproduce el MP3
 * que manda la nube tal cual. El silenciado deja de sonar sin cortar la
 * conexión.
 */
final class CloudReceiver {

    interface Listener {
        void onReceiverStatus(String text, boolean listening);
    }

    private static final String TAG = "CloudReceiver";
    private static final int[] BACKOFF = {1, 2, 4, 8, 16, 30};

    private final CloudConfig config;
    private final Listener listener;
    private final Mp3Player player = new Mp3Player();
    private final Object writeLock = new Object();

    private volatile boolean running;
    private volatile String fatal;
    private volatile SSLSocket socket;
    private Thread worker;

    CloudReceiver(CloudConfig config, Listener listener) {
        this.config = config;
        this.listener = listener;
    }

    boolean isRunning() {
        return running;
    }

    void setMuted(boolean value) {
        player.setMuted(value);
    }

    void start() {
        if (running) return;
        running = true;
        fatal = null;
        worker = new Thread(this::run, "receptor-cloud");
        worker.setDaemon(true);
        worker.start();
    }

    void stop() {
        running = false;
        closeSocket(socket);
        socket = null;
        player.stop();
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
    }

    private void run() {
        int attempt = 0;
        while (running) {
            listener.onReceiverStatus("Conectando con la nube…", false);
            SSLSocket ssl = null;
            try {
                ssl = CloudProtocol.connect(config.host, config.port);
                CloudProtocol.handshake(ssl, config.station, config.user, config.key);
                socket = ssl;
                OutputStream out = ssl.getOutputStream();
                String listen = config.listen == null || config.listen.trim().isEmpty()
                        ? config.station : config.listen.trim();
                JSONObject subscribe = new JSONObject();
                subscribe.put("tipo", "SUBSCRIBE");
                subscribe.put("emisora", listen);
                subscribe.put("flujo", 1);
                CloudProtocol.writeFrame(out, writeLock, CloudProtocol.SUBSCRIBE, 0, 0,
                        subscribe.toString().getBytes(StandardCharsets.UTF_8));

                player.start();
                listener.onReceiverStatus("Escuchando " + listen, true);
                attempt = 0;

                InputStream in = ssl.getInputStream();
                while (running && fatal == null) {
                    CloudProtocol.Frame frame = CloudProtocol.readFrame(in);
                    if (frame.kind == CloudProtocol.AUDIO) {
                        if (frame.stream == CloudProtocol.STREAM_ONAIR) {
                            player.feed(frame.payload);
                        }
                    } else if (frame.kind == CloudProtocol.PING) {
                        CloudProtocol.writeFrame(out, writeLock, CloudProtocol.PONG, 0, 0, frame.payload);
                    } else if (frame.kind == CloudProtocol.CONTROL) {
                        JSONObject object = new JSONObject(new String(frame.payload, StandardCharsets.UTF_8));
                        if ("bitrate".equals(object.optString("accion"))) {
                            listener.onReceiverStatus("Escuchando " + listen + ". Límite "
                                    + object.optString("limite") + " kbps, "
                                    + object.optString("descartados") + " descartados", true);
                        }
                    } else if (frame.kind == CloudProtocol.ERROR) {
                        throw CloudProtocol.serverError(frame.payload);
                    }
                }
                if (fatal != null) {
                    throw new IOException(fatal);
                }
            } catch (CloudProtocol.CloudException e) {
                listener.onReceiverStatus(e.getMessage(), false);
                running = false;
            } catch (Exception e) {
                if (running && fatal == null) {
                    Log.w(TAG, "Recepción interrumpida", e);
                    int wait = BACKOFF[Math.min(attempt, BACKOFF.length - 1)];
                    attempt++;
                    listener.onReceiverStatus("Sin conexión (" + message(e) + "). Reintento en " + wait + " s", false);
                    sleepSeconds(wait);
                }
            } finally {
                player.stop();
                closeSocket(ssl);
                socket = null;
            }
        }
        listener.onReceiverStatus("Sin conectar", false);
    }

    private static String message(Exception e) {
        String text = e.getMessage();
        return text == null || text.isEmpty() ? e.getClass().getSimpleName() : text;
    }

    private void sleepSeconds(int seconds) {
        for (int i = 0; i < seconds && running; i++) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static void closeSocket(SSLSocket ssl) {
        if (ssl == null) return;
        try {
            ssl.close();
        } catch (IOException ignored) {
        }
    }
}

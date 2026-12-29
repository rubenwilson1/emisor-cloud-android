package com.serviciosderadio.emisorcloud;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.net.ssl.SSLSocket;

/**
 * Emisor: toma el micrófono, lo codifica en MP3 a 48 kHz estéreo y 128 kbps y
 * lo publica en el flujo 1 de la nube del servicio. Reintenta con espera
 * creciente; si el servidor rechaza las credenciales no reintenta.
 */
final class CloudSender {

    interface Listener {
        void onSenderStatus(String text, boolean onAir);
    }

    private static final String TAG = "CloudSender";
    private static final int SAMPLE_RATE = 48000;
    private static final int CHANNELS = 2;
    private static final int FRAME_SAMPLES = 1152;   // un fotograma MP3
    private static final int[] BACKOFF = {1, 2, 4, 8, 16, 30};

    private final CloudConfig config;
    private final Listener listener;
    private final Object writeLock = new Object();

    private volatile boolean running;
    private volatile boolean muted;
    private volatile String fatal;
    private volatile SSLSocket socket;
    private Thread worker;

    CloudSender(CloudConfig config, Listener listener) {
        this.config = config;
        this.listener = listener;
    }

    boolean isRunning() {
        return running;
    }

    void setMuted(boolean value) {
        muted = value;
    }

    boolean isMuted() {
        return muted;
    }

    void start() {
        if (running) return;
        running = true;
        fatal = null;
        worker = new Thread(this::run, "emisor-cloud");
        worker.setDaemon(true);
        worker.start();
    }

    void stop() {
        running = false;
        closeSocket(socket);
        socket = null;
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
    }

    private AudioRecord openRecord() throws IOException {
        int min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) min = SAMPLE_RATE;
        AudioRecord record = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT,
                Math.max(min, SAMPLE_RATE));
        if (record.getState() != AudioRecord.STATE_INITIALIZED) {
            record.release();
            throw new IOException("No se pudo abrir el micrófono");
        }
        return record;
    }

    private void run() {
        int attempt = 0;
        while (running) {
            listener.onSenderStatus("Conectando con la nube…", false);
            SSLSocket ssl = null;
            AudioRecord record = null;
            Mp3Encoder encoder = new Mp3Encoder();
            try {
                ssl = CloudProtocol.connect(config.host, config.port);
                CloudProtocol.handshake(ssl, config.station, config.user, config.key);
                socket = ssl;
                final OutputStream out = ssl.getOutputStream();
                final SSLSocket canal = ssl;
                Thread reader = new Thread(() -> readLoop(canal, out), "emisor-lector");
                reader.setDaemon(true);
                reader.start();

                record = openRecord();
                StringBuilder error = new StringBuilder();
                if (!encoder.open(SAMPLE_RATE, CHANNELS, 128, 5, error)) {
                    throw new IOException(error.toString());
                }
                record.startRecording();
                listener.onSenderStatus(muted ? "Emitiendo (micrófono silenciado)" : "Emitiendo", true);
                attempt = 0;

                byte[] mp3 = new byte[8192];
                short[] pcm = new short[FRAME_SAMPLES * CHANNELS];
                int filled = 0;
                int sequence = 0;
                while (running && fatal == null) {
                    int got = record.read(pcm, filled, pcm.length - filled);
                    if (got < 0) {
                        throw new IOException("No se pudo leer el micrófono");
                    }
                    if (got == 0) continue;
                    filled += got;
                    if (filled < pcm.length) continue;
                    filled = 0;
                    if (muted) continue;
                    int count = encoder.encode(pcm, FRAME_SAMPLES, mp3);
                    if (count > 0) {
                        CloudProtocol.writeFrame(out, writeLock, CloudProtocol.AUDIO,
                                CloudProtocol.STREAM_ONAIR, ++sequence, Arrays.copyOf(mp3, count));
                    }
                }
                if (fatal != null) {
                    throw new IOException(fatal);
                }
            } catch (CloudProtocol.CloudException e) {
                // Credenciales, emisora suspendida, límite de sesiones: no se reintenta.
                listener.onSenderStatus(e.getMessage(), false);
                running = false;
            } catch (Exception e) {
                if (running && fatal == null) {
                    Log.w(TAG, "Emisión interrumpida", e);
                    int wait = BACKOFF[Math.min(attempt, BACKOFF.length - 1)];
                    attempt++;
                    listener.onSenderStatus("Sin conexión (" + message(e) + "). Reintento en " + wait + " s", false);
                    sleepSeconds(wait);
                }
            } finally {
                encoder.close();
                if (record != null) {
                    try {
                        record.stop();
                    } catch (RuntimeException ignored) {
                    }
                    record.release();
                }
                closeSocket(ssl);
                socket = null;
            }
        }
        listener.onSenderStatus("Sin conectar", false);
    }

    private void readLoop(SSLSocket ssl, OutputStream out) {
        try {
            InputStream in = ssl.getInputStream();
            while (running) {
                CloudProtocol.Frame frame = CloudProtocol.readFrame(in);
                if (frame.kind == CloudProtocol.PING) {
                    CloudProtocol.writeFrame(out, writeLock, CloudProtocol.PONG, 0, 0, frame.payload);
                } else if (frame.kind == CloudProtocol.CONTROL) {
                    JSONObject object = new JSONObject(new String(frame.payload, StandardCharsets.UTF_8));
                    if ("bitrate".equals(object.optString("accion"))) {
                        listener.onSenderStatus("Emitiendo. La nube descarta audio: límite "
                                + object.optString("limite") + " kbps, "
                                + object.optString("descartados") + " descartados", true);
                    }
                } else if (frame.kind == CloudProtocol.ERROR) {
                    fatal = CloudProtocol.serverError(frame.payload).getMessage();
                    closeSocket(ssl);
                    return;
                }
            }
        } catch (Exception e) {
            if (running && fatal == null) {
                Log.w(TAG, "El canal del emisor se cerró", e);
                closeSocket(ssl);
            }
        }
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

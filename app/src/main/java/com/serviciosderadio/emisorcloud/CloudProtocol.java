package com.serviciosderadio.emisorcloud;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Protocolo del audio remoto de Servicios de Radio Broadcaster Cloud, versión 1.
 *
 * Es el mismo que usa el Broadcaster de Windows: una sola conexión TLS, un
 * saludo, la firma de un reto con la clave y después fotogramas MP3 del flujo 1.
 */
final class CloudProtocol {

    static final int PROTOCOL_VERSION = 1;
    static final int HEADER_SIZE = 12;
    static final int MAX_PAYLOAD = 65536;
    static final int STREAM_ONAIR = 1;

    static final int AUDIO = 0x01;
    static final int HELLO = 0x02;
    static final int CHALLENGE = 0x03;
    static final int AUTH = 0x04;
    static final int WELCOME = 0x05;
    static final int SUBSCRIBE = 0x10;
    static final int UNSUBSCRIBE = 0x11;
    static final int CONTROL = 0x12;
    static final int PING = 0x20;
    static final int PONG = 0x21;
    static final int ERROR = 0x7F;

    private static final String AUTH_PREFIX = "srbc-audio-v1";
    static final String CLIENT_LABEL = "Broadcaster Cloud/Android 1.0";

    static final class Frame {
        int kind;
        int stream;
        int sequence;
        byte[] payload;
    }

    /** Error con el código que manda el servidor (credenciales, suspendida...). */
    static final class CloudException extends IOException {
        final String code;

        CloudException(String code, String text) {
            super(text);
            this.code = code;
        }
    }

    private CloudProtocol() {
    }

    static byte[] pack(int kind, int stream, int sequence, byte[] payload) {
        int length = payload == null ? 0 : payload.length;
        byte[] out = new byte[HEADER_SIZE + length];
        out[0] = (byte) PROTOCOL_VERSION;
        out[1] = (byte) kind;
        out[2] = (byte) ((stream >> 8) & 0xFF);
        out[3] = (byte) (stream & 0xFF);
        out[4] = (byte) ((sequence >>> 24) & 0xFF);
        out[5] = (byte) ((sequence >>> 16) & 0xFF);
        out[6] = (byte) ((sequence >>> 8) & 0xFF);
        out[7] = (byte) (sequence & 0xFF);
        out[8] = (byte) ((length >>> 24) & 0xFF);
        out[9] = (byte) ((length >>> 16) & 0xFF);
        out[10] = (byte) ((length >>> 8) & 0xFF);
        out[11] = (byte) (length & 0xFF);
        if (length > 0) {
            System.arraycopy(payload, 0, out, HEADER_SIZE, length);
        }
        return out;
    }

    static void writeFrame(OutputStream out, Object lock, int kind, int stream, int sequence,
                           byte[] payload) throws IOException {
        byte[] data = pack(kind, stream, sequence, payload);
        synchronized (lock) {
            out.write(data);
            out.flush();
        }
    }

    private static byte[] readExact(InputStream in, int size) throws IOException {
        byte[] data = new byte[size];
        int offset = 0;
        while (offset < size) {
            int got = in.read(data, offset, size - offset);
            if (got <= 0) {
                throw new IOException("El servidor cerró la conexión");
            }
            offset += got;
        }
        return data;
    }

    static Frame readFrame(InputStream in) throws IOException {
        byte[] header = readExact(in, HEADER_SIZE);
        if (header[0] != PROTOCOL_VERSION) {
            throw new IOException("Versión de protocolo no soportada");
        }
        Frame frame = new Frame();
        frame.kind = header[1] & 0xFF;
        frame.stream = ((header[2] & 0xFF) << 8) | (header[3] & 0xFF);
        frame.sequence = ((header[4] & 0xFF) << 24) | ((header[5] & 0xFF) << 16)
                | ((header[6] & 0xFF) << 8) | (header[7] & 0xFF);
        int length = ((header[8] & 0xFF) << 24) | ((header[9] & 0xFF) << 16)
                | ((header[10] & 0xFF) << 8) | (header[11] & 0xFF);
        if (length < 0 || length > MAX_PAYLOAD) {
            throw new IOException("Trama mayor que el máximo del protocolo");
        }
        frame.payload = length == 0 ? new byte[0] : readExact(in, length);
        return frame;
    }


    /**
     * El reto del servidor: normalmente llega como 32 caracteres hexadecimales
     * en texto y se firma ese texto tal cual. Si llegara en binario, se pasa a
     * hexadecimal, que es lo que hacía el emisor de Windows.
     */
    static String serverNonce(byte[] payload) {
        if (payload.length >= 32) {
            boolean text = true;
            for (int i = 0; i < 32; i++) {
                char c = (char) (payload[i] & 0xFF);
                boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
                if (!hex) {
                    text = false;
                    break;
                }
            }
            if (text) {
                return new String(payload, 0, 32, java.nio.charset.StandardCharsets.US_ASCII);
            }
        }
        return hex(payload, 0, Math.min(16, payload.length));
    }

    static String nonceHex() {
        byte[] raw = new byte[16];
        new SecureRandom().nextBytes(raw);
        return hex(raw, 0, raw.length);
    }

    static String hex(byte[] data, int offset, int size) {
        StringBuilder sb = new StringBuilder(size * 2);
        for (int i = 0; i < size; i++) {
            sb.append(String.format("%02x", data[offset + i] & 0xFF));
        }
        return sb.toString();
    }

    static byte[] hmacSha256(String key, String message) throws IOException {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IOException("No se pudo firmar el reto", e);
        }
    }

    static String authMessage(String station, String user, String clientNonce, String serverNonce) {
        StringBuilder sb = new StringBuilder(AUTH_PREFIX);
        sb.append('|').append(station);
        if (user != null && !user.isEmpty()) {
            sb.append('|').append(user);
        }
        sb.append('|').append(clientNonce).append('|').append(serverNonce);
        return sb.toString();
    }

    static SSLSocket connect(String host, int port) throws IOException {
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket ssl = (SSLSocket) factory.createSocket();
        ssl.connect(new InetSocketAddress(host, port), 10000);
        ssl.setSoTimeout(15000);
        SSLParameters params = ssl.getSSLParameters();
        params.setEndpointIdentificationAlgorithm("HTTPS");
        ssl.setSSLParameters(params);
        ssl.startHandshake();
        ssl.setSoTimeout(0);
        ssl.setTcpNoDelay(true);
        return ssl;
    }

    /** HELLO, reto del servidor, firma y bienvenida. Devuelve el contenido de la bienvenida. */
    static JSONObject handshake(SSLSocket ssl, String station, String user, String key)
            throws IOException {
        InputStream in = ssl.getInputStream();
        OutputStream out = ssl.getOutputStream();
        String nonce = nonceHex();
        JSONObject hello = new JSONObject();
        try {
            hello.put("tipo", "HELLO");
            hello.put("protocolo", PROTOCOL_VERSION);
            hello.put("emisora", station);
            hello.put("cliente", CLIENT_LABEL);
            hello.put("nonce", nonce);
            if (user != null && !user.isEmpty()) {
                hello.put("usuario", user);
            }
        } catch (Exception e) {
            throw new IOException("No se pudo preparar el saludo", e);
        }
        writeFrame(out, ssl, HELLO, 0, 0, hello.toString().getBytes(StandardCharsets.UTF_8));

        Frame frame = readFrame(in);
        if (frame.kind == ERROR) {
            throw serverError(frame.payload);
        }
        if (frame.kind != CHALLENGE || frame.payload.length < 16) {
            throw new IOException("El servidor no envió el reto esperado");
        }
        String serverNonce = serverNonce(frame.payload);
        byte[] digest = hmacSha256(key, authMessage(station, user, nonce, serverNonce));
        writeFrame(out, ssl, AUTH, 0, 0, digest);

        frame = readFrame(in);
        if (frame.kind == ERROR) {
            throw serverError(frame.payload);
        }
        if (frame.kind != WELCOME) {
            throw new IOException("El servidor no confirmó la sesión");
        }
        try {
            return new JSONObject(new String(frame.payload, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    static CloudException serverError(byte[] payload) {
        String code = "";
        String message = "";
        try {
            JSONObject object = new JSONObject(new String(payload, StandardCharsets.UTF_8));
            code = object.optString("codigo", "");
            message = object.optString("mensaje", "");
        } catch (Exception ignored) {
        }
        return new CloudException(code, describeError(code, message));
    }

    static String describeError(String code, String message) {
        if ("protocolo".equals(code)) return "La versión del programa no vale para este servidor";
        if ("credenciales".equals(code)) return "El código de emisora, el usuario o la clave no son correctos";
        if ("sin_permiso".equals(code)) return "Ese usuario no tiene permiso para emitir";
        if ("suspendida".equals(code)) return "La emisora está suspendida";
        if ("limite".equals(code)) return "Ya hay otra sesión emitiendo para esta emisora";
        if (message != null && !message.isEmpty()) return message;
        return "El servidor rechazó la sesión";
    }
}

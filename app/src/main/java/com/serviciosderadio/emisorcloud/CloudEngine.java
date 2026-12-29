package com.serviciosderadio.emisorcloud;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Une emisor y receptor en un solo sitio para que la pantalla y el servicio
 * vean siempre lo mismo. Cada uno se silencia por su cuenta.
 */
final class CloudEngine implements CloudSender.Listener, CloudReceiver.Listener {

    interface Ui {
        void onSenderStatus(String text, boolean onAir);

        void onReceiverStatus(String text, boolean listening);
    }

    private static CloudEngine instance;

    static synchronized CloudEngine get() {
        if (instance == null) instance = new CloudEngine();
        return instance;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Ui> uis = new CopyOnWriteArrayList<>();
    private CloudSender sender;
    private CloudReceiver receiver;

    private String senderText = "Sin conectar";
    private String receiverText = "Sin conectar";
    private boolean senderOn;
    private boolean receiverOn;
    private boolean senderMuted;
    private boolean receiverMuted;

    private CloudEngine() {
    }

    void addUi(Ui value) {
        if (value == null || uis.contains(value)) return;
        uis.add(value);
        value.onSenderStatus(senderText, senderOn);
        value.onReceiverStatus(receiverText, receiverOn);
    }

    void removeUi(Ui value) {
        uis.remove(value);
    }

    boolean senderRunning() {
        return sender != null && sender.isRunning();
    }

    boolean receiverRunning() {
        return receiver != null && receiver.isRunning();
    }

    boolean senderMuted() {
        return senderMuted;
    }

    boolean receiverMuted() {
        return receiverMuted;
    }

    String senderText() {
        return senderText;
    }

    String receiverText() {
        return receiverText;
    }

    void startSender(CloudConfig config) {
        stopSender();
        sender = new CloudSender(config, this);
        sender.setMuted(senderMuted);
        sender.start();
    }

    void stopSender() {
        if (sender != null) {
            sender.stop();
            sender = null;
        }
        senderOn = false;
        senderText = "Sin conectar";
        publishSender();
    }

    void startReceiver(CloudConfig config) {
        stopReceiver();
        receiver = new CloudReceiver(config, this);
        receiver.setMuted(receiverMuted);
        receiver.start();
    }

    void stopReceiver() {
        if (receiver != null) {
            receiver.stop();
            receiver = null;
        }
        receiverOn = false;
        receiverText = "Sin conectar";
        publishReceiver();
    }

    void setSenderMuted(boolean value) {
        senderMuted = value;
        if (sender != null) sender.setMuted(value);
        if (senderOn) {
            senderText = value ? "Emitiendo (micrófono silenciado)" : "Emitiendo";
            publishSender();
        }
    }

    void setReceiverMuted(boolean value) {
        receiverMuted = value;
        if (receiver != null) receiver.setMuted(value);
    }

    boolean anythingRunning() {
        return senderRunning() || receiverRunning();
    }

    @Override
    public void onSenderStatus(String text, boolean onAir) {
        senderText = text;
        senderOn = onAir;
        publishSender();
    }

    @Override
    public void onReceiverStatus(String text, boolean listening) {
        receiverText = text;
        receiverOn = listening;
        publishReceiver();
    }

    private void publishSender() {
        main.post(() -> {
            for (Ui value : uis) value.onSenderStatus(senderText, senderOn);
        });
    }

    private void publishReceiver() {
        main.post(() -> {
            for (Ui value : uis) value.onReceiverStatus(receiverText, receiverOn);
        });
    }
}

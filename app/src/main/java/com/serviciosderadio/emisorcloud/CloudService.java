package com.serviciosderadio.emisorcloud;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** Mantiene la emisión y la escucha vivas con la pantalla apagada. */
public final class CloudService extends Service implements CloudEngine.Ui {

    private static final String CHANNEL = "emision";
    private static final int NOTIFICATION_ID = 1;

    private PowerManager.WakeLock wakeLock;

    static void start(Context context) {
        Intent intent = new Intent(context, CloudService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    static void stop(Context context) {
        context.stopService(new Intent(context, CloudService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        startForeground(NOTIFICATION_ID, buildNotification("Servicios de Radio Cloud", "Preparando"));
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        if (power != null) {
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "emisorcloud:conexion");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire();
        }
        CloudEngine.get().addUi(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!CloudEngine.get().anythingRunning()) {
            stopSelf();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        CloudEngine.get().removeUi(this);
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onSenderStatus(String text, boolean onAir) {
        refresh();
    }

    @Override
    public void onReceiverStatus(String text, boolean listening) {
        refresh();
    }

    private void refresh() {
        CloudEngine engine = CloudEngine.get();
        if (!engine.anythingRunning()) {
            stopSelf();
            return;
        }
        StringBuilder title = new StringBuilder();
        if (engine.senderRunning()) title.append("Emitiendo");
        if (engine.senderRunning() && engine.receiverRunning()) title.append(" y ");
        if (engine.receiverRunning()) title.append("Escuchando");
        String text = engine.senderText() + " · " + engine.receiverText();
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, buildNotification(title.toString(), text));
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager != null && manager.getNotificationChannel(CHANNEL) == null) {
                NotificationChannel channel = new NotificationChannel(CHANNEL,
                        getString(R.string.canal), NotificationManager.IMPORTANCE_LOW);
                channel.setDescription("Emisión y escucha en la nube del servicio");
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification(String title, String text) {
        Intent open = new Intent(this, MainActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pending = PendingIntent.getActivity(this, 0, open, flags);
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL);
        } else {
            builder = new Notification.Builder(this);
        }
        return builder
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(pending)
                .setOngoing(true)
                .build();
    }
}

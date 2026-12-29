package com.serviciosderadio.emisorcloud;

import android.Manifest;
import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

/** Pantalla única: emisor arriba, receptor abajo, cada uno con su silenciado. */
public final class MainActivity extends Activity implements CloudEngine.Ui {

    private static final String PREFS = "emisor_cloud";
    private static final int PERMISO_MICROFONO = 1;

    private final CloudEngine engine = CloudEngine.get();

    private EditText servidor;
    private EditText puerto;
    private EditText emisora;
    private EditText usuario;
    private EditText clave;
    private EditText escucharEmisora;
    private TextView estadoEmisor;
    private TextView estadoReceptor;
    private Button botonEmitir;
    private Button botonEscuchar;
    private CheckBox silenciarMicrofono;
    private CheckBox silenciarSonido;
    private TextView avisoActualizacion;
    private Button botonActualizar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        servidor = findViewById(R.id.servidor);
        puerto = findViewById(R.id.puerto);
        emisora = findViewById(R.id.emisora);
        usuario = findViewById(R.id.usuario);
        clave = findViewById(R.id.clave);
        escucharEmisora = findViewById(R.id.escucharEmisora);
        estadoEmisor = findViewById(R.id.estadoEmisor);
        estadoReceptor = findViewById(R.id.estadoReceptor);
        botonEmitir = findViewById(R.id.botonEmitir);
        botonEscuchar = findViewById(R.id.botonEscuchar);
        silenciarMicrofono = findViewById(R.id.silenciarMicrofono);
        silenciarSonido = findViewById(R.id.silenciarSonido);
        Button guardar = findViewById(R.id.botonGuardar);
        avisoActualizacion = findViewById(R.id.avisoActualizacion);
        botonActualizar = findViewById(R.id.botonActualizar);

        cargar();

        botonEmitir.setOnClickListener(v -> alternarEmision());
        botonEscuchar.setOnClickListener(v -> alternarEscucha());
        guardar.setOnClickListener(v -> {
            guardar();
            Toast.makeText(this, R.string.guardado, Toast.LENGTH_SHORT).show();
        });
        silenciarMicrofono.setOnCheckedChangeListener((v, marcado) -> {
            engine.setSenderMuted(marcado);
            guardar();
        });
        silenciarSonido.setOnCheckedChangeListener((v, marcado) -> {
            engine.setReceiverMuted(marcado);
            guardar();
        });

        pedirPermisos();
        CloudUpdates.check(this, (version, url) -> runOnUiThread(() -> mostrarActualizacion(version, url)));
    }

    private void mostrarActualizacion(String version, String url) {
        if (isFinishing()) return;
        avisoActualizacion.setText(getString(R.string.hay_version_nueva, version));
        avisoActualizacion.setVisibility(View.VISIBLE);
        botonActualizar.setVisibility(View.VISIBLE);
        botonActualizar.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (RuntimeException ignored) {
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        engine.addUi(this);
        refrescarBotones();
    }

    @Override
    protected void onPause() {
        engine.removeUi(this);
        super.onPause();
    }

    private void cargar() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        CloudConfig config = new CloudConfig();
        servidor.setText(prefs.getString("host", config.host));
        puerto.setText(String.valueOf(prefs.getInt("port", config.port)));
        emisora.setText(prefs.getString("station", ""));
        usuario.setText(prefs.getString("user", ""));
        clave.setText(prefs.getString("key", ""));
        escucharEmisora.setText(prefs.getString("listen", ""));
        silenciarMicrofono.setChecked(prefs.getBoolean("mute_mic", false));
        silenciarSonido.setChecked(prefs.getBoolean("mute_out", false));
        engine.setSenderMuted(silenciarMicrofono.isChecked());
        engine.setReceiverMuted(silenciarSonido.isChecked());
    }

    private void guardar() {
        SharedPreferences.Editor editor = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        editor.putString("host", servidor.getText().toString().trim());
        editor.putInt("port", puerto());
        editor.putString("station", emisora.getText().toString().trim());
        editor.putString("user", usuario.getText().toString().trim());
        editor.putString("key", clave.getText().toString());
        editor.putString("listen", escucharEmisora.getText().toString().trim());
        editor.putBoolean("mute_mic", silenciarMicrofono.isChecked());
        editor.putBoolean("mute_out", silenciarSonido.isChecked());
        editor.apply();
    }

    private int puerto() {
        try {
            return Integer.parseInt(puerto.getText().toString().trim());
        } catch (NumberFormatException e) {
            return 8443;
        }
    }

    private CloudConfig configuracion() {
        CloudConfig config = new CloudConfig();
        config.host = servidor.getText().toString().trim();
        if (config.host.isEmpty()) config.host = "pruebas.serviciosderadio.com";
        config.port = puerto();
        config.station = emisora.getText().toString().trim();
        config.user = usuario.getText().toString().trim();
        config.key = clave.getText().toString();
        config.listen = escucharEmisora.getText().toString().trim();
        return config;
    }

    private void alternarEmision() {
        if (engine.senderRunning()) {
            engine.stopSender();
            refrescarBotones();
            if (!engine.anythingRunning()) CloudService.stop(this);
            return;
        }
        CloudConfig config = configuracion();
        if (!config.isComplete()) {
            Toast.makeText(this, R.string.faltan_datos, Toast.LENGTH_LONG).show();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, R.string.permiso_microfono, Toast.LENGTH_LONG).show();
            pedirPermisos();
            return;
        }
        guardar();
        engine.startSender(config);
        CloudService.start(this);
        refrescarBotones();
    }

    private void alternarEscucha() {
        if (engine.receiverRunning()) {
            engine.stopReceiver();
            refrescarBotones();
            if (!engine.anythingRunning()) CloudService.stop(this);
            return;
        }
        CloudConfig config = configuracion();
        if (!config.isComplete()) {
            Toast.makeText(this, R.string.faltan_datos, Toast.LENGTH_LONG).show();
            return;
        }
        guardar();
        engine.startReceiver(config);
        CloudService.start(this);
        refrescarBotones();
    }

    private void refrescarBotones() {
        botonEmitir.setText(engine.senderRunning() ? R.string.parar_emision : R.string.emitir);
        botonEscuchar.setText(engine.receiverRunning() ? R.string.parar_escucha : R.string.escuchar);
    }

    private void pedirPermisos() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, PERMISO_MICROFONO);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }
    }

    @Override
    public void onSenderStatus(String text, boolean onAir) {
        runOnUiThread(() -> {
            estadoEmisor.setText(text);
            botonEmitir.setText(onAir || engine.senderRunning() ? R.string.parar_emision : R.string.emitir);
        });
    }

    @Override
    public void onReceiverStatus(String text, boolean listening) {
        runOnUiThread(() -> {
            estadoReceptor.setText(text);
            botonEscuchar.setText(listening || engine.receiverRunning()
                    ? R.string.parar_escucha : R.string.escuchar);
        });
    }
}

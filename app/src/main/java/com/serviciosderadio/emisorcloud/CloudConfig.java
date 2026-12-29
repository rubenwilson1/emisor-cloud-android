package com.serviciosderadio.emisorcloud;

/** Datos de conexión con la nube del servicio. */
final class CloudConfig {
    String host = "pruebas.serviciosderadio.com";
    int port = 8443;
    String station = "";
    String user = "";
    String key = "";
    String listen = "";

    boolean isComplete() {
        return host != null && !host.trim().isEmpty() && port > 0
                && station != null && !station.trim().isEmpty()
                && key != null && !key.isEmpty();
    }
}

# Servicios de Radio Cloud para Android

Emisor y receptor de audio de Servicios de Radio Broadcaster Cloud en una sola
aplicación, pensada para que una persona se conecte a la emisora desde el
teléfono con lo mínimo: elegir Emitir o Escuchar.

## Qué hace

- **Emisor**: toma el micrófono, lo pasa a 48 kHz estéreo, lo codifica en MP3 a
  128 kbps y lo publica en el flujo 1 de la nube del servicio. Es el mismo
  protocolo y el mismo perfil de audio que el emisor de Windows, para que el
  servidor no tenga que recodificar nada.
- **Receptor**: se suscribe al flujo 1 de una emisora, decodifica el MP3 y lo
  reproduce.
- **Silenciados independientes**: «Silenciar micrófono» deja de mandar audio
  sin cortar la conexión; «Silenciar sonido» deja de sonar sin cortar la
  recepción.
- Servicio en primer plano: la emisión y la escucha siguen con la pantalla
  apagada.
- Los ajustes (servidor, puerto, código de emisora, usuario, clave y emisora a
  escuchar) se guardan en el teléfono.

## Protocolo

El de siempre, versión 1, sobre TLS:

1. `HELLO` con emisora, cliente, nonce y, si lo hay, usuario.
2. El servidor contesta `CHALLENGE` con 16 bytes de nonce.
3. `AUTH` con el HMAC-SHA256 de la clave sobre
   `srbc-audio-v1|emisora[|usuario]|nonce_cliente|nonce_servidor`.
4. `WELCOME` y a partir de ahí fotogramas `AUDIO` del flujo 1, `PING`/`PONG`
   cada 5 s y `CONTROL` cuando la nube descarta audio por bitrate.

La cabecera de cada trama son 12 bytes en orden de red: versión, tipo, flujo
(2), secuencia (4) y longitud (4).

## Cómo se compila

Con Java 17 y el SDK de Android 34:

```
./gradlew assembleRelease
```

La firma se toma de las variables `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`,
`KEY_ALIAS` y `KEY_PASSWORD`; sin ellas sale una APK sin firmar. En GitHub se
compila sola con el flujo de `.github/workflows/apk.yml` y deja la APK en la
última versión.

## Terceros

El codificador MP3 es LAME portado a Java: **jump3r**, de Ken Händel, bajo
licencia LGPL 2.1 (`app/src/main/java/de/sciss/jump3r`). Se ha montado sin
`javax.sound`, que no existe en Android, y con el depósito de bits desactivado
para que cada fotograma se pueda decodificar solo.

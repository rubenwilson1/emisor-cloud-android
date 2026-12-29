# Componentes de terceros

## jump3r (LAME en Java)

- Origen: https://github.com/Sciss/jump3r (artefacto `de.sciss:jump3r:1.0.5`).
- Autor: Ken Händel. Es un port a Java de LAME.
- Licencia: GNU Lesser General Public License, versión 2.1.
- Uso en esta aplicación: codificador MP3 del emisor. El código está en
  `app/src/main/java/de/sciss/jump3r` (paquetes `mp3` y `mpg`), sin la clase
  `lowlevel.LameEncoder`, que depende de `javax.sound` y no existe en Android.

El texto de la licencia LGPL 2.1 está en
https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html

# Xtream

[English](README.md) | [Português](README.pt-BR.md) | **Español**

**Mira y graba la pantalla de tu Xbox 360 RGH directamente en tu teléfono Android — sin capturadora y sin PC.**

Xtream es una app de Android que recibe, por tu red local, la imagen y el
audio capturados en la consola por el módulo `Xbox360Stream.xex`
(360Stream/PERFORMER-AV). En el teléfono ves la pantalla del juego en
tiempo real y grabas video MP4 (H.264 + AAC) con un toque.

Versión pública actual: **v1.1.3** — descarga el APK desde la
[página de releases](../../releases).

## Novedades de la v1.1.3

- **Idioma automático** — English, Português o Español, según el
  idioma del teléfono, con selector manual (🌐) en la app.
- **IP del teléfono grande arriba** en la pantalla — tócala para
  copiarla. Esa IP es el valor de `PC_IP` en `PERFORMER-AV.ini`.
- **Presets de calidad nuevos**, incluido **Patata 320×240** para
  juegos pesados o Wi-Fi débil (lista completa abajo).
- **Pantalla "Novedades"** que se muestra una vez después de
  actualizar.
- **Aviso de actualización** — cuando salga una versión nueva, la
  app la muestra con botón de descarga. Comprueba como máximo 1 vez
  al día; toca **Buscar actualizaciones** para comprobar al instante.

Probado en un Xbox 360 RGH real: 640×480 a unos 24 FPS con audio y
grabación MP4 funcionando, incluso grabaciones seguidas.

## Requisitos

- Xbox 360 con **RGH**
- Teléfono Android y Xbox en la **misma red local** (mismo router;
  conectar el Xbox por cable ayuda a la estabilidad)
- Pendrive con `Xbox360Stream.xex` y `PERFORMER-AV.ini` en la **raíz**
  (archivos del paquete original del módulo — no incluidos en este
  repositorio; el zip del módulo está adjunto a la release)
- **XBGuard** instalado en la consola, para cargar el módulo

## Instalación y uso

1. Instala el APK de la [release](../../releases). Android avisará sobre
   "fuente desconocida" — es normal para un APK fuera de la Play Store.
2. Abre **Xtream** y anota la **IP del teléfono** que se muestra
   grande arriba en la app (tócala para copiarla).
3. Edita `PERFORMER-AV.ini` en el pendrive: define `PC_IP` con la **IP
   de tu teléfono** (a pesar del nombre `PC_IP`, ahí va la IP del
   teléfono).
4. Pon `Xbox360Stream.xex` y `PERFORMER-AV.ini` sueltos en la **raíz del
   pendrive** y conecta el pendrive al Xbox.
5. Abre el juego que quieres grabar. Deja la app abierta en la pantalla
   "Esperando al Xbox...".
6. En **XBGuard**, abre el *module loader* y carga
   `Xbox360Stream.xex` **ya dentro del juego**.

   > ⚠️ **Importante:** `Xbox360Stream.xex` es un **módulo**
   > (*load module*), no un juego. **No funciona como plugin de
   > DashLaunch** (ponerlo en un slot de plugin fue probado y no
   > conecta), y abrirlo desde Aurora/XeXMenu no hace nada. El único
   > camino que funciona es cargarlo con el *module loader* de
   > **XBGuard**, ya dentro del juego, con la app del teléfono
   > esperando la conexión.

7. En pocos segundos la app muestra "Xbox conectado", con imagen y
   sonido. Toca **● GRABAR** para guardar el MP4 en
   `Movies/360Stream`.

## Presets de calidad

| Preset | Cuándo usar |
|---|---|
| Dinámico 30 | Predeterminado — empieza por este |
| Equilibrado 640×480 · 30 FPS | Estable |
| 640×480 · 60 FPS | Más fluido; pesa más en el juego y en la red |
| Ligero Q45 | Juego pesado o imagen fallando |
| Calidad 640×480 · 30 FPS Q75 | Imagen más nítida; pesa más |
| Calidad 640×480 · 60 FPS Q75 | Más nítido y fluido; el más pesado |
| Muy ligero 426×320 Q40 | Juego pesado o Wi-Fi débil |
| Patata 320×240 Q35 | Wi-Fi más débil / juegos más pesados |

## Al terminar

- Para una pausa rápida, usa **⏸ Pausar** — la conexión sigue activa.
- **Preparar para cerrar** detiene la captura en el módulo. Espera el
  mensaje "✅ Seguro descargar el XEX ahora". Para volver a usarlo hay que **reiniciar el
  Xbox** y cargar el módulo de nuevo ya dentro del juego — XBGuard no
  tiene botón de descarga, y cargar el módulo sobre el que ya está
  residente no reconecta.

## Limitaciones conocidas

- **Cambiar de juego pierde la conexión.** Abrir o cambiar de juego con
  el módulo ya cargado congela la captura y corta la conexión; tocar un
  preset no lo descongela. Recuperación: reiniciar el Xbox, abrir el
  juego nuevo y cargar el módulo de nuevo dentro de él. Dentro de un
  mismo juego, la captura funciona de forma estable por minutos.
- **Un juego muy pesado puede tironear** — la consola captura y comprime
  la imagen mientras corre el juego. Usa **Ligero Q45**, **Muy ligero**
  o **Patata**.
- La calidad es la de una captura local de 640×480, no la de una
  capturadora HDMI.

## Solución de problemas

- La `PC_IP` del `.ini` tiene que ser la IP que la app muestra **en ese
  momento** — la IP del teléfono puede cambiar al reconectar al Wi-Fi.
- Xbox y teléfono tienen que estar en el mismo router. Apaga los datos
  móviles del teléfono y, si el router lo tiene, el "aislamiento de
  clientes/AP isolation".
- No uses el `.xex` como plugin de DashLaunch: así no conecta. Cárgalo
  con el *module loader* de XBGuard, dentro del juego.
- Revisa el registro de la app: escuchar en el puerto 36000 significa
  que la app está lista; una conexión aceptada significa que el Xbox
  llegó al teléfono.

## Compilar desde el código

Java puro, sin Gradle/AndroidX. Requiere OpenJDK 17 y el Android SDK
(`platforms;android-34`, `build-tools;34.0.0`) en `~/android-sdk`
(o definido en `$ANDROID_SDK_ROOT`):

```bash
./build.sh
```

El script genera una clave de firma local (`debug.keystore`) si no
existe. Los APK que compiles tú tendrán una firma distinta de la release
oficial y no se instalan sobre ella sin desinstalar antes.

Prueba de protocolo sin consola (simulador del módulo en la JVM):

```bash
javac -encoding UTF-8 -d /tmp/teste src/br/xtream/app/Protocol.java tests/HostReceiver.java
java -cp /tmp/teste HostReceiver 36001 &
python3 tests/simulador_xex.py 127.0.0.1 36001
```

## Créditos

- Módulo `Xbox360Stream.xex` / PERFORMER-AV: créditos — **autor no
  encontrado**.
- Xtream es un port no oficial, hecho por un fan, del visor de PC de
  360Stream/PERFORMER-AV para Android. No está afiliado a Microsoft.

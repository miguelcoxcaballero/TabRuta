# TabRuta

Receptor nativo y experimental de Android Auto para la **Samsung Galaxy Tab S8 de 11 pulgadas**.
Instala la APK en la tablet. El móvil ejecuta Android Auto y proyecta las apps
compatibles. La tablet muestra el vídeo a pantalla completa, envía los toques
y puede reproducir la música y las indicaciones.

[Descargar TabRuta 1.1.0](https://github.com/miguelcoxcaballero/TabRuta/releases/download/v1.1.0/TabRuta-1.1.0.apk) · [Guía de GitHub Pages](https://miguelcoxcaballero.github.io/TabRuta/) · [Comprobaciones y límites](PRUEBAS.md)

![Inicio de TabRuta](docs/assets/inicio.webp)

## Primera conexión

Con el vehículo parado, abre el APK en **Mis archivos** y autoriza la instalación
desde esa aplicación si Android lo pide. Revoca el permiso cuando termines.
Respeta los avisos de seguridad del dispositivo. Comprueba la huella SHA-256
publicada junto al APK antes de instalarlo. Si tienes la versión 1.0.0,
elige **Actualizar** sin desinstalar. Se conservan las preferencias de audio,
los vínculos Bluetooth de Android y los perfiles elegidos manualmente.

La APK requiere Android 12 o superior y un sistema ARM64. Una Tab S6 Lite
que cumpla ambos requisitos es candidata para una prueba a 720p por USB.
La Tab S5e con Android 11 de fábrica actualizado queda fuera de esta versión.
El diseño y las pruebas se han centrado en el formato de la Tab S8.

### Cable USB-C

1. Abre TabRuta, pulsa **Por USB** y lee el aviso inicial. La voz y las notificaciones son opcionales.
2. Desbloquea el teléfono. Usa un cable de datos y deja que **la tablet controle la conexión USB**. Un adaptador OTG en la tablet puede ayudar si se invierten los roles.
3. En el móvil elige Android Auto, acepta el permiso USB en la tablet y completa el primer inicio en el móvil. Si la lista de dispositivos está vacía, prueba otro cable y vuelve a buscar.

### Sin cables

1. Activa Bluetooth y Wi-Fi en los dos equipos. Para la primera vinculación, deja abierto **Ajustes → Conexiones → Bluetooth** en el S24 Ultra. El móvil debe ser compatible con Android Auto inalámbrico.
2. En la tablet pulsa **Sin cables**. Permite los dispositivos cercanos y la ubicación precisa. Mantén activo el servicio de ubicación.
3. Pulsa **Galaxy S24 Ultra** o el nombre que hayas elegido en el móvil. La lista separa los teléfonos vinculados de los disponibles. Comprueba el código en ambos equipos y acepta Android Auto en el móvil.
4. Si el teléfono no aparece, toca **Buscar de nuevo** o **Buscar otro móvil**. Si Android aún no anuncia el tipo, usa **Ver equipos sin identificar**. También puedes pulsar **Hacer visible la tablet** y vincular desde el móvil.
5. Con **Cancelar** interrumpes el intento. **Pausar Wi-Fi** detiene la espera del receptor y mantiene la radio de la tablet encendida.

### Si la tablet oculta la dirección Wi-Fi

En One UI, la tablet puede ocultar la dirección de su propio grupo Wi-Fi Direct
aunque tenga los permisos. TabRuta vuelve a comprobarla y puede probar una
red local de Android. Si la tablet ya encontró este problema en la 1.0.0,
empieza por esa segunda vía. Recuerda el método que haya conectado.

Cuando aparezca **Completar desde el móvil**, instala también la misma APK en
el S24 Ultra. Con ambos dispositivos vinculados, pulsa esa opción en la tablet.
En el móvil abre **Ayudar a mi tablet**, permite Dispositivos cercanos y
ubicación precisa, y selecciona la tablet. Verifica que coincide el nombre
de la red. Esta ayuda solo dura durante la identificación del grupo.

Como alternativa, conecta la tablet al punto de acceso de tu propio móvil.
En los ajustes de Android Auto en el teléfono, toca **Versión** diez veces y en ⋮
elige **Iniciar servidor de la unidad principal**, si está disponible. En la
tablet pulsa **Sin cables → Usar el punto de acceso del móvil → Conectar**.
TabRuta usa la puerta de enlace privada de esa Wi-Fi en el puerto 5277.
Si usas otra red de confianza, puedes introducir la IP con **Ayuda → Conectar
por IP del móvil → Abrir lista**. Detén el servidor cuando termines.

## Pantalla y sonido

En horizontal, elige **Pantalla** o **Audio y voz** en el menú lateral.
En una ventana estrecha encontrarás estas opciones en la barra inferior.
Los ajustes se guardan automáticamente. Si ya hay una sesión activa,
vuelve a conectar el teléfono para negociar la nueva configuración.

| Ajuste | Qué hace |
| --- | --- |
| Recomendada | 1080p H.264 con objetivo de 60 fps. Es el perfil inicial y sustituye al automático en la instalación anterior. |
| Menos consumo | 720p H.264 con objetivo de 60 fps. El móvil procesa un 56 % menos de píxeles por imagen que a 1080p. El ahorro de energía real depende del teléfono. |
| Máxima nitidez | 1440p H.265 con objetivo de 60 fps si el móvil lo admite. |
| Automática | Elige el tamaño según el panel y el decodificador disponible. |
| Compatibilidad | 720p H.264 a 30 fps sin solicitar modos especiales de baja latencia. |
| Mostrar FPS | Compara los fotogramas de vídeo recibidos en la tablet con la salida del decodificador. El símbolo — significa que faltan datos. |
| Llenar la pantalla | Usa el panel 16:10 y adapta los márgenes de proyección y las coordenadas táctiles. |
| Audio y voz | Música e indicaciones en la tablet, solo indicaciones o audio en el móvil. Incluye prueba local del sonido y controles de micrófono. |
| Ayuda → Diagnóstico y permisos | Comprueba capacidades, permisos y estado local de la proyección. |

La pantalla física tiene **2560 × 1600**. La resolución transmitida la acuerdan
los dos dispositivos. Para aprovechar el panel coloca la tablet en horizontal y
maximiza TabRuta. Android 16 puede gestionar el giro en pantallas grandes. Las apps disponibles, el asistente y los mensajes dependen
del móvil y de Android Auto. El audio de las llamadas puede quedarse en el móvil
o pasar al coche si la tablet no ofrece un perfil manos libres Bluetooth compatible.
No se ha comprobado el funcionamiento de extremo a extremo con una Tab S8 física.

### Si hay saltos o el teléfono se calienta

Android Auto sigue dibujando y codificando en el móvil. La tablet da prioridad
a su decodificador de hardware con salida directa a pantalla, gestiona los
toques, reproduce el audio y puede recibir el micrófono. En 2,4 GHz o ante una
conexión lenta, el receptor puede limitar el perfil a 720p y 30 fps.

Prueba a mover el mapa con el coche detenido y compara **Entrada** y **Salida**.
Una imagen estática puede bajar ambas cifras. Si ambas van bajas en movimiento,
prueba 720p y repite con cable para separar la carga del móvil de la red. Si
la entrada es alta y la salida baja, revisa el decodificador en **Ayuda →
Diagnóstico y permisos**. La aplicación no mide la temperatura del móvil.

## Actualizaciones

**Ayuda → Actualizaciones** abre [Inhouse Services Updater](https://github.com/miguelcoxcaballero/inhouse-services-updater).
La app comprueba si hay novedades al volver al inicio cuando no hay proyección
ni vinculación. Puedes descargar la APK, aceptar el permiso de instalación si
Android lo solicita y confirmar el cambio. La opción **Later** pospone los avisos
automáticos 14 días. La comprobación manual sigue disponible.

- El canal inicial **B** recibe las versiones revisadas que el propietario autorice expresamente.
- El canal **A** incluye las versiones de desarrollo y las de B. Exige aceptar el aviso y deslizar la confirmación. Cambiar de canal mantiene la instalación vigente.
- Los catálogos están en `updates/A.json` y `updates/B.json` en la rama `main`. El publicador genera la entrada A después de verificar la descarga pública exacta. B queda vacío hasta una publicación autorizada. Sin un repositorio público accesible el comprobador no puede recuperar versiones.

## Compilación

Requiere JDK 21, Git, Python 3.10+ y el SDK de Android con plataforma 36,
Build Tools 35.0.0, NDK 29.0.14206865 y CMake 3.22.1. Define `ANDROID_HOME`
o `sdk.dir` en un archivo `local.properties` local. El wrapper usa Gradle 8.14.4.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:assembleRelease
```

La primera sincronización prepara el código de Open Headunit y libusb en
`.engine/src`. El ZIP de fuentes contiene sus archivos originales y los de
FFmpeg en `.engine/`. Si faltan los de Open Headunit o libusb, se descargan
de sus repositorios originales y se comprueba la huella SHA-256 de cada uno.
La compilación usa el NDK para crear libusb a partir del código fuente.
Las modificaciones de TabRuta se aplican en una copia de trabajo generada.
Edita `app/src/` o los parches, ya que el motor se vuelve a generar al cambiarlos.

El destino habitual es **arm64-v8a**, Android 12 o superior. Para probar en un
emulador x86_64 usa `./gradlew -Pemulator :app:assembleDebug`.
Los APK se generan en `app/build/outputs/apk/`. Las compilaciones de distribución
quedan sin firmar si no se configuran las variables de entorno
`TABRUTA_KEYSTORE` y `TABRUTA_STORE_PASSWORD`, con alias `tabruta`.
`TABRUTA_KEY_PASSWORD` solo hace falta si difiere de la contraseña del almacén.
Conserva la clave de firma fuera del repositorio para las futuras actualizaciones.

## Distribución y web

Para generar el paquete de publicación, coloca los ejecutables de Android Build
Tools en el PATH. Compila la APK firmada para ARM64. El comando siguiente
verifica la firma y actualiza la huella y el tamaño que muestra la página.
Añade `--capturas` para renovar también la galería después de pasar las
pruebas Android. Esa opción requiere ImageMagick 7 con WebP.

```sh
python3 scripts/actualizar_web.py --capturas
```

Guarda los cambios en la rama `main` y elige una carpeta de salida vacía.

```sh
python3 scripts/comprobar_apk.py app/build/outputs/apk/release/app-release.apk
python3 -m unittest discover -s scripts -b
python3 scripts/empaquetar.py ../entrega-1.1
```

El ZIP de publicación contiene un Git bundle, el instalador, las fuentes con el
motor original, las huellas SHA-256 y un asistente para GitHub CLI. Al empaquetar
se obtiene también el código de FFmpeg si falta en la caché. El asistente
está preparado para la cuenta `miguelcoxcaballero` y la versión 1.1.0.
La compilación valida `inhouse-updater.lock.json` con el verificador oficial.
Para sincronizar la revisión fijada consulta `scripts/sincronizar_updater.py`
y [UPDATER.md](UPDATER.md). El instalador compartido se conserva sin cambios.
Lee [LEEME.txt](scripts/LEEME.txt) antes de usarlo. La clave personal de firma
queda fuera de la distribución.

## Código y privacidad

- El receptor se basa en [Open Headunit 4.2.3](https://github.com/andreknieriem/open-headunit/releases/tag/v.4.2.3) bajo GNU AGPL v3. Consulta [créditos y licencias](NOTICE.md).
- [Uso de permisos](PRIVACIDAD.md). No se necesitan root, un dongle ni otra APK en el móvil para la conexión nativa.
- GitHub Pages se configura para servir la web estática desde `main`, carpeta `/docs`. La descarga apunta a la versión publicada en GitHub Releases.
- TabRuta es un proyecto experimental e independiente. Android Auto es una marca de Google LLC.

# TabRuta

Receptor nativo y experimental de Android Auto para la **Samsung Galaxy Tab S8 de 11 pulgadas**.
Instala la APK en la tablet. El móvil ejecuta Android Auto y proyecta las apps
compatibles. La tablet muestra el vídeo a pantalla completa, envía los toques
y puede reproducir la música y las indicaciones.

[Descargar TabRuta 1.0.0](https://github.com/miguelcoxcaballero/TabRuta/releases/download/v1.0.0/TabRuta-1.0.0.apk) · [Guía de GitHub Pages](https://miguelcoxcaballero.github.io/TabRuta/) · [Comprobaciones y límites](PRUEBAS.md)

![Inicio de TabRuta](docs/assets/inicio.webp)

## Primera conexión

Con el vehículo parado, abre el APK en **Mis archivos** y autoriza la instalación
desde esa aplicación si Android lo pide. Revoca el permiso cuando termines.
Respeta los avisos de seguridad del dispositivo. Comprueba la huella SHA-256
publicada junto al APK antes de instalarlo.

### Cable USB-C

1. Abre TabRuta, pulsa **Por USB** y lee el aviso inicial. La voz y las notificaciones son opcionales.
2. Desbloquea el teléfono. Usa un cable de datos y deja que **la tablet controle la conexión USB**. Un adaptador OTG en la tablet puede ayudar si se invierten los roles.
3. En el móvil elige Android Auto, acepta el permiso USB en la tablet y completa el primer inicio en el móvil. Si la lista de dispositivos está vacía, prueba otro cable y vuelve a buscar.

### Sin cables

1. Activa Bluetooth y Wi-Fi en ambos dispositivos. El teléfono debe admitir Android Auto inalámbrico y Wi-Fi de 5 GHz.
2. En TabRuta pulsa **Sin cables** y permite los dispositivos cercanos. En Android 12, Wi-Fi Direct también requiere ubicación precisa y que el servicio de ubicación esté activo.
3. Vincula los equipos en los ajustes Bluetooth. Comprueba el código en ambos. Vuelve a **Sin cables**, elige el teléfono y confirma Android Auto en él. Wi-Fi Direct se configura durante el enlace.
4. Si necesitas detener la espera de conexiones, pulsa **Pausar Wi-Fi**. Solo se detiene el enlace del receptor.

### Si falla la negociación inalámbrica

Conecta ambos equipos a la misma red privada o usa el punto de acceso del móvil.
Si tu versión de Android Auto ofrece el servidor de la unidad principal, abre los
ajustes de Android Auto en el móvil, toca **Versión** diez veces y en ⋮ elige
**Iniciar servidor de la unidad principal**. En la tablet ve a **Ayuda → Conectar
por IP del móvil → Abrir lista**, añade la IP del teléfono y pulsa conectar.
Esta modalidad usa el puerto 5277. Detén el servidor cuando termines.

## Pantalla y sonido

En horizontal, elige **Pantalla** o **Audio y voz** en el menú lateral.
En una ventana estrecha encontrarás estas opciones en la barra inferior.
Los ajustes se guardan automáticamente. Si ya hay una sesión activa,
vuelve a conectar el teléfono para negociar la nueva configuración.

| Ajuste | Qué hace |
| --- | --- |
| Automática | Adapta el vídeo al panel y al decodificador. Puede solicitar 1440p a 60 fps y aceptar una resolución inferior. |
| 1440p | Solicita 2560 × 1440 con H.265. Requiere un móvil que acepte ese perfil. |
| 1080p o 720p | H.264 para solucionar pantalla negra, cortes o latencia. 720p limita la petición a 30 fps. |
| Llenar la pantalla | Usa el panel 16:10 y adapta los márgenes de proyección y las coordenadas táctiles. |
| Audio y voz | Música e indicaciones en la tablet, solo indicaciones o audio en el móvil. Incluye prueba local del sonido y controles de micrófono. |
| Ayuda → Diagnóstico y permisos | Comprueba capacidades, permisos y estado local de la proyección. |

La pantalla física tiene **2560 × 1600**. La resolución transmitida la acuerdan
los dos dispositivos. Para aprovechar el panel coloca la tablet en horizontal y
maximiza TabRuta. Android 16 puede gestionar el giro en pantallas grandes. Las apps disponibles, el asistente y los mensajes dependen
del móvil y de Android Auto. El audio de las llamadas puede quedarse en el móvil
o pasar al coche si la tablet no ofrece un perfil manos libres Bluetooth compatible.
No se ha comprobado el funcionamiento de extremo a extremo con una Tab S8 física.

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
python3 scripts/empaquetar.py ../entrega
```

El ZIP de publicación contiene un Git bundle, el instalador, las fuentes con el
motor original, las huellas SHA-256 y un asistente para GitHub CLI. Al empaquetar
se obtiene también el código de FFmpeg si falta en la caché. El asistente
está preparado para la cuenta `miguelcoxcaballero` y la versión 1.0.0.
Lee [LEEME.txt](scripts/LEEME.txt) antes de usarlo. La clave personal de firma
queda fuera de la distribución.

## Código y privacidad

- El receptor se basa en [Open Headunit 4.2.3](https://github.com/andreknieriem/open-headunit/releases/tag/v.4.2.3) bajo GNU AGPL v3. Consulta [créditos y licencias](NOTICE.md).
- [Uso de permisos](PRIVACIDAD.md). No se necesitan root, un dongle ni otra APK en el móvil para la conexión nativa.
- GitHub Pages se configura para servir la web estática desde `main`, carpeta `/docs`. La descarga apunta a la versión publicada en GitHub Releases.
- TabRuta es un proyecto experimental e independiente. Android Auto es una marca de Google LLC.

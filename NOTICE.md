# Créditos y licencias

TabRuta 1.1.9 es una adaptación independiente del 30 de diciembre de 2026.
Se distribuye con el código fuente bajo GNU AGPL v3 y sin garantía. Consulta
[LICENSE](LICENSE) y el [aviso de Michael A. Reid](COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt).

- [Open Headunit 4.2.3](https://github.com/andreknieriem/open-headunit/tree/dd8e61c35234540858d68d0801ea8a129007ff7c), © André Rinas y colaboradores. Incluye la implementación de proyección, controles, protocolo, USB, Bluetooth, audio y vídeo.
- [Inhouse Services Updater](https://github.com/miguelcoxcaballero/inhouse-services-updater/tree/91e56ec768a5703715c6a2e0960f4abfbc64eb73), de miguelcoxcaballero. Comprobación opcional, canales y descarga. Procedencia y huellas en `inhouse-updater.lock.json`.
- [Headunit](https://github.com/mikereidis/headunit), © 2011–2015 Michael A. Reid. El motor también reconoce a Lasse Heitgres por [LIVI](https://github.com/f-io/LIVI).
- [FFmpeg 9.0.2](https://ffmpeg.org/releases/ffmpeg-9.0.2.tar.xz), LGPL 2.1 o posterior. El motor incluye bibliotecas compartidas de decodificación, cabeceras, licencia y [opciones de compilación](https://github.com/andreknieriem/open-headunit/tree/dd8e61c35234540858d68d0801ea8a129007ff7c/app/src/main/cpp/ffmpeg).
- [libusb 1.0.30](https://github.com/libusb/libusb/releases/tag/v1.0.30), LGPL 2.1 o posterior. Biblioteca compartida de acceso USB. El proyecto la compila con el NDK a partir del código original y la configuración para Android.
- Kotlin, AndroidX, Material Components, protobuf, Conscrypt, Glide, ZXing, Bouncy Castle y las restantes dependencias conservan sus licencias respectivas. Véanse `app/build.gradle.kts`, los avisos del motor y los metadatos de las dependencias.
- La aplicación y la web usan subconjuntos locales de [Google Sans](https://github.com/google/fonts/tree/main/ofl/googlesans), © 2025 The Google Sans Project Authors, [SIL Open Font License 1.1](docs/assets/FONT-LICENSE.txt). Los textos del sistema Android usan su tipografía predeterminada.
- Los iconos de interfaz proceden de [Material Symbols Rounded](https://github.com/google/material-design-icons/tree/master/symbols/android) de Google, con [licencia Apache 2.0](docs/assets/ICONS-LICENSE.txt). Se integran como recursos de Android y símbolos SVG. El icono de TabRuta y la ilustración de conexión se dibujaron para este proyecto.

TabRuta añade la interfaz, los perfiles para las Galaxy Tab S8, S5e y S6 Lite,
la compatibilidad con Android 10, el arranque con pantalla negra al recibir corriente, la gestión de permisos por función,
la medición de bordes del vídeo y el zoom uniforme, el selector de origen y la importación opcional del paquete de Android Auto,
el control opcional del servidor local mediante el menú de Android Auto, el diagnóstico, las pruebas, el proceso de distribución y la web.
La aplicación Android Auto es propiedad de Google y se obtiene por separado.
Ni la APK ni el paquete de fuentes de TabRuta incluyen la aplicación de Google.
Los cambios al código de Open Headunit están en `patches/` y
`scripts/prepare_engine.py`. El paquete de fuentes incluye los archivos originales
del motor, de libusb y de FFmpeg, sin modificar y con las huellas comprobadas.

Para modificar o reemplazar las bibliotecas LGPL, ejecuta primero
`python3 scripts/prepare_engine.py`. El código de libusb está en
`.engine/src/app/src/main/cpp/libusb-1.0.30/`. Para FFmpeg, extrae el archivo
`.engine/ffmpeg-9.0.2.tar.xz` y sigue la receta de
`.engine/src/app/src/main/cpp/ffmpeg/README.md`. Sustituye sus tres bibliotecas
en `.engine/src/app/src/main/jniLibs/arm64-v8a/`, vuelve a compilar y firma el APK
con tu propia clave. Si la firma instalada es distinta tendrás que desinstalar
la versión previa, lo que elimina sus datos.

Android Auto, Google y Android son marcas de Google LLC. Samsung y Galaxy son
marcas de Samsung Electronics. TabRuta no tiene afiliación con esas empresas
ni certificación como receptor oficial. Se recomienda probar con el vehículo parado.

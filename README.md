# TabRuta

Receptor nativo y experimental de Android Auto para las **Samsung Galaxy Tab S8, S5e y S6 Lite**.
Instala TabRuta en la tablet. En **Conexión** puedes elegir el teléfono o
probar la aplicación de Android Auto de Google en la propia tablet. El receptor
muestra el vídeo a pantalla completa, envía los toques y reproduce el audio.

[TabRuta 1.1.9 en GitHub Releases](https://github.com/miguelcoxcaballero/TabRuta/releases/tag/v1.1.9) · [Guía de GitHub Pages](https://miguelcoxcaballero.github.io/TabRuta/) · [Comprobaciones y límites](PRUEBAS.md)

![Inicio de TabRuta](docs/assets/inicio.webp)

## Primera conexión

Con el vehículo parado, abre el APK en **Mis archivos** y autoriza la instalación
desde esa aplicación si Android lo pide. Revoca el permiso cuando termines.
Respeta los avisos de seguridad del dispositivo. Comprueba la huella SHA-256
publicada junto al APK antes de instalarlo. Si ya usas TabRuta,
elige **Actualizar** sin desinstalar. Se conservan las preferencias de audio,
los vínculos Bluetooth de Android y los perfiles elegidos manualmente.

La APK requiere Android 10 o superior y un sistema ARM64. En la página de
la versión, elige **TabRuta-1.1.9.apk**. Si el navegador integrado se queda
al 100 %, abre la página en Chrome o Samsung Internet. Solo se puede instalar
el archivo cuando el navegador ha finalizado la descarga.

**Si en la S5e ves «There was a problem while parsing the package»**, comprueba
el nombre del archivo en Descargas. En Android 10 abre **TabRuta-1.1.9.apk**
o una versión posterior compatible. La 1.1.2 requería Android 11.
Si el error persiste, comprueba el tamaño y la huella de la descarga.

| Tablet | Panel | Ajuste inicial de vídeo |
| --- | --- | --- |
| Galaxy Tab S8 de 11 pulgadas | 2560 × 1600 | 1080p |
| Galaxy Tab S5e Wi-Fi SM-T720 y LTE SM-T725 con Android 10 u 11 | 2560 × 1600 | 720p |
| Galaxy Tab S6 Lite de 2020, 2022 o 2024 | 2000 × 1200 | 720p |

Los tres perfiles solicitan 60 fps. La tasa real depende del dispositivo que ejecuta Android Auto.
La [guía de Samsung de la S5e, páginas 99 y 100](https://downloadcenter.samsung.com/content/UM/202104/20210429112908730/SM-T72X_UM_Open_RR_Spa_Rev.1.0_210413.pdf#page=99)
describe Wi-Fi Direct y Bluetooth. La tablet no necesita SIM. Falta validar la
proyección y la reconexión con los equipos físicos de cada modelo.

## Elige dónde se ejecuta Android Auto

En **Conexión** verás dos opciones. **Móvil** es la inicial. **Esta tablet**
abre la configuración de la proyección local. Para cambiar de teléfono usa
**Otras conexiones → Elegir otro móvil** o pulsa **Cambiar de móvil** si ya hay
una sesión activa. Se conservan los vínculos Bluetooth al cambiar de origen.

### Proyección local en la tablet

TabRuta muestra el Android Auto de Google. Para ver la imagen y usar los controles en TabRuta sin configurar otra aplicación en la tablet, elige **Conexión → Móvil**. Android Automotive OS es un sistema operativo y no se instala dentro de TabRuta.

La **Proyección local** es experimental. Depende del [servidor de la unidad principal](https://developer.android.com/training/cars/testing/dhu) de Android Auto en la propia tablet. Con **Servidor automático**, TabRuta usa los botones visibles de la aplicación de Google en esta tablet. El control viene desactivado.

1. Con el vehículo parado, abre **Conexión → Esta tablet**. En ventanas pequeñas elige **Inicio → Esta tablet**. Si Android Auto ya está instalado, ve al paso 3. Si está desactivado, abre su ficha y pulsa **Activar**.
2. Prueba **Abrir Google Play**. Si Play indica que el dispositivo es incompatible, **Descargar última versión** busca la edición estable más reciente de [Android Auto en APKMirror](https://www.apkmirror.com/apk/google-inc/android-auto/) para ARM64 según la versión de Android y la densidad de la pantalla. Si cambia la web o la consulta falla, se abre la ficha de la versión o el listado. Pulsa **Download APK Bundle** y guarda el archivo. Vuelve a TabRuta, pulsa **Importar paquete** y elige el `.apkm` completo de Descargas. Android te puede pedir permiso para instalar desde TabRuta. Revisa la confirmación de Android y retira ese permiso al acabar.
3. Abre **Ajustes de Android Auto** en la tablet, pulsa diez veces **Versión** y acepta las opciones de desarrollador. En los coches conectados anteriormente, comprueba que se permite añadir coches nuevos. Utiliza una red de confianza.
4. Vuelve a **Conexión → Esta tablet → Servidor automático**. Lee el aviso. Si aceptas, activa **TabRuta · Servidor de Android Auto** en Accesibilidad. En Samsung puede aparecer en **Aplicaciones instaladas**. Vuelve y pulsa **Conectar en esta tablet**.
5. TabRuta abre brevemente los ajustes de Android Auto para iniciar el servidor y lo para al finalizar, incluso si ya estaba encendido. La tablet debe estar desbloqueada. Si Android no permite la acción, revisa **Comprobar y parar el servidor** o páralo desde el menú **⋮**. Para desactivar la gestión, pulsa **Servidor automático** otra vez.

**Uso manual.** Si prefieres prescindir de Accesibilidad, elige **⋮ → Iniciar servidor de la unidad principal** en Android Auto. Pulsa **Conectar en esta tablet** y para el servidor desde el mismo menú al terminar.

**«Head unit server running».** Esta notificación confirma que el servidor se ha iniciado. La proyección necesita además que Android Auto responda. TabRuta usa una sola conexión en `127.0.0.1:5277` o `[::1]:5277`. Si no llegan datos en 15 segundos, cierra la conexión, espera 3 segundos y vuelve a intentarlo una vez. Con la gestión automática también intenta reiniciar el servidor. Si vuelve a fallar, pulsa **Ver opciones** para revisar el motivo o **Usar mi móvil** para recuperar la conexión anterior.

En modo local, la aplicación de Google genera la interfaz y codifica el vídeo. La tablet también decodifica el vídeo. Necesita sus propias aplicaciones, ubicación y conexión de datos para las funciones en línea. Las llamadas y mensajes del S24 no se transfieren.

**Compatibilidad experimental.** Google [documenta teléfonos compatibles](https://support.google.com/androidauto/answer/6348019?hl=es). Instalar el paquete en una Galaxy Tab no garantiza el acceso a la proyección. Algunas versiones exigen que Android Auto venga integrado en el sistema o tenga permisos de proyección. Si los ajustes no se abren, el servidor no inicia o el sistema rechaza la conexión, vuelve a **Conexión → Móvil**. TabRuta no modifica Android Auto ni concede permisos de sistema.

Puedes usar **Importar paquete** con un archivo completo `.apkm` o una `.apk` de Android Auto. TabRuta comprueba el identificador, el certificado de firma de Google, la versión mínima de Android y que se trate de una actualización si ya lo tienes. Android comprueba las partes al instalarlas. No se necesita otro instalador.

![Configuración de la proyección en la tablet](docs/assets/ejecucion.webp)

### Quitar bordes negros

Activa **Pantalla → Quitar bordes negros** antes de conectar. Se mantiene
tu elección anterior. En una instalación nueva viene desactivado.

La tablet mide la imagen recibida, incluso si el móvil eligió otra resolución
en Automática. Comprueba los cuatro lados y las esquinas, incluida la zona de
la flecha de volver. El lado con menos espacio disponible limita el ajuste.
Reserva un margen de seguridad y recorta lo mismo por cada lado en píxeles
de pantalla. Puede quedar una línea fina para proteger los controles.

Si el marco tarda en aparecer, la búsqueda continúa durante los primeros
30 segundos de vídeo. Al confirmar el marco, la imagen se amplía una sola vez
con una animación de 460 ms que se pausa mientras tocas la pantalla.
Si falta espacio en algún lado, se mantiene el tamaño original.

La línea **Bordes** de **Ayuda → Diagnóstico y permisos** indica los píxeles
recortados por lado o los valores de la última medición. Un signo de interrogación
indica que en ese lado no se confirmó dónde termina el marco. La opción
**Llenar la pantalla** controla por separado la relación de aspecto.

## Conexión a un móvil

### Cable USB-C

1. Abre TabRuta, pulsa **Por USB** y lee el aviso inicial. La voz y las notificaciones son opcionales.
2. Desbloquea el teléfono. Usa un cable de datos y deja que **la tablet controle la conexión USB**. Un adaptador OTG en la tablet puede ayudar si se invierten los roles.
3. En el móvil elige Android Auto, acepta el permiso USB en la tablet y completa el primer inicio en el móvil. Si la lista de dispositivos está vacía, prueba otro cable y vuelve a buscar.

### Sin cables

1. Activa Bluetooth y Wi-Fi en los dos equipos. Para la primera vinculación, deja abierto **Ajustes → Conexiones → Bluetooth** en el S24 Ultra. El móvil debe ser compatible con Android Auto inalámbrico.
2. En la tablet pulsa **Sin cables**. Permite la ubicación precisa y deja la ubicación activa. Desde Android 12 también permite los dispositivos cercanos.
3. Pulsa una vez **Galaxy S24 Ultra** o el nombre de tu móvil. La lista separa los teléfonos vinculados de los disponibles. La primera vez, comprueba el código en ambos equipos. Acepta el permiso de Android Auto si aparece.
4. Si el teléfono no aparece, toca **Buscar de nuevo** o **Buscar otro móvil**. Si Android aún no anuncia el tipo, usa **Ver equipos sin identificar**. También puedes pulsar **Hacer visible la tablet** y vincular desde el móvil.
5. Con **Cancelar** interrumpes el intento. **Pausar búsqueda** detiene la espera del receptor y mantiene la radio de la tablet encendida.

### Si solo aparece «Conectado para llamadas»

Ese texto de Android identifica el manos libres. La proyección necesita que el
móvil abra el canal de Android Auto, reciba la red y se conecte por Wi-Fi.

1. Deja Bluetooth y Wi-Fi activados. Si el móvil indica que Android Auto se está conectando, espera en **Sin cables**. Puede que no aparezca ningún aviso.
2. **Red local de la tablet** y **Wi-Fi Direct** son dos opciones válidas. Android Auto elige la red automáticamente. El contador mide el intento completo, incluso si cambia de red. Evita seleccionar la red a mano o borrar la vinculación mientras se conecta.
3. Si termina con error, sigue la indicación de la tablet. **Volver a intentar** vuelve a contactar con el móvil. **Vincular de nuevo** aparece si se ha perdido el emparejamiento. Si Android conserva un vínculo dudoso, **Abrir Bluetooth** permite comprobarlo en Ajustes.
4. En **Ayuda → Diagnóstico y permisos → Último enlace**, revisa el tiempo transcurrido desde que empezó el intento hasta cada paso. Si falta la respuesta de Android Auto, comprueba en el móvil que permite añadir coches.

| Esperando a Android Auto | Esperando la conexión Wi-Fi |
| --- | --- |
| [![Bluetooth listo, esperando a Android Auto](docs/assets/llamadas.webp)](docs/assets/llamadas.webp) | [![La tablet ha enviado la red. Esperando al Wi-Fi](docs/assets/enlace.webp)](docs/assets/enlace.webp) |

Las capturas muestran un S24 Ultra simulado. La pantalla de la derecha indica que la tablet ha enviado la red. La confirmación del Wi-Fi y el inicio de la proyección son pasos posteriores.

Tras una proyección correcta, deja el receptor inalámbrico activo. Al volver al
inicio de TabRuta, al recuperar Bluetooth o Wi-Fi o al regresar el móvil conocido,
la app puede retomar el enlace sin volver a elegir el teléfono. No intenta vincular
otros dispositivos. **Pausar búsqueda**, elegir USB, salir de Android Auto desde el
móvil o cerrar TabRuta pueden parar la reconexión. Toca **Sin cables** para
iniciarla otra vez. One UI puede volver a solicitar confirmación.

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
tablet pulsa **Otras conexiones → Punto de acceso del móvil → Conectar**.
TabRuta usa la puerta de enlace privada de esa Wi-Fi en el puerto 5277.
Si usas otra red de confianza, puedes introducir la IP con **Otras conexiones → Conectar
por IP del móvil → Abrir lista**. Detén el servidor cuando termines.

La tablet no puede controlar el servidor de otro dispositivo. En **Móvil → Sin cables** o **Por USB** déjalo apagado. Esas dos conexiones usan el inicio normal de Android Auto. La conexión manual comprueba la red Wi-Fi del móvil aunque la vía predeterminada sea LTE.

## Conectar al cargar

1. Con el coche parado, conecta el móvil una vez por **Sin cables** hasta ver Android Auto. En **Esta tablet**, configura **Servidor automático** o inicia el servidor a mano.
   Deja Bluetooth, Wi-Fi y los permisos inalámbricos disponibles. Si pulsas **Pausar búsqueda**,
   vuelve a activar la conexión antes de aparcar.
2. En la tablet abre **Energía → Conectar al cargar**. Viene desactivado. Usa una toma USB
   que se quede sin corriente al quitar el contacto. Una toma permanente, una batería externa
   o un concentrador con otra fuente pueden mantener encendida la tablet.
3. Para apagar la pantalla al aparcar, pulsa **Apagar la pantalla al aparcar** y acepta
   el permiso de bloqueo en Android. Puedes retirarlo en **Energía → Quitar permiso de bloqueo**.
   Sin ese permiso la pantalla se apaga según el tiempo de espera de Android.
4. Deja TabRuta abierta. Al retirar la corriente, espera tres segundos. Un corte más corto
   conserva la sesión. Al volver la corriente, la pantalla se despierta y TabRuta intenta
   recuperar el último móvil que llegó a proyectar y que sigue vinculado. Si Android pide
   el PIN, desbloquea la tablet. Si el sistema mantiene la app en segundo plano, toca el aviso.

Con **Servidor automático**, los ajustes de Android Auto pueden aparecer unos segundos al conectar o quitar la corriente. La proyección se cierra a los tres segundos. El bloqueo puede esperar hasta unos cinco segundos más para comprobar el apagado del servidor.

Al volver la corriente verás un círculo de carga sobre fondo negro. TabRuta muestra
Android Auto en cuanto recibe la primera imagen. **Toca la pantalla** para ver el
progreso en TabRuta sin interrumpir la conexión. Si el enlace falla o pasan 75 segundos,
aparece una indicación tenue para que puedas revisarlo. Al abrir la app manualmente
con la tablet en reposo, puedes entrar en los ajustes como siempre.

Se detecta la **alimentación externa** incluso con la batería llena o el límite de carga
activado. No se lee el contacto del vehículo. Al aparcar se detienen la búsqueda del móvil,
la red creada por el receptor, la proyección y el audio. Queda un servicio con aviso silencioso
que recibe eventos del sistema, sin sondeo periódico. No se apagan el Bluetooth ni el Wi-Fi
de otras apps. La duración real depende de la batería, la cobertura y las demás aplicaciones.

Puedes despertar la tablet a mano y desactivar el modo sin conectar el cable. Tras pulsar
**Salir**, reiniciar o forzar la detención, abre TabRuta otra vez. Si One UI suspende el aviso,
revisa si TabRuta está entre las aplicaciones en suspensión profunda. La tablet debe estar
encendida y con batería para detectar la corriente.

## Pantalla y sonido

En horizontal, elige **Pantalla** o **Audio y voz** en el menú lateral.
Pulsa **Calidad de imagen** o **Salida de audio** para ver sus opciones.
En una ventana estrecha encontrarás los ajustes en la barra inferior.
Los ajustes se guardan automáticamente. Si ya hay una sesión activa,
vuelve a conectar el teléfono para negociar la nueva configuración.

| Ajuste | Qué hace |
| --- | --- |
| Equilibrada | 1080p H.264 con objetivo de 60 fps. Es el perfil inicial de la Tab S8. |
| Menos consumo | 720p H.264 con objetivo de 60 fps. El móvil procesa un 56 % menos de píxeles por imagen que a 1080p. El ahorro de energía real depende del teléfono. |
| Máxima nitidez | 1440p H.265 con objetivo de 60 fps si el móvil lo admite. |
| Automática | Elige el tamaño según el panel y el decodificador disponible. |
| Compatibilidad | 720p H.264 a 30 fps sin solicitar modos especiales de baja latencia. |
| Mostrar FPS | Compara los fotogramas de vídeo recibidos en la tablet con la salida del decodificador. El símbolo — significa que faltan datos. |
| Quitar bordes negros | Detecta el marco y aplica el mismo recorte por los cuatro lados. |
| Llenar la pantalla | Usa el panel 16:10 o 5:3 y adapta los márgenes de proyección y las coordenadas táctiles. |
| Audio y voz | Música e indicaciones en la tablet, solo indicaciones o audio en el móvil. Incluye prueba local del sonido y controles de micrófono. |
| Ayuda → Diagnóstico y permisos | Comprueba capacidades, permisos y estado local de la proyección. |

La Tab S8 tiene un panel de **2560 × 1600**. La resolución transmitida la acuerdan
los dos dispositivos. Para aprovechar el panel coloca la tablet en horizontal y
maximiza TabRuta. Android 16 puede gestionar el giro en pantallas grandes. Las apps disponibles, el asistente y los mensajes dependen
del móvil y de Android Auto. El audio de las llamadas puede quedarse en el móvil
o pasar al coche si la tablet no ofrece un perfil manos libres Bluetooth compatible.
No se ha comprobado el funcionamiento de extremo a extremo con una S5e o S8 física.

### Enviar el sonido de la tablet al coche

En **Ajustes → Conexiones → Bluetooth** de la tablet, vincula el equipo de
audio del coche si admite audio multimedia (A2DP). Selecciona el coche en
**Salida multimedia** de One UI. En **Audio y voz → Salida de audio** de TabRuta, elige
**Música y navegación en la tablet** y pulsa **Probar sonido**. La lista
**Sin cables** se reserva al móvil que proyecta.

Si el coche permite conexiones separadas, puedes conservar las llamadas en el
manos libres del S24. Si el coche admite un solo dispositivo o interfiere en la
vinculación, prueba **Dejar el audio en el teléfono** y vuelve a conectar
Android Auto. En ese caso empareja el teléfono con la radio para el audio.

### Si hay saltos o el teléfono se calienta

Con un móvil, Android Auto dibuja y codifica en el teléfono. La tablet da prioridad
a su decodificador de hardware con salida directa a pantalla, gestiona los
toques, reproduce el audio y puede recibir el micrófono. En 2,4 GHz o ante una
conexión lenta, el receptor puede limitar el perfil a 720p y 30 fps.

Prueba a mover el mapa con el coche detenido y compara **Entrada** y **Salida**.
Una imagen estática puede bajar ambas cifras. Si ambas van bajas en movimiento,
prueba 720p y repite con cable para separar la carga del móvil de la red. Si
la entrada es alta y la salida baja, revisa el decodificador en **Ayuda →
Diagnóstico y permisos**. La aplicación no mide la temperatura del móvil.

## Actualizaciones

Abre [Inhouse Services Updater](https://github.com/miguelcoxcaballero/inhouse-services-updater) desde
**Actualizaciones** en el menú lateral o **Más → Actualizaciones** en ventanas pequeñas.
La app comprueba si hay novedades al volver al inicio cuando no hay proyección
ni vinculación. Puedes descargar la APK, aceptar el permiso de instalación si
Android lo solicita y confirmar el cambio. La opción **Later** pospone los avisos
automáticos 14 días. Para buscar manualmente, pulsa **Check for updates**.
Si el panel se queda en blanco en Android 10 u 11, actualiza **Android System WebView**
desde Google Play o instala la APK del enlace de GitHub Releases de esta guía.
En algunas versiones de Android 10, el actualizador puede mostrar «The update
signature could not be verified» porque el sistema no le devuelve el certificado
del archivo. En ese caso descarga la APK de [GitHub Releases](https://github.com/miguelcoxcaballero/TabRuta/releases),
comprueba su SHA-256 y ábrela desde **Mis archivos → Descargas**. Si Android
indica que las firmas son distintas, cancela la instalación y conserva la app anterior.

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

El destino habitual es **arm64-v8a**, Android 10 o superior. Para probar en un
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
python3 scripts/empaquetar.py ../entrega-1.1.9
```

El ZIP de publicación contiene un Git bundle, el instalador, las fuentes con el
motor original, las huellas SHA-256 y un asistente para GitHub CLI. Al empaquetar
se obtiene también el código de FFmpeg si falta en la caché. El asistente
está preparado para la cuenta `miguelcoxcaballero` y la versión 1.1.9.
El comando manual de GitHub Actions `adjuntar.yml` comprueba la huella de
`SHA256SUMS.txt` y la rama específica de la entrega antes de añadir los archivos
a una versión que ya existe. Solo adjunta archivos ausentes. No sustituye una APK,
no maneja el almacén de firma ni cambia los canales.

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

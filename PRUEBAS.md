# Comprobación de TabRuta 1.1.9

TabRuta es un receptor experimental. Android Auto se ejecuta en el móvil o, si es compatible, en la tablet.
La compatibilidad completa requiere una prueba con la tablet y el móvil
que vayas a utilizar. Las pruebas de software no miden el alcance de la radio,
la latencia de tu teléfono, la temperatura ni el sonido real de tu vehículo.

## Servidor de Android Auto

- Se simula un servidor que acepta TCP y no devuelve datos durante los 15 segundos de negociación. Se verifica con el transporte real que el intento queda asociado a la tablet, se cierra antes del reintento y no deja un aviso en el modo Móvil.
- En Android simulado se comprueban la autorización, el inicio, el reinicio y la parada mediante nodos de accesibilidad. Se incluyen etiquetas en alemán, español e inglés, opciones duplicadas, diálogos, otra aplicación, bloqueo y cancelación. Los controles de Google se simulan. En los recursos de Android Auto 18.1.664444 y 18.3.665024 se verificaron los nombres de «Más opciones», «Iniciar» y «Parar» en los tres idiomas.
- En un emulador x86_64 de Android 10 se instaló una compilación de prueba de la 1.1.9 sobre una versión anterior. Android reconoció la protección del servicio con «BIND_ACCESSIBILITY_SERVICE». El servicio se mantuvo desactivado. Se abrieron **Móvil** y **Esta tablet**. El emulador no tiene Android Auto.
- Con corriente simulada se comprueba que un corte de 2,7 segundos conserva la sesión. Al llegar a tres segundos se pide una única parada. Durante la siguiente hora simulada no se envían más órdenes al servidor. No se ha medido el ahorro de batería.
- Prueba en el vehículo parado. En **Esta tablet**, activa las opciones de desarrollador de Android Auto y **Servidor automático**. Concede Accesibilidad, conecta y comprueba que el menú de Google ofrece parar el servidor. Desconecta y comprueba que vuelve a ofrecer iniciarlo. Prueba también retirando la corriente durante tres segundos con **Conectar al cargar** activo.
- En **Móvil → Sin cables** y **Por USB**, el servidor de desarrollador debe poder permanecer apagado en ambos equipos.

## Interfaz, conexión y bordes en la versión 1.1.9

Pasaron 1.287 pruebas de Android y Kotlin en 95 clases, sin fallos ni omisiones, y 19 pruebas de distribución. El arranque al recibir corriente mantiene el indicador centrado y el fondo negro.

En 680 secuencias de tres fotogramas sintéticos se verificó que el recorte deja margen para el contenido y que los toques corresponden a la imagen transformada. Se usaron H.264 y H.265, con y sin los márgenes del panel 16:10. Los casos de un solo píxel pueden conservar el tamaño original.

Se revisaron los manifiestos de Android Auto 18.1.664444 y 18.3.665024. En esta última versión se incluyeron las variantes para Android 10 y Android 12 o posteriores. Google declara como privados (`android:exported="false"`) el servicio de la unidad principal y la actividad de proyección. La ruta local utiliza el [servidor documentado por Google](https://developer.android.com/training/cars/testing/dhu). Una APK instalada no demuestra que ese servidor esté activo ni que la tablet tenga los permisos necesarios.

- Se cambia el perfil desde **Pantalla → Calidad de imagen** y se comprueba que los cinco perfiles conservan la opción **Quitar bordes negros**. También se comprueban los selectores de audio y origen, el menú compacto y los accesos a las actualizaciones.
- Se simula la copia de la superficie de vídeo sobre un panel de 2560 × 1600 en las API 29 y 36, incluida la negociación automática de distintas resoluciones. Se comprueba que la imagen no se reescale a 1080p antes de medirla y que los cuatro recortes sean iguales durante y después de la animación.
- Se prueba el selector con la aplicación de Google ausente, desactivada, instalada y sin firma de confianza. En **Proyección local**, las pruebas de red usan un servidor TCP de prueba. Cubren el puerto cerrado, el arranque tardío, la entrega de la única conexión al receptor y la cancelación. Se comprueba que un puerto abierto por sí solo no se anuncie como Android Auto y que se pueda volver al móvil vinculado.
- La selección de versiones se prueba con listados desordenados, betas, otros procesadores, versiones de Android y páginas que cambian. Las pruebas opcionales leen capturas HTML y tres archivos de Android Auto fuera del repositorio mediante `TABRUTA_AA_TEST_DIR`. El producto no incluye estos archivos.
- Se usan imágenes sintéticas de 800 × 480 a 2560 × 1600, ruido leve en negro, esquinas curvas, márgenes negociados y barras de navegación. Se comprueban los toques inversos, el contorno adelantado de una flecha en la esquina superior izquierda, fondos nocturnos, la ausencia de vídeo, los resultados incompatibles y la sustitución del renderizador.
- En las API 29 y 36 se simula un mapa que aparece pasados seis segundos, una superficie aún inaccesible a los veinte segundos y un decodificador que inicialmente devuelve `ERROR_SOURCE_NO_DATA`. Se verifica que el mapa quede visible durante la búsqueda, que el zoom tenga pasos intermedios y se pause al tocar, que el ajuste sea único y que la medición termine a los 30 segundos. Las pruebas incluyen cancelar con una copia de vídeo aún pendiente.
- Para comprobar la proyección real, con el coche parado compara dos conexiones al mismo móvil con el ajuste desactivado y activado. Alterna los perfiles de 720p a 30 y 60 fps, Automática, 1080p y 1440p. Revisa los cuatro lados, las curvas de las ventanas y la flecha superior izquierda. Si el marco aparece después del mapa, comprueba que la transición se pause al tocar. Una escena incierta debe conservar su tamaño. Consulta **Ayuda → Diagnóstico y permisos → Bordes** y repite con **Conectar al cargar** y en modo nocturno.
- En una tablet con Android Auto, prueba **Conectar en esta tablet** con el servidor y la gestión automática apagados. Comprueba si aparece el diagnóstico de servidor inactivo y si **Usar mi móvil** recupera la fuente anterior. Con el servidor activo, verifica que una sesión establezca vídeo y audio dentro de TabRuta. El servidor necesita iniciarse desde la aplicación de Google.

No se ha verificado la salida del decodificador físico ni la autorización del servidor de Google en una Galaxy Tab real.

### Reproducir la prueba de vídeo comprimido

Con el proyecto Android preparado, JDK 21 y FFmpeg con libx264 y libx265, puedes ejecutar la prueba desde la raíz del proyecto en Linux o macOS.

```bash
./gradlew :app:bundleDebugClassesToRuntimeJar
clases=app/build/intermediates/runtime_app_classes_jar/debug/bundleDebugClassesToRuntimeJar/classes.jar
cache=${GRADLE_USER_HOME:-"$HOME/.gradle"}/caches/modules-2/files-2.1
stdlib=$(find "$cache/org.jetbrains.kotlin/kotlin-stdlib/2.4.20" -name 'kotlin-stdlib-2.4.20.jar' -print -quit)
java -cp "$clases:$stdlib" scripts/ProbarBordes.java
```

Primero se colocan detalles de 4 a 80 píxeles en 1.836 posiciones a lo largo de los cuatro lados, con un saliente de tres píxeles. Se exige un recorte positivo y que el zoom deje el detalle entero dentro de la pantalla. Se comprueban las tres resoluciones del vídeo sobre un panel de 2560 × 1600.

El programa genera 680 secuencias de tres fotogramas con fondos claros y oscuros, curvas, barras negras y franjas en movimiento. Son 600 casos H.264 de 800 × 480, 1280 × 720 y 1920 × 1080, y 80 H.265 de 2560 × 1440. Los codifica en 4:2:0 y pasa los píxeles decodificados al detector. Cada secuencia se comprueba tanto por la vía rápida de dos lecturas como por la detección adaptativa de tres. Incluye vídeo a 30 y 60 fps, compresión a distintos niveles y márgenes negociados. Comprueba la igualdad de los cuatro recortes y las posiciones táctiles en 2560 × 1600.

## Arranque con fondo negro en la versión 1.1.5

Se superaron las 1.148 pruebas de JUnit en 82 clases, sin omisiones, y las
19 pruebas de los scripts de distribución. La pantalla de inicio se comprobó
en las API 29, 35 y 36. En la captura de 2560 × 1600 de la API 35, todos los
píxeles fuera del indicador central de 70 × 70 eran negros y opacos.

Las pruebas con Robolectric usan la pantalla principal de TabRuta y simulan la
alimentación y la entrega de vídeo. En la ventana de proyección se simula el
aviso del primer fotograma. El ensayo con un móvil real queda pendiente.

| Momento | Qué se comprueba |
| --- | --- |
| Regresa la corriente | El fondo negro ocupa la ventana completa con un solo indicador. El menú de Energía queda cubierto y se aplazan los avisos automáticos de actualización. |
| Un toque antes del vídeo | Se ve «Conectando…» sin crear otro servicio ni cambiar el móvil seleccionado. La superficie de vídeo permanece disponible. |
| Llega la primera imagen | La pantalla de espera desaparece. Si un dedo ya tocaba la pantalla, levantarlo no envía el toque al mapa. Los toques siguientes se entregan a la proyección. |
| El teléfono tarda | A los 75 segundos aparece una indicación tenue. El receptor sigue activo y una imagen posterior puede sustituir el aviso. |
| Falta corriente | El aviso refleja tres segundos. A los 2.999 ms la tablet conserva la sesión. A los 3.000 ms pasa a reposo aunque Android haya repetido el aviso de desconexión. |
| Otro arranque | Un corte inferior a tres segundos mantiene la sesión. Tras aparcar y volver, una imagen atrasada de la sesión anterior no puede quitar el nuevo indicador. |

Para comprobarlo con el coche parado, completa una conexión inalámbrica,
activa **Energía → Conectar al cargar** y deja TabRuta abierta. Quita la corriente
durante más de tres segundos. Vuelve a conectarla y espera sin tocar la pantalla.
Repite el ciclo y esta vez toca el fondo negro mientras se conecta. En ambos
casos debe aparecer Android Auto al llegar la imagen. Comprueba el desbloqueo
si Android pide el PIN.

## Conectar al cargar (Charge to Connect en la versión 1.1.4)

### Comprobaciones en Android 10

En un emulador de tablet con Android 10 se instaló la compilación de pruebas
x86_64 sobre la de 1.1.3. Se cambiaron las entradas de alimentación de Android
con `dumpsys battery`. El emulador carece de un móvil con el que proyectar.

| Ensayo | Resultado |
| --- | --- |
| Inicio | El interruptor apareció apagado. Tras activarlo, TabRuta reconoció la alimentación externa al 100 % de batería. |
| Permiso opcional | El diálogo del sistema ofreció únicamente bloquear la pantalla. Se comprobó la política `force-lock` con `dumpsys device_policy`. |
| Quitar la corriente | Tras el margen de 5 segundos, Android informó de pantalla apagada y suspensión por bloqueo. Se destruyó `AapService`, sin bloqueo de CPU de TabRuta. Quedó activo `ChargeService`. |
| Devolver la corriente | Sin pulsar botones, la pantalla se encendió, TabRuta volvió al primer plano y Android creó otra instancia del receptor. |
| Corte de un segundo | Al volver la corriente se conservó la misma instancia del receptor. Se comprobó de nuevo al terminar el margen de cierre. |
| Desactivación | Tras retirar el permiso en Energía desapareció la política de bloqueo. Al apagar el interruptor se detuvo el servicio de alimentación y siguió disponible el receptor habitual. |

Las pruebas con Robolectric simulan una batería llena, el límite de carga,
la espera del PIN, una orden USB tardía y la recuperación del móvil elegido.
También se comprobó que la app no abre una conexión durante el reposo,
que permite entrar en Energía al encender la pantalla a mano y que se puede
cancelar el apagado durante el margen de cinco segundos. Una prueba adicional
del servicio interrumpe una conexión en curso y comprueba que la orden de cierre
se envíe una sola vez, que se conserve la pantalla de inicio y que una llamada
tardía del micrófono no vuelva a activar la captura.

Se superaron las 19 comprobaciones de los scripts de distribución y las
pruebas de la guía web en Chromium con nueve anchos de ventana, de 320 a
1920 píxeles. La guía también se comprobó con JavaScript desactivado.

## Pruebas de la versión 1.1.5 que requieren la tablet y el coche

Con el vehículo parado, comprueba el modo en **Energía**. La tablet debe estar encendida.
Si usas una fuente USB con varias salidas, verifica que la alimentación llegue al mismo
puerto que vas a usar en el coche.

| Prueba en el vehículo | Qué observar |
| --- | --- |
| Actualizar desde 1.1.4 | Se conservan el interruptor, el móvil y la configuración de pantalla. El margen pasa a tres segundos. |
| Actualizar desde 1.1.3 | El modo sigue apagado hasta que lo actives. El móvil y los ajustes anteriores se conservan. |
| Preparar la conexión | Completa **Sin cables** hasta ver el mapa. Activa el modo y deja TabRuta abierta. |
| Corte de dos segundos | Al volver la corriente se cancela el cierre. La proyección continúa. |
| Corte de más de tres segundos | Se cierran la sesión, la reproducción y la búsqueda. Con permiso de bloqueo se apaga la pantalla. Sin él se aplica el tiempo de espera del sistema. |
| Abrir sin cargador | Tras despertar la pantalla a mano, **Esperando corriente** permite llegar a Energía y desactivar el modo. No se repite el bloqueo. |
| Arrancar con la batería llena o limitada | Se enciende la pantalla. Si Android exige el PIN, desbloquea. Se intenta recuperar solo el teléfono elegido que ya proyectó y sigue vinculado. |
| Repetir con Bluetooth apagado | La tablet no debe seleccionar otro dispositivo. Vuelve a activar Bluetooth en la pantalla Conexión. |
| Desactivar durante el margen | El cierre pendiente se cancela. Para retirar el permiso de Android pulsa **Quitar permiso de bloqueo**. |
| Comprobar autonomía | Anota la batería al aparcar y después de 12 o 24 horas, con las mismas condiciones de cobertura y temperatura. Revisa el consumo por aplicación en Ajustes de Samsung. |

Si al quitar el contacto la tablet indica **Corriente conectada**, desconecta el USB
directamente de la tablet. Si así entra en reposo, revisa la toma, el cargador o la
alimentación auxiliar del adaptador. Algunos vehículos cortan la salida con retardo.

## Pruebas anteriores · TabRuta 1.1.3

### Android 10 en la Galaxy Tab S5e

La APK 1.1.2 exigía Android 11 (API 30). La 1.1.3 admite Android 10 (API 29)
y conserva el identificador de aplicación y la firma de las versiones anteriores.
Si aparece un error al analizar el paquete en una S5e con Android 10, abre
`TabRuta-1.1.9.apk` desde [GitHub Releases](https://github.com/miguelcoxcaballero/TabRuta/releases/tag/v1.1.9).
Falta validar la conexión inalámbrica, el sonido y la proyección en una S5e física.

| Comprobación | Resultado |
| --- | --- |
| Aplicación y motor | 1.075 pruebas de JUnit superadas en 79 clases, sin omisiones. Incluyen el inicio, la lista de móviles, los permisos, la pantalla, la red local y la comprobación de actualizaciones en Android 10 simulado. |
| Lector de paquetes de Android 10 | En el emulador, `PackageManager.getPackageArchiveInfo` rechazó la APK 1.1.2 descargada de GitHub. Sus 22.480.200 bytes y su SHA-256 coincidían con el catálogo publicado. El mismo lector aceptó la APK de distribución 1.1.3 (22.513.268 bytes), identificó la API mínima 29, la versión 5 y el certificado esperado. |
| Instalación en Android 10 | Se instaló y se abrió la compilación de depuración x86_64 de TabRuta 1.1.3 en un emulador con Android 10. Se comprobó que Conexión, Pantalla, Ayuda y Diagnóstico local se abren a 1024 × 640 y mantienen el servicio de conexión en primer plano. Se guardó la selección de 720p y se comprobó que «Sin cables» abre la solicitud de ubicación de Android 10. La APK de distribución es ARM64 y requiere una tablet de esa arquitectura. |
| APK de distribución | Se verificó la firma con `apksigner` tanto para API 29 como para todas las versiones declaradas. Los 764 símbolos externos requeridos por las 10 bibliotecas ARM64 se encontraron en la APK o en las bibliotecas del NDK para Android 10. Se comprobó la alineación para páginas de 16 KB. |
| Red local y micrófono | 13 pruebas específicas superadas. Se comprueba que la reserva de red de Android 10 usa `WifiConfiguration` y se libera al cerrar. El servicio de audio respeta el permiso y el ajuste de voz sin solicitar un tipo de servicio introducido en Android 11. |
| Comprobaciones automáticas | En el primer ensayo en frío, la carga de WebView retrasó el servicio de conexión hasta que Android cerró la aplicación. Tras la corrección, el servicio se inició antes de WebView y se mantuvo activo durante la navegación. Se prueba que el actualizador cede el turno al servicio, cancela las esperas al vincular y sigue disponible si el servicio no arranca. |
| Empaquetado y publicación simulada | 13 pruebas de Python superadas en un repositorio local. |
| Página de descarga | Se comprobaron nueve anchos en Chromium y el acceso a la guía sin JavaScript. |

En la imagen AOSP de Android 10 probada, `getPackageArchiveInfo` con solo
`GET_SIGNING_CERTIFICATES` devuelve el paquete pero deja `signingInfo` vacío.
Al solicitar también `GET_SIGNATURES`, el lector devuelve un certificado con la
misma huella que `apksigner`. Este comportamiento puede impedir la verificación
de una descarga en el actualizador integrado. La instalación manual desde
GitHub Releases usa el instalador del sistema y su comprobación de firma.

El emulador usa WebView 74. Esta versión no puede ejecutar el JavaScript del
panel de actualizaciones. Si el panel queda vacío, actualiza **Android System
WebView** desde Google Play o usa la página de la versión en GitHub. Este
componente se carga después del servicio de conexión en el arranque comprobado.

## Resultados anteriores de la versión 1.1.2

| Comprobación | Resultado |
| --- | --- |
| Aplicación y motor de proyección | 1.064 pruebas de JUnit superadas en 78 clases. Cubren la recuperación del enlace, los tiempos de cada fase, la vinculación y los controles de «Sin cables». |
| Ensayo adicional de la red | Se ejecutaron aparte 408 pruebas del motor sobre el protocolo y las decisiones de red, más 9 de punto de acceso en Android 11 y 16 simulados. Las pruebas usan dobles de radio, una configuración de punto de acceso de Android 11 o posterior y un registro de Android simulado en la JVM. |
| APK de distribución | Firma v3 comprobada con `apksigner`. Las 10 bibliotecas ARM64 y el paquete superaron las comprobaciones de alineación para páginas de 16 KB. |
| Emulador de Android 15, versión anterior | En la versión 1.1.0 se actualizó la 1.0.0 de depuración x86_64. Se verificaron el inicio, el diálogo de ubicación, la búsqueda de teléfonos y el acceso a Ayuda a 1280 × 800. |
| Inhouse Services Updater | El verificador confirmó los 26 archivos de la revisión fijada. Pasaron 28 pruebas de JavaScript y 39 de Python del repositorio original. Se probó la interfaz extraída de la APK en Chromium con catálogos y puente nativo simulados. |
| WebView de emuladores | En Android 11 con WebView 83 y TabRuta 1.1.1, el panel quedó en blanco porque el navegador carece de `replaceChildren`. En Android 15 con 1.1.0 se detuvo el proceso de renderizado. Actualiza Android System WebView o instala la APK del [release de GitHub](https://github.com/miguelcoxcaballero/TabRuta/releases/tag/v1.1.9) sin desinstalar la anterior. |
| Empaquetado y publicación simulada | 13 pruebas superadas con Python y Git local. |
| Interfaz web | 9 anchos de pantalla probados en Chromium, con navegación por teclado y comprobaciones en modo oscuro. |
| Galaxy Tab S8 y teléfono | Falta comprobar la proyección, el sonido y las llamadas con ambos dispositivos físicos. |

La huella SHA-256 del certificado de firma de esta distribución es
`19aac51b3b992573761fdc23425c42b1f02cd47834535aaeebee6686ddbf7de2`.
Puedes consultarla con `apksigner verify --print-certs TabRuta-1.1.9.apk`.
La huella del archivo, que cambia con cada compilación, figura en la web
de descarga y en `SHA256SUMS.txt`.

## Qué se comprueba por software

- Las [capturas de inicio](docs/assets/inicio.webp), [ejemplo de móviles](docs/assets/moviles.webp), [solo llamadas](docs/assets/llamadas.webp), [espera de Wi-Fi](docs/assets/enlace.webp), [pantalla](docs/assets/pantalla.webp), [audio](docs/assets/audio.webp), [ayuda](docs/assets/ayuda.webp) y [tema oscuro](docs/assets/noche.webp) se generan con las vistas Android del proyecto en una ventana simulada de 2560 × 1600 px. La ilustración de los dos dispositivos es un recurso vectorial local.
- Robolectric comprueba el inicio y los permisos en Android 10, 11, 15 y 16. Se prueban la vuelta desde los ajustes, los permisos opcionales, los controles de calidad y audio, la licencia sin conexión y una ventana estrecha de 320 dp. En Android 10 y 11 la prueba reproduce la concesión del permiso de firma propio que AndroidX requiere para registrar un receptor privado.
- El modo a pantalla completa calcula los márgenes del vídeo y la relación de aspecto. Las pruebas comprueban 748 puntos táctiles, incluidas las esquinas, en cuatro formatos de vídeo. También se ensaya la rotación.
- Los perfiles solicitan vídeo H.265 o H.264. La selección automática considera la capacidad del decodificador y el tamaño de la ventana.
- El receptor distingue música, indicaciones, sonido del sistema y micrófono. Las pruebas cubren el anuncio de canales, las colas de reproducción, el foco de audio y los permisos.
- Se comprueban la selección de dispositivos USB, los permisos, el cambio de modo del teléfono, la detección Bluetooth y las decisiones de Wi-Fi Direct.
- La web se prueba en Chromium con anchos de 320, 390, 480, 768, 821, 1024, 1280, 1440 y 1920 píxeles. La guía mantiene las dos formas de conexión cuando JavaScript está deshabilitado.
- El selector filtra auriculares, altavoces y accesorios. Se prueban direcciones ocultas, redes duplicadas, grupos antiguos y mensajes con el identificador de otra red. El Galaxy de la captura es un dispositivo simulado.
- Las pruebas de reconexión simulan un móvil que solo acepta llamadas, una respuesta tardía de Android Auto, una espera larga del Wi-Fi, un canal de escucha cerrado, una conexión USB activa y el fin de los reintentos. También comprueban que una ronda completa sin respuesta no inicia una segunda ronda de dos minutos.
- Una prueba con el adaptador simulado de Android 16 verifica la pérdida del vínculo, el rechazo de otro teléfono y la reanudación tras confirmar el emparejamiento del móvil elegido.
- El contador se prueba con 10, 30 y 60 imágenes por segundo y con una entrada de 60 frente a una salida de 10. Entrada mide imágenes recibidas y Salida usa las notificaciones de salida de MediaCodec o del decodificador de reserva. No mide la frecuencia de refresco del panel.
- Las pruebas de publicación utilizan un repositorio Git local y respuestas simuladas de GitHub. Comprueban el destino, la conservación del historial, los archivos y el origen de Pages. La prueba local de publicación no accede a tu cuenta.

## Cómo repetir las comprobaciones

Instala las herramientas indicadas en el [README](README.md) y añade los
ejecutables de Android Build Tools al PATH. Desde la raíz del proyecto ejecuta

```sh
./gradlew :app:testDebugUnitTest :app:assembleRelease
python3 -m unittest discover -s scripts -b
python3 scripts/comprobar_apk.py app/build/outputs/apk/release/app-release.apk
```

El tercer comando requiere una APK firmada. Comprueba el identificador de
paquete, la versión, el lanzador, los permisos, avisos de licencia, la firma general y para API 29,
la arquitectura ARM64, la integridad del ZIP y la alineación de los segmentos
ELF para páginas de 16 KB. El verificador de distribución exige el mismo certificado que la versión
1.0.0. Una compilación local con otra firma se puede probar por separado.

Los resultados de JUnit aparecen en
`app/build/reports/tests/testDebugUnitTest/index.html`. La prueba de interfaz
también genera las capturas del panel, los ajustes, la ayuda y el tema oscuro en
`app/build/reports/preview/`.

### Guía web

La web estática se puede servir directamente desde `docs`. La prueba opcional
usa Node.js, Playwright y Chromium. No necesita tokens ni consulta el repositorio
de GitHub. Verifica los enlaces locales, las imágenes, la interacción con teclado,
el portapapeles y el diseño adaptable.

```sh
npm install --no-save --no-package-lock playwright@1.62.1
npx playwright install chromium
node scripts/probar_web.cjs
```

Si Chromium está instalado en el equipo, puedes omitir la descarga y establecer
`CHROME_BIN` con la ruta del ejecutable.

## Comprobación en la tablet y el móvil

Haz estas pruebas con el vehículo estacionado. Deja el móvil desbloqueado durante
la configuración. Empieza con el perfil de **1080p** y un volumen moderado.

| Prueba | Resultado esperado y qué revisar |
| --- | --- |
| 1. Instalación limpia | Se abre la pantalla de TabRuta. Elige **Ayuda → Diagnóstico y permisos** para comprobar el tamaño de la ventana y las capacidades del dispositivo. |
| 2. Sonido local | En **Audio y voz**, selecciona **Música y navegación en la tablet** y pulsa **Probar sonido**. Debes oír un tono breve por la salida multimedia elegida en Android. |
| 3. USB-C | Pulsa **Por USB**. Conecta un cable de datos con la tablet como host. Autoriza el acceso en Android y la proyección en el teléfono. |
| 4. Vídeo y toques | Comprueba los controles en las cuatro esquinas, arrastra el mapa y cambia de app. Los toques deben corresponder al contenido en pantalla. El tamaño del vídeo puede diferir del panel. |
| 5. Navegación con música | Reproduce una canción desde una aplicación que tengas instalada en el móvil. Comprueba que una indicación de navegación se escucha y que la música se recupera. |
| 6. Voz | Activa el micrófono, permite su uso y vuelve a conectar. Pulsa el asistente de Android Auto y pide una dirección. Repite con el micrófono desactivado y comprueba que la navegación sigue disponible. |
| 7. Reconexión | Desconecta el cable, espera a que vuelva el inicio y repite tres veces. Si el móvil ofrece guardar la tablet como dispositivo conocido, comprueba la reconexión. |
| 8. Wi-Fi Direct | Con el cable desconectado, activa Wi-Fi y Bluetooth en ambos equipos. Usa **Sin cables**, vincula el teléfono y confirma el código en las dos pantallas. Acepta los avisos de Android Auto en el móvil. Repite las pruebas de vídeo, audio y voz. |
| 9. Llamadas | Haz una llamada de prueba con consentimiento y comprueba qué equipo recibe la voz. Depende de Bluetooth HFP. El audio puede permanecer en el móvil o pasar al manos libres del coche. |
| 10. Cierre | Detén la sesión, pulsa **Pausar búsqueda** si aparece y elige **Salir** en la barra lateral. En ventanas estrechas usa el icono de encendido. Comprueba que el audio y el uso de micrófono se detienen. |
| 11. Fluidez | Activa **Mostrar FPS**, vuelve a conectar y mueve el mapa. Compara Entrada y Salida durante un minuto a 1080p y a 720p. Prueba USB y Wi-Fi. Anota si el teléfono se calienta. |
| 12. Dirección de red oculta | Con ubicación activa, deja que la tablet pruebe ambas redes. Si ofrece ayuda desde el móvil, abre la misma versión allí y selecciona la tablet vinculada. Cancela y comprueba que la espera termina. |
| 13. Actualizaciones | Entra en **Actualizaciones**. El canal B se elige inicialmente y solo incluye versiones revisadas. Si quieres las de desarrollo, selecciona **Version A**, lee el aviso, pulsa **I understand** y desliza. El cambio de canal no instala nada sin permiso. |
| 14. Solo llamadas | Con ambos equipos vinculados, pulsa el móvil una vez. Mantén el Wi-Fi activo. Comprueba que se esperan por separado la respuesta de Android Auto y la conexión Wi-Fi sin ofrecer un reintento durante la negociación. Consulta los tiempos de **Último enlace** en **Ayuda → Diagnóstico y permisos**. |
| 15. Volver a conectar | Después de proyectar, con el receptor activo, desconecta el móvil y vuelve a acercarlo. Desbloquea la tablet y abre TabRuta. Comprueba que intenta contactar con el último móvil que proyectó. Pulsa **Pausar búsqueda** y verifica que ya no reintenta. |
| 16. Vínculo ausente | Si Android confirma que el móvil perdió la vinculación durante el intento, debe aparecer **Vincular de nuevo**. Si ambas partes discrepan, revisa la vinculación con **Abrir Bluetooth**. |

### Cómo leer el último enlace

En **Ayuda → Diagnóstico y permisos**, desplázate hasta **Último enlace**.
Las cifras indican segundos desde el comienzo de un mismo intento. Por ejemplo,
si ves «Red enviada · 8,0 s» y «Proyección · 13,0 s», transcurrieron cinco
segundos entre los dos pasos. Una fase breve puede no aparecer.

| Último paso observado | Qué indica |
| --- | --- |
| Red preparada o Bluetooth | La tablet aún espera que Android Auto abra su propio canal. El manos libres puede estar activo. |
| Android Auto | Se abrió el canal de Android Auto. Falta confirmar que se enviaron los datos de la red. |
| Red enviada | La tablet envió los datos. El teléfono todavía puede estar buscando la red o esperando una dirección IP. |
| Wi-Fi confirmado o Inicio de sesión | Hay señales de conexión de red y queda por iniciar la proyección. |
| Proyección | Se inició el transporte de Android Auto. El tiempo hasta que se ve el mapa también depende de la app del móvil. |

Si quieres comparar dos intentos, mira el tiempo antes de iniciar el siguiente.
El resumen se reemplaza al comenzar otro intento y se pierde al cerrar el proceso.

## Si algo falla

- **Carga pero no detecta el móvil.** Prueba un cable de datos corto, elige el control USB desde la tablet y comprueba los avisos de ambos equipos. Un adaptador OTG en la tablet puede ayudar con el reparto de roles.
- **Vídeo negro o entrecortado.** En **Pantalla** cambia a **1080p** y vuelve a conectar. Si persiste, prueba **Compatibilidad** a 720p y 30 fps. Para evitar recortes, desactiva **Llenar la pantalla**.
- **Barras o tamaño incorrecto.** Maximiza la aplicación, sal de la pantalla dividida o de la ventana de DeX, gira la tablet y vuelve a conectar. En Android 16 el sistema puede controlar la orientación de la tablet.
- **El móvil no aparece.** Comprueba la compatibilidad con Android Auto inalámbrico, el emparejamiento Bluetooth y los permisos. Activa la ubicación y deja los ajustes de Bluetooth abiertos en el móvil. Si el enlace directo no funciona, prueba USB o la [conexión por IP](README.md#si-la-tablet-oculta-la-dirección-wi-fi).
- **El tono se oye pero Android Auto guarda silencio.** Selecciona la salida de la tablet y vuelve a conectar el teléfono. Comprueba el volumen multimedia del teléfono, de la tablet y del dispositivo Bluetooth seleccionado.
- **El asistente no recibe voz.** Revisa el permiso del micrófono y el interruptor de privacidad de Android. En algunos móviles antiguos, desactivar el micrófono de la tablet también afecta al inicio de la proyección.

Para comunicar un fallo basta con indicar versiones de Android y de Android Auto,
modelo de los dos equipos, tipo de enlace, perfil de imagen y el último paso
que funcionó. Omite direcciones, nombres Bluetooth, matrículas, contactos y rutas.

# Privacidad y permisos

TabRuta recibe una proyección local. Al conectar un teléfono, el móvil ejecuta Android Auto.
La tablet muestra los datos que el teléfono transmite, incluidas las notificaciones
que tengas habilitadas. Conecta solo tu propio móvil y usa una red privada.

| Recurso | Uso |
| --- | --- |
| USB | Android pide autorizar el dispositivo para intercambiar vídeo, sonido y controles. |
| Bluetooth y dispositivos cercanos | Vinculación y detección del móvil para iniciar el modo inalámbrico. |
| Wi-Fi, red e Internet | Wi-Fi Direct, punto de acceso local y conexión TCP con el servidor del móvil o de la propia tablet. Consulta de actualizaciones en GitHub. |
| Ubicación | Android puede exigir la ubicación activa y el acceso preciso para identificar la red local desde Android 11. La ayuda de vinculación no pide coordenadas GPS. Para navegar se usa por defecto la posición del móvil. |
| Micrófono | Audio en directo cuando Android Auto solicita entrada de voz. Se puede desactivar en Audio y voz. |
| Notificaciones y servicio en primer plano | Mantienen la conexión visible y permiten controlar la sesión y la reproducción. |
| Audio y pantalla activa | Reproducción multimedia, gestión de foco de audio y pantalla encendida durante la proyección. |
| Alimentación externa | Conectar al cargar es opcional. Escucha los cambios de corriente con un aviso silencioso. Enciende la pantalla al recibir corriente y mantiene la CPU activa brevemente durante el cierre. |
| Administrador del dispositivo | Android ofrece este permiso solo si pulsas Apagar la pantalla al aparcar. La única política declarada es el bloqueo de pantalla. Puedes quitarla en Energía antes de desinstalar. |
| Accesibilidad | Opcional en **Esta tablet → Servidor automático**. Permite leer controles de pantalla y pulsar botones para gestionar el servidor de Android Auto. |
| Instalación de aplicaciones | El instalador de Android pide confirmación al actualizar TabRuta o importar Android Auto. Puedes retirar el permiso de instalar aplicaciones desconocidas en Ajustes. |

En **Proyección local** el receptor se conecta a Android Auto en la propia tablet
por `127.0.0.1:5277` o `[::1]:5277`. Las aplicaciones de Google y sus permisos son independientes
de TabRuta. Usa una red de confianza. Si lo gestionas a mano, detén el servidor
en los ajustes de Android Auto al terminar.

**Servidor automático** está desactivado inicialmente. Requiere tu aceptación
en TabRuta y el permiso de Accesibilidad en Android. Durante una orden breve,
TabRuta solicita eventos de ventana y contenido solo de Android Auto y busca
los botones del menú para iniciar, reiniciar una vez o parar el servidor en
la propia tablet. La gestión incluye un servidor ya encendido y, si activas
**Conectar al cargar**, los cambios de corriente. Necesita la tablet desbloqueada.
No pide capturas de pantalla, gestos ni teclas. No conserva ni envía los textos
de la pantalla. Guarda tu elección y si queda un apagado pendiente. Para retirar
el acceso pulsa **Servidor automático** o desactiva **TabRuta · Servidor de Android Auto**
en Accesibilidad. La conexión normal con un móvil no necesita este acceso.

Al pulsar **Descargar última versión**, TabRuta consulta por HTTPS el listado de
Android Auto y las fichas de APKMirror. Este servicio recibe la dirección IP de
la conexión y la solicitud. La versión de Android y la densidad se comparan
localmente. La ficha elegida se abre en el navegador. Google Play también se abre
solo a petición del usuario. Si eliges importar el paquete, el
selector de Android concede acceso al archivo que elijas. TabRuta comprueba
localmente el identificador y la firma de Google, envía las partes necesarias al instalador del
sistema y elimina sus copias temporales. Conservas el original en Descargas.
La aplicación no sube el archivo ni necesita permiso de gestión de todos los archivos.

Si activas **Quitar bordes negros**, TabRuta toma muestras de la
superficie de vídeo a intervalos durante los primeros 30 segundos como máximo.
Analiza los bordes en memoria y se detiene en cuanto confirma el marco.
Descarta las imágenes tras la medición. No las guarda en disco ni las transmite.
El diagnóstico muestra las dimensiones detectadas o el motivo por el que no se
ajustó la imagen.

La búsqueda de teléfonos se inicia desde Conexión al elegir Sin cables u Otras conexiones → Elegir otro móvil.
Con el receptor inalámbrico activo, la app recuerda el teléfono que ya llegó
a proyectar y la red que funcionó. Al volver a la app, recuperar las radios o recibir corriente con Conectar al cargar activo,
comprueba que ese teléfono sigue vinculado. El aviso de que hay una conexión
Bluetooth por sí solo no autoriza a un dispositivo nuevo. Usa Pausar búsqueda
para interrumpir la espera de la tablet.
La ayuda opcional del móvil usa el canal Bluetooth vinculado para comprobar
el nombre de la red de TabRuta y devolver su dirección Wi-Fi. El asistente
descarta resultados ajenos y no comparte listas de redes, posiciones ni la clave
Wi-Fi. La conexión normal de Android Auto intercambia los datos de acceso
necesarios con el teléfono seleccionado.

Inhouse Services Updater pide a GitHub el catálogo del canal elegido. La
descarga de la APK se inicia a petición del usuario. GitHub y su servicio
de distribución pueden recibir la dirección IP y las cabeceras habituales
de red. El canal, las preferencias y los aplazamientos se guardan en la app.
El contador de vídeo es local y no transmite mediciones al exterior.

**Último enlace** muestra el tiempo transcurrido hasta cada fase, el tipo de
red, su frecuencia cuando está disponible y los cambios de red. Este resumen
se conserva solo en la memoria del proceso. No incluye nombres de dispositivos,
direcciones Bluetooth ni nombres o claves de redes.

La aplicación conserva preferencias y datos de emparejamiento en el almacenamiento
privado de Android. Entre ellos puede haber identificadores Bluetooth, redes locales
y parámetros de Wi-Fi Direct. Los registros técnicos podrían contener nombres de
dispositivos o direcciones. Revísalos antes de compartirlos. Para eliminar el estado
local, borra los datos de TabRuta desde Ajustes o desinstálala y, si quieres, desvincula
también el dispositivo en Bluetooth y en Android Auto.

Las funciones del teléfono, como mapas, mensajería y reconocimiento de voz, están
sujetas a las políticas de los servicios que utilices. Al abrir la guía o descargar
la APK, el proveedor de alojamiento recibe la solicitud de tu navegador. La página
utiliza tipografía local y carece de analítica propia.

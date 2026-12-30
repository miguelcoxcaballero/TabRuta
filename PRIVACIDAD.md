# Privacidad y permisos

TabRuta recibe una proyección local. El móvil sigue ejecutando Android Auto.
La tablet muestra los datos que el teléfono transmite, incluidas las notificaciones
que tengas habilitadas. Conecta solo tu propio móvil y usa una red privada.

| Recurso | Uso |
| --- | --- |
| USB | Android pide autorizar el dispositivo para intercambiar vídeo, sonido y controles. |
| Bluetooth y dispositivos cercanos | Vinculación y detección del móvil para iniciar el modo inalámbrico. |
| Wi-Fi, red e Internet | Wi-Fi Direct, punto de acceso local y conexión TCP con el servidor del móvil. Consulta de actualizaciones en GitHub. |
| Ubicación | Android puede exigir la ubicación activa y el acceso preciso para identificar la red local desde Android 11. La ayuda de vinculación no pide coordenadas GPS. Para navegar se usa por defecto la posición del móvil. |
| Micrófono | Audio en directo hacia el móvil cuando solicita entrada de voz. Se puede desactivar en Audio y voz. |
| Notificaciones y servicio en primer plano | Mantienen la conexión visible y permiten controlar la sesión y la reproducción. |
| Audio y pantalla activa | Reproducción multimedia, gestión de foco de audio y pantalla encendida durante la proyección. |
| Alimentación externa | Charge to Connect es opcional. Escucha los cambios de corriente con un aviso silencioso. Enciende la pantalla al recibir corriente y mantiene la CPU activa brevemente durante el cierre. |
| Administrador del dispositivo | Android ofrece este permiso solo si pulsas Apagar la pantalla al aparcar. La única política declarada es el bloqueo de pantalla. Puedes quitarla en Energía antes de desinstalar. |
| Instalación de aplicaciones | El instalador de Android confirma la actualización elegida. Puedes retirar el permiso de instalar aplicaciones desconocidas en Ajustes. |

La búsqueda de teléfonos solo se inicia desde la pantalla de conexión.
Con el receptor inalámbrico activo, la app recuerda el teléfono que ya llegó
a proyectar y la red que funcionó. Al volver a la app, recuperar las radios o recibir corriente con Charge to Connect activo,
comprueba que ese teléfono sigue vinculado. El aviso de que hay una conexión
Bluetooth por sí solo no autoriza a un dispositivo nuevo. Usa Pausar Wi-Fi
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

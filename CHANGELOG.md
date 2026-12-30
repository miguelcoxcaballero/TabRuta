# TabRuta 1.1.9

- En **Conexión → Esta tablet**, **Servidor automático** usa el menú de Android Auto para iniciar y parar el servidor al proyectar. Es opcional y requiere Accesibilidad y la tablet desbloqueada.
- Si el servidor acepta la conexión y no envía datos, TabRuta cierra ese intento y vuelve a conectar una vez. El control automático también puede reiniciar el servidor local.
- El diagnóstico distingue la tablet del móvil. En la conexión por IP se comprueba la red Wi-Fi del móvil aunque la ruta predeterminada sea LTE.
- **Conectar al cargar** conserva los tres segundos de espera. Con el control automático, el bloqueo de pantalla espera brevemente a que Android Auto pare el servidor.

# TabRuta 1.1.8

- En Conexión puedes elegir Móvil o Esta tablet. Sin cables y Por USB quedan a mano. Otras conexiones reúne el cambio de móvil, el punto de acceso y la dirección IP.
- Pantalla y Audio y voz muestran el ajuste elegido. Pulsa Calidad de imagen o Salida de audio para ver todas las opciones. Actualizaciones tiene acceso directo en el menú lateral y aparece en Más en ventanas pequeñas.
- Pantalla → Quitar bordes negros mide el vídeo a la resolución recibida del móvil, también en Automática. Comprueba los cuatro lados y las esquinas, reserva margen para la flecha de volver y aplica un recorte igual por lado en píxeles de pantalla.
- Si la imagen es oscura o una barra cambia de tamaño, se repite la medición antes de ampliar. El diagnóstico muestra el margen por lado o la última lectura de los cuatro bordes.
- Energía → Conectar al cargar conserva la configuración anterior y los tres segundos de espera al quitar la corriente.

# TabRuta 1.1.7

- Si activas el ajuste de bordes en Pantalla, TabRuta busca el marco durante los primeros 30 segundos de vídeo. Si aparece tarde, aplica un solo zoom gradual que se pausa mientras tocas la pantalla.
- En Ayuda puedes consultar cuántos píxeles se han ajustado o por qué se ha conservado la imagen original.
- En Ejecución, Proyección local comprueba si Android Auto responde en esta tablet. Si el servidor de Google está apagado, ya no se pide aceptar un aviso que no ha aparecido. Puedes volver al móvil vinculado desde la misma pantalla.
- La proyección local sigue necesitando el servidor de Android Auto instalado y activo en la tablet. TabRuta no puede encenderlo por su cuenta.

# TabRuta 1.1.6

- En Ejecución, elige otro móvil o intenta usar la app de Android Auto instalada en la tablet.
- Descargar última versión busca en APKMirror la edición estable de Android Auto para ARM64 que mejor se ajusta a la tablet. Importar paquete comprueba la identidad y la firma de Google antes de solicitar la instalación.
- En Pantalla puedes activar Remove Android Auto’s black borders. El ajuste se calcula mientras carga el vídeo. Respeta las esquinas curvas y corrige la posición de los toques.
- El modo local experimental usa el servidor de la unidad principal de Android Auto. Requiere activarlo en la tablet. Algunas versiones de Android exigen permisos de sistema.
- Charge to Connect respeta el modo elegido y conserva el móvil vinculado al cambiar de modo.

# TabRuta 1.1.5

- Al quitar la corriente, el apagado automático pasa de 5 a 3 segundos. Si vuelve antes, se conserva la conexión.
- Con Charge to Connect, al volver la corriente solo verás un indicador sobre fondo negro hasta que aparezca Android Auto.
- Toca la pantalla para ver el progreso en TabRuta. La conexión sigue en marcha.
- Si el móvil tarda demasiado o falla el enlace, un aviso discreto permite revisar la conexión.

# TabRuta 1.1.4

- Añade Energía → Charge to Connect. Empieza desactivado y se configura en la tablet.
- Al recibir corriente, enciende la pantalla e intenta retomar el último móvil que ya proyectó por Wi-Fi. Respeta el bloqueo de Android.
- Tras cinco segundos sin corriente cierra la proyección, el audio y el receptor. Conserva el móvil y la ruta que funcionaron.
- Permite apagar la pantalla al aparcar con el permiso opcional de bloqueo. Sin él se aplica el tiempo de espera del sistema.

# TabRuta 1.1.3

- Permite instalar TabRuta en tablets ARM64 con Android 10, incluidas las Galaxy Tab S5e Wi-Fi y LTE.
- En Android 10 usa el nombre Bluetooth del móvil, mide la ventana desde la vista y deja que Android gestione la frecuencia de la pantalla.
- Adapta el servicio de micrófono a Android 10 y respeta tanto el permiso de grabación como el ajuste de voz.
- Da prioridad al servicio de conexión antes de abrir la comprobación automática de actualizaciones durante el arranque.
- Conserva el perfil inicial de 720p a 60 fps de la S5e y los ajustes de instalaciones anteriores.

# TabRuta 1.1.2

- Abre el servicio Bluetooth de Android Auto antes del de manos libres y espera a tenerlo disponible para contactar con el teléfono.
- Conserva la red durante el enlace y adelanta el contacto con un móvil conocido cuando ya funcionó la red local.
- Usa la frecuencia de la red de la tablet cuando Android la comunica. Espera la sesión tras la confirmación de Wi-Fi.
- Distingue la vinculación, la respuesta de Android Auto y la proyección. Permite reparar una vinculación perdida desde la tablet.
- Muestra el tiempo de conexión en pantalla y los tiempos de cada fase en Ayuda → Diagnóstico y permisos.
- Evita repetir una ronda completa de reintentos cuando el teléfono sigue sin responder.

# TabRuta 1.1.1

- Reintenta el enlace del último móvil que llegó a proyectar cuando vuelves a la app o recuperas Bluetooth y Wi-Fi.
- Distingue manos libres, respuesta de Android Auto, conexión Wi-Fi e inicio de la proyección. Protege las conexiones en curso y ofrece otra red si falla la primera.
- Vuelven a aparecer los botones de búsqueda, cancelación, ayuda y reintento.
- Compatibilidad con Android 11 y permisos Bluetooth de la Galaxy Tab S5e.
- Perfil de 720p a 60 fps para la S5e y la S6 Lite en la primera instalación.

# TabRuta 1.1.0

- Elige el móvil desde la tablet. Los auriculares y altavoces quedan fuera de la lista de teléfonos.
- Si One UI oculta la dirección Wi-Fi, se intenta otra red local. El móvil puede confirmar la red mediante Bluetooth con la misma APK.
- Vídeo a 1080p o 720p con objetivo de 60 fps, decodificación de baja latencia y contador de entrada y salida.
- Inhouse Services Updater comprueba las versiones al abrir TabRuta. La descarga e instalación son opcionales.

# TabRuta 1.0.0

- Receptor nativo de Android Auto para la Galaxy Tab S8 a partir de Open Headunit 4.2.3.
- Interfaz Material 3 en español, navegación adaptable y temas claro y oscuro.
- Conexión USB-C, Bluetooth con Wi-Fi Direct y modo manual por IP.
- Perfiles de pantalla 16:10, audio de la tablet y controles de micrófono.
- Prueba de sonido, diagnóstico local y guía de conexión.

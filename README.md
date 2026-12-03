# INRE Chat 0.4.11 — almacenamiento, vistas previas y perfiles

Proyecto Android nativo en Kotlin + Jetpack Compose. Conserva la interfaz roja/negra, la presentación inicial y la barra inferior flotante de la versión 0.3.3.

## Qué incorpora esta versión

- Selector de adjuntos por categorías: imágenes, vídeos, documentos y audio.
- Grabación de notas de voz AAC/M4A desde el micrófono y reproducción dentro de INRE.
- Reloj para mensajes pendientes, una marca al recibir confirmación desde INRE del destinatario y dos marcas azules al abrir el chat.
- Reintentos de confirmaciones de entrega/lectura cuando la conexión Nauta no está disponible.

- Apartado «Cuenta de correo» en Ajustes para configurar o cambiar el correo `@nauta.cu` y su contraseña.
- Almacenamiento cifrado local de la contraseña mediante Android Keystore / EncryptedSharedPreferences.
- Validación previa de credenciales contra IMAP y SMTP antes de guardar una cuenta nueva.
- Estado visible de la cuenta: pendiente de validar, validando, validada o error con el motivo devuelto por el servidor.
- Envío de mensajes individuales como correos con asunto `[INRE]` y contenido estructurado.
- Conversación «Mis notas» dirigida a la propia cuenta Nauta para enviarse mensajes a uno mismo.
- Selector de archivos del dispositivo y envío de adjuntos reales como partes MIME del correo.
- Recepción de adjuntos MIME, almacenamiento privado dentro de la app y apertura desde la conversación.
- Lectura de la bandeja IMAP y conversión de mensajes `[INRE]` en burbujas dentro de la conversación.
- Actualización manual y consulta automática mientras INRE está abierta (aprox. cada minuto).
- Sincronización periódica en segundo plano con WorkManager (mínimo Android de 15 minutos, sujeto a restricciones del sistema).
- Contactos y conversaciones recibidos se agregan localmente.
- Se conservan los mensajes y la interfaz en el teléfono.

## Cómo probar entre dos personas

1. Cada persona instala la app y registra su nombre y dirección Nauta.
2. En Ajustes → Cuenta de correo, cada una introduce su dirección y contraseña. INRE prueba el acceso IMAP y SMTP y solo guarda las credenciales si ambos servidores las aceptan.
3. Cada persona añade el correo `@nauta.cu` de la otra como contacto.
4. Abre el chat individual y envía un mensaje. El destinatario lo verá en INRE cuando la app sincronice su bandeja.
5. También puede tocar el icono de sincronización o «Comprobar mensajes nuevos».

Ambas personas deben tener una cuenta Nauta activa y acceso al correo. Los mensajes viajan como correos electrónicos; el destinatario también podrá verlos desde su cliente/webmail Nauta. La entrega y el tiempo de recepción dependen de ETECSA, de la conexión y de la sincronización.

## Limitaciones reales de esta primera integración

- Esta versión activa chats individuales, adjuntos MIME, notas de voz y confirmaciones INRE de recepción/lectura. Los grupos, llamadas y cifrado de extremo a extremo todavía no están implementados.
- No hay directorio central de usuarios: añadir un correo no verifica que la otra persona tenga INRE instalado.
- No es mensajería instantánea de baja latencia: correo Nauta es el transporte y puede tardar en entregar.
- No se debe presentar como cifrado de extremo a extremo. El correo puede quedar almacenado en los servidores y buzones Nauta.

## Seguridad y compatibilidad Nauta

La configuración pública de Nauta que se encuentra documentada habitualmente utiliza `imap.nauta.cu:143` y `smtp.nauta.cu:25`, en algunos casos sin TLS. La app solicita STARTTLS cuando el servidor lo ofrece, pero permite que la sesión continúe si el servidor no lo ofrece para priorizar compatibilidad con el servicio Nauta. La contraseña se cifra en el almacenamiento local, pero **si Nauta no negocia TLS, las credenciales y el contenido podrían viajar sin cifrar por la red**. Se recomienda usar una contraseña exclusiva para esa cuenta y no reutilizarla en otros servicios.

No se ha podido probar la autenticación ni la entrega real contra una cuenta Nauta desde este entorno. La validación incorporada realiza la prueba desde el teléfono y mostrará si falla IMAP o SMTP. Es necesario compilar e instalar esta versión y probar el envío/recepción con dos cuentas reales antes de considerarla validada.

## Compilación

- JDK 17
- Android Gradle Plugin del proyecto
- Gradle 8.9
- Android SDK 35

El workflow de GitHub Actions compila `assembleDebug` y publica el APK como artefacto. El código de esta entrega no ha podido compilarse aquí porque el entorno de trabajo no dispone de Gradle ni de `gradle-wrapper.jar`.


## 0.4.6 – correcciones de conexión y contraste
- La comprobación de cuenta utiliza los endpoints documentados de Nauta: IMAP `imap.nauta.cu:143` y SMTP `smtp.nauta.cu:25`; deja de intentar primero puertos TLS alternativos no confirmados.
- IMAP y SMTP se autentican por separado. Si falla el segundo, el estado informa que IMAP sí aceptó la cuenta y muestra el motivo del fallo SMTP.
- STARTTLS es oportunista: se negocia si el servidor lo anuncia. Si el servidor no lo ofrece, la conexión puede continuar sin cifrado; la app advierte de ese riesgo.
- Envío y recepción utilizan los mismos servidores, puertos y configuración de seguridad que la validación.
- Se mejoró la extracción de mensajes MIME de texto y la lectura de identificadores/campos del mensaje.
- La pestaña seleccionada de la barra flotante utiliza el rojo de INRE.
- Se reforzó el contraste de los textos y campos de registro/configuración en el tema claro.

## Verificación pendiente
Este entorno no dispone de Gradle, del wrapper JAR ni de acceso DNS a los servidores Nauta, por lo que aquí no se puede certificar una compilación ni una entrega real entre dos cuentas. El proyecto queda preparado para que GitHub Actions ejecute `assembleDebug`; la autenticación y el intercambio real deben confirmarse instalando el APK y probando dos cuentas Nauta activas. No se debe considerar validada una cuenta hasta que la app muestre que ambos servicios aceptaron las credenciales.


## 0.4.7 – chat personal, adjuntos y tema claro
- Se fuerza el color del texto introducido, las etiquetas y el cursor en los campos de registro y configuración de correo para evitar texto blanco sobre fondo blanco.
- Se añade «Mis notas», una conversación que utiliza la propia dirección Nauta como destinatario.
- El selector de documentos permite elegir varios archivos desde el almacenamiento del teléfono.
- Los archivos se adjuntan al mensaje como partes MIME reales; los envíos fallidos conservan las URI para reintentar.
- Los adjuntos recibidos se guardan en el almacenamiento privado de INRE y aparecen en la conversación para abrirlos.
- Los archivos abiertos desde la conversación se comparten mediante FileProvider, sin exponer rutas privadas.

## Verificación de 0.4.7
La edición del código y la comprobación de estructura del ZIP no equivalen a una compilación Android. Este entorno no tiene Gradle ni el wrapper JAR; por tanto, el workflow de GitHub Actions debe confirmar primero que el proyecto compila. Después hay que probar el envío de texto y adjuntos entre dos cuentas Nauta reales y el envío a la propia cuenta.


## 0.4.8 – adjuntos, notas de voz y confirmaciones

- El botón de adjuntar abre categorías separadas para imágenes, vídeos, documentos y audio.
- Las notas de voz se graban en AAC/M4A desde el micrófono, se adjuntan al correo INRE y se pueden reproducir dentro de la conversación.
- El estado de mensaje usa reloj mientras espera confirmación, una marca cuando la app del destinatario confirma la recepción y dos marcas azules cuando el destinatario abre esa conversación en INRE.
- Las confirmaciones se transportan como mensajes de control INRE por Nauta SMTP/IMAP y se reintentan si la conexión falla. Para que las marcas de recibido/leído funcionen, ambos extremos deben utilizar INRE y tener sincronización Nauta activa. Leer el correo desde una aplicación externa no genera la confirmación de lectura de INRE.
- Las marcas no equivalen a confirmaciones de entrega del operador ni garantizan lectura cuando el destinatario no utiliza INRE.


## 0.4.10 – contraste de temas y campos de perfil
- Los campos de nombre visible y correo del registro usan el color de superficie del tema activo, en lugar de forzar un fondo blanco en el tema oscuro.
- Los campos de correo y contraseña de la configuración de cuenta usan los mismos colores semánticos del tema para texto, etiquetas, cursor, bordes y fondo.
- Los textos secundarios de las pantallas inicial y de introducción utilizan `onSurfaceVariant` para conservar contraste en los temas claro y oscuro.
- Se actualizó el artefacto de GitHub Actions a `INRE-Chat-0.4.10-debug`.

## Verificación de 0.4.10
Se revisó estáticamente el código de colores de la pantalla inicial, el registro de perfil y el diálogo de cuenta. El ZIP debe compilarse en GitHub Actions y probarse en un dispositivo en tema claro y oscuro; esta modificación no se considera compilada ni validada en dispositivo hasta completar esas pruebas.


## 0.4.11 – archivos, miniaturas y fotos
- Se incorporó almacenamiento público compartido en `INREchat/Imagenes`, `INREchat/Videos`, `INREchat/Documentos` y `INREchat/Audio` en Android 10 o posterior mediante MediaStore, sin permiso de acceso total.
- En Android 6–9 se utiliza el almacenamiento externo privado de la aplicación para evitar permisos amplios.
- Se añadieron ajustes de descarga automática independientes por tipo de archivo. En modo manual, los adjuntos recibidos muestran la acción Descargar.
- Se añadieron vistas previas de imágenes y fotogramas de vídeo dentro de la conversación.
- Se puede establecer una foto de perfil propia y fotos locales para cada conversación desde el icono de edición de su avatar.
- La lista de chats muestra el estado del último mensaje propio (reloj, una palomita o dos azules).
- Se conservan los ajustes de tema y las funciones existentes de la versión 0.4.10.

## Verificación de 0.4.11
El ZIP se somete a comprobación de integridad y se revisan estáticamente las rutas y llamadas añadidas. Esta sesión no dispone de Gradle/Android SDK para ejecutar `assembleDebug`; la compilación debe confirmarse en GitHub Actions y las vistas previas, permisos y descargas deben probarse en un teléfono real.

## Correo externo (0.4.12)

La cuenta principal conectada a INRE sigue siendo una cuenta Nauta. Desde ella se pueden enviar correos y adjuntos a direcciones externas (por ejemplo Gmail, Outlook o Yahoo), siempre que el servidor SMTP de Nauta permita el envío al dominio destinatario. Los correos normales que lleguen al buzón Nauta desde otras direcciones se convierten en mensajes dentro de una conversación identificada por el remitente. Las respuestas enviadas desde Gmail/Outlook/Yahoo aparecerán en ese mismo chat al sincronizar el buzón.

Los correos normales no reciben confirmaciones de lectura propias de INRE. Las confirmaciones internas se reservan para mensajes INRE reconocibles. La entrega final a dominios externos depende de las políticas SMTP del proveedor y debe probarse con cuentas reales.


## Versión 0.4.14 — Notificaciones Android
- Añade canal de notificaciones de mensajes de alta prioridad.
- Muestra icono de INRE, nombre del remitente, dirección y vista previa del mensaje.
- Solicita permiso POST_NOTIFICATIONS en Android 13 o posterior y permite activarlo desde Ajustes.
- Al tocar una notificación, abre la conversación correspondiente cuando esté disponible.
- Notifica nuevos mensajes tanto durante la sincronización en primer plano como en la tarea periódica de segundo plano.

## Versión 0.4.15 — bienvenida y contraste de campos
- Se eliminó la pantalla de bienvenida que aparecía antes de la introducción numerada. El recorrido comienza directamente en `1 / 4` y conserva las cuatro páginas de presentación.
- En la primera página `1 / 4` ya no aparece una flecha para regresar a la pantalla eliminada.
- Se fijó explícitamente el color de escritura, cursor, etiquetas y fondos de los campos de nombre y correo del perfil según la luminosidad del tema activo.
- Se aplicó el mismo contraste a los campos de cuenta de correo y al diálogo para añadir contactos o grupos.
- Se actualizó el artefacto de GitHub Actions a `INRE-Chat-0.4.15-debug`.

## Verificación de 0.4.15
Se verificaron estáticamente las rutas de navegación y las definiciones de color de los campos. La compilación y la comprobación visual en los temas claro y oscuro deben confirmarse en GitHub Actions y en un dispositivo Android.

# INRE Chat 0.4.0 — transporte por correo Nauta

Proyecto Android nativo en Kotlin + Jetpack Compose. Conserva la interfaz roja/negra, la presentación inicial y la barra inferior flotante de la versión 0.3.3.

## Qué incorpora esta versión

- Configuración de una cuenta `@nauta.cu` desde Ajustes.
- Almacenamiento cifrado local de la contraseña mediante Android Keystore / EncryptedSharedPreferences.
- Envío de mensajes individuales como correos con asunto `[INRE]` y contenido estructurado.
- Lectura de la bandeja IMAP y conversión de mensajes `[INRE]` en burbujas dentro de la conversación.
- Actualización manual y consulta automática mientras INRE está abierta (aprox. cada minuto).
- Sincronización periódica en segundo plano con WorkManager (mínimo Android de 15 minutos, sujeto a restricciones del sistema).
- Contactos y conversaciones recibidos se agregan localmente.
- Se conservan los mensajes y la interfaz en el teléfono.

## Cómo probar entre dos personas

1. Cada persona instala la app y registra su nombre y dirección Nauta.
2. En Ajustes, cada una configura su propia cuenta Nauta y contraseña. La app comprueba el buzón IMAP.
3. Cada persona añade el correo `@nauta.cu` de la otra como contacto.
4. Abre el chat individual y envía un mensaje. El destinatario lo verá en INRE cuando la app sincronice su bandeja.
5. También puede tocar el icono de sincronización o «Comprobar mensajes nuevos».

Ambas personas deben tener una cuenta Nauta activa y acceso al correo. Los mensajes viajan como correos electrónicos; el destinatario también podrá verlos desde su cliente/webmail Nauta. La entrega y el tiempo de recepción dependen de ETECSA, de la conexión y de la sincronización.

## Limitaciones reales de esta primera integración

- Esta versión activa chats individuales de texto. Los grupos, archivos, fotos, audios, llamadas, confirmaciones de lectura y cifrado de extremo a extremo todavía no están implementados.
- No hay directorio central de usuarios: añadir un correo no verifica que la otra persona tenga INRE instalado.
- No es mensajería instantánea de baja latencia: correo Nauta es el transporte y puede tardar en entregar.
- No se debe presentar como cifrado de extremo a extremo. El correo puede quedar almacenado en los servidores y buzones Nauta.

## Seguridad y compatibilidad Nauta

La configuración pública de Nauta que se encuentra documentada habitualmente utiliza `imap.nauta.cu:143` y `smtp.nauta.cu:25`, en algunos casos sin TLS. La app solicita STARTTLS cuando el servidor lo ofrece, pero permite que la sesión continúe si el servidor no lo ofrece para priorizar compatibilidad con el servicio Nauta. La contraseña se cifra en el almacenamiento local, pero **si Nauta no negocia TLS, las credenciales y el contenido podrían viajar sin cifrar por la red**. Se recomienda usar una contraseña exclusiva para esa cuenta y no reutilizarla en otros servicios.

No se ha podido probar la autenticación ni la entrega real contra una cuenta Nauta desde este entorno. Es necesario compilar e instalar esta versión y probar el envío/recepción con dos cuentas reales antes de considerarla validada.

## Compilación

- JDK 17
- Android Gradle Plugin del proyecto
- Gradle 8.9
- Android SDK 35

El workflow de GitHub Actions compila `assembleDebug` y publica el APK como artefacto. El código de esta entrega no ha podido compilarse aquí porque el entorno de trabajo no dispone de Gradle ni de `gradle-wrapper.jar`.

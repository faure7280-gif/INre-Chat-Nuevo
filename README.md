# INRE Chat 0.3.2

Aplicación Android nativa en Kotlin + Jetpack Compose. El nombre que aparece en el teléfono sigue siendo **INRE Chat**. El repositorio nuevo se llama **INre Chat Nuevo**.

## Estado de esta versión

Esta versión conserva la interfaz y la presentación restaurada de 0.3.1 y corrige el problema de compilación causado por el repositorio IMAP/SMTP heredado que importaba `javax.mail` sin tener una implementación incluida.

- Bienvenida y recorrido de cuatro pantallas.
- Registro de perfil local con nombre visible y dirección `@nauta.cu`.
- Pestañas de Chats, Contactos, Grupos y Ajustes.
- Contactos y grupos locales.
- Conversaciones de prueba y almacenamiento local.
- Búsqueda local de chats y contactos.
- Temas claro, oscuro y automático.
- Logotipo e iconos de la aplicación conservados.
- GitHub Actions compila una APK de depuración con JDK 17 y Gradle 8.9.

## Importante: qué hace y qué no hace

**INRE Chat 0.3.2 sigue siendo una vista previa local-first.** El perfil no verifica que la dirección Nauta exista ni autentica una cuenta INRE. Los mensajes de prueba se guardan en el teléfono y no se envían a otros usuarios. Los contactos y grupos también son locales.

Se retiró el código IMAP/SMTP heredado porque no se utilizaba desde la interfaz, no tenía la dependencia JavaMail necesaria y configuraba conexiones sin TLS. No se añadió una dependencia de correo para ocultar el error: hacerlo podría exponer credenciales y contenido. La comunicación real entre usuarios requiere diseñar y probar un protocolo INRE y confirmar con ETECSA las opciones de transporte seguro disponibles.

## Compilar en GitHub

1. Sube el contenido de este proyecto a la raíz del repositorio **INre-Chat-Nuevo**.
2. Abre la pestaña **Actions**.
3. Ejecuta **Build INRE Chat APK** (también se ejecuta automáticamente al hacer push a `main` o `master`).
4. Cuando termine correctamente, abre la ejecución y descarga el artefacto **INRE-Chat-0.3.2-debug**.

## Requisitos

- JDK 17
- Gradle 8.9
- Android SDK 35

## Identidad de la aplicación

- Nombre visible en Android: **INRE Chat**
- Application ID: `cu.inre.chat`
- Versión: `0.3.2` (versionCode 5)

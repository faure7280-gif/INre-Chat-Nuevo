package cu.inre.chat.data

import android.content.Context
import android.net.Uri
import java.io.File
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Properties
import java.util.UUID
import javax.mail.AuthenticationFailedException
import javax.mail.Flags
import javax.mail.Folder
import javax.mail.Message
import javax.mail.Multipart
import javax.mail.Session
import javax.mail.Store
import javax.mail.Transport
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeBodyPart
import javax.mail.internet.MimeMultipart

/** Nauta email transport. Messages are ordinary email payloads rendered as chats by INRE. */
class NautaMailTransport(context: Context) {
    private val app = context.applicationContext
    private val secrets by lazy {
        val master = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            app, "inre_mail_secure", master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun saveCredentials(email: String, password: String) {
        secrets.edit().putString("email", email.trim().lowercase()).putString("password", password).apply()
    }
    fun email(): String = secrets.getString("email", "") ?: ""
    fun hasCredentials(): Boolean = email().isNotBlank() && !secrets.getString("password", "").isNullOrBlank()
    fun clearCredentials() { secrets.edit().clear().apply() }

    private fun imapProperties() = Properties().apply {
        put("mail.store.protocol", "imap")
        put("mail.imap.host", IMAP_HOST)
        put("mail.imap.port", IMAP_PORT.toString())
        put("mail.imap.auth", "true")
        put("mail.imap.connectiontimeout", TIMEOUT.toString())
        put("mail.imap.timeout", TIMEOUT.toString())
        put("mail.imap.writetimeout", TIMEOUT.toString())
        // Opportunistic STARTTLS: use it when the server advertises it, without
        // assuming that legacy Nauta servers support implicit TLS on port 993.
        put("mail.imap.starttls.enable", "true")
        put("mail.imap.starttls.required", "false")
        put("mail.imap.ssl.checkserveridentity", "true")
        put("mail.imap.auth.login.disable", "false")
        put("mail.imap.auth.plain.disable", "false")
    }

    private fun smtpProperties() = Properties().apply {
        put("mail.transport.protocol", "smtp")
        put("mail.smtp.host", SMTP_HOST)
        put("mail.smtp.port", SMTP_PORT.toString())
        put("mail.smtp.auth", "true")
        put("mail.smtp.connectiontimeout", TIMEOUT.toString())
        put("mail.smtp.timeout", TIMEOUT.toString())
        put("mail.smtp.writetimeout", TIMEOUT.toString())
        put("mail.smtp.starttls.enable", "true")
        put("mail.smtp.starttls.required", "false")
        put("mail.smtp.ssl.checkserveridentity", "true")
        put("mail.smtp.auth.login.disable", "false")
        put("mail.smtp.auth.plain.disable", "false")
    }

    /** Performs real authentication against IMAP and SMTP independently. */
    suspend fun validateCredentials(account: String, password: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = account.trim().lowercase()
            require(clean.matches(Regex("^[a-z0-9._%+-]+@nauta\\.cu$"))) { "Introduce una dirección válida @nauta.cu." }
            require(password.isNotBlank()) { "Introduce la contraseña de Nauta." }

            val imapSession = Session.getInstance(imapProperties())
            val store = imapSession.getStore("imap")
            try {
                store.connect(IMAP_HOST, IMAP_PORT, clean, password)
            } catch (e: Exception) {
                throw IllegalStateException("IMAP: ${describeFailure(e)}", e)
            } finally {
                if (store.isConnected) runCatching { store.close() }
            }

            val smtpSession = Session.getInstance(smtpProperties())
            val smtp = smtpSession.getTransport("smtp")
            try {
                smtp.connect(SMTP_HOST, SMTP_PORT, clean, password)
            } catch (e: Exception) {
                throw IllegalStateException("IMAP aceptó la cuenta, pero SMTP falló: ${describeFailure(e)}", e)
            } finally {
                if (smtp.isConnected) runCatching { smtp.close() }
            }
            "Autenticación correcta en IMAP y SMTP. Los dos servidores aceptaron la cuenta."
        }
    }

    suspend fun validateSavedCredentials(): Result<String> {
        val password = secrets.getString("password", "") ?: ""
        return validateCredentials(email(), password)
    }

    data class OutgoingAttachment(val uri: Uri, val name: String, val mimeType: String)
    data class SavedAttachment(val name: String, val path: String, val mimeType: String)
    data class Incoming(val id: String, val sender: String, val senderName: String, val text: String, val timestamp: Long, val attachments: List<SavedAttachment> = emptyList(), val kind: String = "message", val referenceId: String = "")

    suspend fun send(
        to: String, senderName: String, text: String,
        messageId: String = UUID.randomUUID().toString(),
        attachments: List<OutgoingAttachment> = emptyList()
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val from = email()
            val password = secrets.getString("password", "") ?: error("Configura tu contraseña Nauta en Ajustes")
            require(from.isNotBlank() && password.isNotBlank()) { "Configura tu cuenta Nauta en Ajustes" }
            val recipient = to.trim()
            require(recipient.matches(Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"))) { "Introduce una dirección de correo válida." }
            InternetAddress(recipient).validate()
            require(text.isNotBlank() || attachments.isNotEmpty()) { "Escribe un mensaje o selecciona un archivo" }

            val timestamp = System.currentTimeMillis()
            val readableBody = text.ifBlank { "Te ha enviado ${attachments.size} archivo(s) mediante INRE." }
            val session = Session.getInstance(smtpProperties())
            val temporaryFiles = mutableListOf<File>()
            val message = MimeMessage(session).apply {
                setFrom(InternetAddress(from, senderName.take(80), "UTF-8"))
                setRecipients(Message.RecipientType.TO, InternetAddress.parse(recipient, false))
                setReplyTo(arrayOf(InternetAddress(from)))
                subject = "INRE · ${senderName.take(80).ifBlank { from }}"
                if (attachments.isEmpty()) {
                    setText(readableBody, "UTF-8", "plain")
                } else {
                    val multipart = MimeMultipart()
                    val textPart = MimeBodyPart().apply { setText(readableBody, "UTF-8", "plain") }
                    multipart.addBodyPart(textPart)
                    attachments.forEach { item ->
                        val safeName = item.name.replace(Regex("[\\/\\r\\n]"), "_").take(120).ifBlank { "archivo" }
                        val temp = File.createTempFile("inre_attach_", ".bin", app.cacheDir)
                        app.contentResolver.openInputStream(item.uri)?.use { input -> temp.outputStream().use { output -> input.copyTo(output) } }
                            ?: error("No se pudo leer el archivo ${item.name}")
                        temporaryFiles.add(temp)
                        val part = MimeBodyPart().apply {
                            attachFile(temp)
                            fileName = safeName
                            setHeader("Content-Type", "${item.mimeType}; name=\"$safeName\"")
                        }
                        multipart.addBodyPart(part)
                    }
                    setContent(multipart)
                }
                // These headers let another INRE installation identify the message. Ordinary
                // mail clients still receive a normal, readable email body.
                setHeader("X-INRE-Message", "1")
                setHeader("X-INRE-Message-ID", messageId)
                setHeader("X-INRE-Sender-Name", senderName.take(80))
                setHeader("X-INRE-Timestamp", timestamp.toString())
                sentDate = java.util.Date(timestamp)
            }
            val transport = session.getTransport("smtp")
            try {
                transport.connect(SMTP_HOST, SMTP_PORT, from, password)
                transport.sendMessage(message, message.allRecipients)
            } catch (e: Exception) {
                throw IllegalStateException("No se pudo enviar por SMTP a $recipient: ${describeFailure(e)}. Comprueba que Nauta permita enviar a dominios externos.", e)
            } finally {
                if (transport.isConnected) runCatching { transport.close() }
                temporaryFiles.forEach { runCatching { it.delete() } }
            }
        }
    }

    /** Sends an INRE delivery/read acknowledgement through Nauta SMTP. */
    suspend fun sendReceipt(to: String, kind: String, referenceId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(kind == "delivered" || kind == "read") { "Tipo de confirmación no válido" }
            val from = email()
            val password = secrets.getString("password", "") ?: error("Contraseña Nauta no configurada")
            require(from.isNotBlank() && password.isNotBlank()) { "Configura tu cuenta Nauta" }
            require(to.matches(Regex("^[A-Za-z0-9._%+-]+@nauta\\.cu$"))) { "Destinatario Nauta no válido" }
            val data = JSONObject().put("kind", "status").put("status", kind).put("referenceId", referenceId)
                .put("sender", from).put("recipient", to.lowercase()).put("timestamp", System.currentTimeMillis())
            val session = Session.getInstance(smtpProperties())
            val msg = MimeMessage(session).apply {
                setFrom(InternetAddress(from))
                setRecipients(Message.RecipientType.TO, InternetAddress.parse(to, false))
                subject = "[INRE-STATUS] $kind"
                setText(data.toString(), "UTF-8", "plain")
                setHeader("X-INRE-Status", kind)
                sentDate = java.util.Date()
            }
            val transport = session.getTransport("smtp")
            try { transport.connect(SMTP_HOST, SMTP_PORT, from, password); transport.sendMessage(msg, msg.allRecipients) }
            finally { if (transport.isConnected) runCatching { transport.close() } }
        }
    }

    suspend fun receive(): Result<List<Incoming>> = withContext(Dispatchers.IO) {
        runCatching {
            val account = email()
            val password = secrets.getString("password", "") ?: error("Contraseña Nauta no configurada")
            require(account.isNotBlank() && password.isNotBlank()) { "Configura tu cuenta Nauta en Ajustes" }
            val session = Session.getInstance(imapProperties())
            val store: Store = session.getStore("imap")
            try {
                store.connect(IMAP_HOST, IMAP_PORT, account, password)
            } catch (e: Exception) {
                throw IllegalStateException("No se pudo abrir el buzón IMAP: ${describeFailure(e)}", e)
            }

            try {
                val inbox = store.getFolder("INBOX")
                inbox.open(Folder.READ_WRITE)
                try {
                    val messages = inbox.messages
                    val start = (messages.size - MAX_MESSAGES).coerceAtLeast(0)
                    val found = mutableListOf<Incoming>()
                    for (message in messages.drop(start)) {
                        if (message.isSet(Flags.Flag.SEEN)) continue
                        val fromAddress = (message.from?.firstOrNull() as? InternetAddress)?.address?.trim().orEmpty()
                        if (fromAddress.isBlank()) { message.setFlag(Flags.Flag.SEEN, true); continue }
                        val sender = fromAddress.lowercase()
                        val subject = message.subject.orEmpty()
                        val rawBody = extractText(message).trim()
                        val messageIdHeader = message.getHeader("X-INRE-Message-ID")?.firstOrNull().orEmpty()
                        val isInre = message.getHeader("X-INRE-Message")?.firstOrNull() == "1"
                        val legacyJson = if (rawBody.startsWith("{")) runCatching { JSONObject(rawBody) }.getOrNull() else null
                        val legacyInre = legacyJson?.has("sender") == true && legacyJson.has("recipient") && legacyJson.has("id")
                        val data = legacyJson
                        val recipient = data?.optString("recipient").orEmpty()
                        val timestamp = data?.optLong("timestamp")?.takeIf { it > 0L }
                            ?: message.getHeader("X-INRE-Timestamp")?.firstOrNull()?.toLongOrNull()
                            ?: message.sentDate?.time ?: System.currentTimeMillis()

                        if (subject.startsWith("[INRE-STATUS]", true) || data?.optString("kind") == "status") {
                            val status = data?.optString("status") ?: subject.substringAfterLast(' ').lowercase()
                            val ref = data?.optString("referenceId").orEmpty()
                            if (status in setOf("delivered", "read") && ref.isNotBlank()) {
                                found += Incoming(ref, sender, sender.substringBefore('@'), "", timestamp, emptyList(), "status", status)
                            }
                        } else if ((isInre || legacyInre) && (recipient.isBlank() || recipient.equals(account, true))) {
                            val body = data?.optString("text") ?: rawBody
                            val stableId = data?.optString("id")?.takeIf { it.isNotBlank() } ?: messageIdHeader.ifBlank { message.getHeader("Message-ID")?.firstOrNull() ?: "inre-${message.messageNumber}" }
                            val senderName = data?.optString("senderName")?.takeIf { it.isNotBlank() }
                                ?: message.getHeader("X-INRE-Sender-Name")?.firstOrNull()?.takeIf { it.isNotBlank() }
                                ?: (message.from?.firstOrNull() as? InternetAddress)?.personal?.takeIf { it.isNotBlank() }
                                ?: sender.substringBefore('@')
                            val savedAttachments = saveIncomingAttachments(message)
                            if (body.isNotBlank() || savedAttachments.isNotEmpty()) {
                                found += Incoming(stableId, data?.optString("sender")?.ifBlank { sender } ?: sender, senderName, body, timestamp, savedAttachments, "message")
                            }
                        } else {
                            // Normal email from Gmail, Outlook, Yahoo, etc. is also surfaced
                            // as a conversation message instead of being silently ignored.
                            val savedAttachments = saveIncomingAttachments(message)
                            val senderName = (message.from?.firstOrNull() as? InternetAddress)?.personal?.takeIf { it.isNotBlank() }
                                ?: sender.substringBefore('@')
                            val visibleBody = when {
                                rawBody.isBlank() && savedAttachments.isNotEmpty() -> "Archivo(s) adjunto(s)"
                                subject.isBlank() -> rawBody
                                rawBody.isBlank() -> subject
                                else -> "$subject\n\n$rawBody"
                            }.take(20000)
                            if (visibleBody.isNotBlank() || savedAttachments.isNotEmpty()) {
                                val stableId = message.getHeader("Message-ID")?.firstOrNull()?.takeIf { it.isNotBlank() }
                                    ?: "email-${sender.hashCode()}-${timestamp}-${message.messageNumber}"
                                found += Incoming(stableId, sender, senderName, visibleBody, timestamp, savedAttachments, "external")
                            }
                        }
                        message.setFlag(Flags.Flag.SEEN, true)
                    }
                    found
                } finally {
                    inbox.close(false)
                }
            } finally {
                if (store.isConnected) store.close()
            }
        }
    }

    private fun saveIncomingAttachments(message: Message): List<SavedAttachment> {
        val folder = File(app.filesDir, "received_attachments").apply { mkdirs() }
        val saved = mutableListOf<SavedAttachment>()
        fun walk(part: javax.mail.Part) {
            val content = runCatching { part.content }.getOrNull()
            if (content is Multipart) {
                for (index in 0 until content.count) walk(content.getBodyPart(index))
                return
            }
            val originalName = runCatching { part.fileName }.getOrNull()
            val isAttachment = !originalName.isNullOrBlank() || part.disposition.equals(javax.mail.Part.ATTACHMENT, true)
            if (!isAttachment || part.isMimeType("text/plain") || part.isMimeType("text/html")) return
            val safeName = originalName.orEmpty().replace(Regex("[\\/\\r\\n]"), "_").take(120).ifBlank { "archivo" }
            val file = File(folder, "${UUID.randomUUID()}_$safeName")
            runCatching {
                part.inputStream.use { input -> file.outputStream().use { output -> input.copyTo(output) } }
                saved.add(SavedAttachment(safeName, file.absolutePath, part.contentType.substringBefore(';')))
            }.onFailure { file.delete() }
        }
        walk(message)
        return saved
    }

    private fun extractText(message: Message): String {
        fun htmlToText(html: String): String = html
            .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>"), "\\n")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace(Regex("[\\t ]+"), " ").replace(Regex("\\n{3,}"), "\\n\\n").trim()
        fun walk(part: javax.mail.Part): String {
            val content = runCatching { part.content }.getOrNull() ?: return ""
            if (content is Multipart) {
                var html = ""
                for (index in 0 until content.count) {
                    val child = content.getBodyPart(index)
                    if (runCatching { child.disposition }.getOrNull().equals(javax.mail.Part.ATTACHMENT, true) || !runCatching { child.fileName }.getOrNull().isNullOrBlank()) continue
                    val value = walk(child)
                    if (value.isNotBlank() && child.isMimeType("text/plain")) return value
                    if (html.isBlank() && value.isNotBlank()) html = value
                }
                return html
            }
            if (part.isMimeType("text/plain") || part.isMimeType("text/html")) {
                val value = when (content) {
                    is String -> content
                    is java.io.InputStream -> content.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    else -> content.toString()
                }
                return if (part.isMimeType("text/html")) htmlToText(value) else value
            }
            return ""
        }
        return walk(message)
    }

    private fun describeFailure(error: Throwable): String {
        var root = error
        while (root.cause != null && root.cause !== root) root = root.cause!!
        val raw = (root.message ?: error.message ?: "sin detalles del servidor").replace(Regex("[\\r\\n]+"), " ").take(180)
        return when {
            error is AuthenticationFailedException || root is AuthenticationFailedException -> "usuario o contraseña rechazados por el servidor. Verifica la cuenta y la contraseña."
            raw.contains("unknownhost", true) || raw.contains("resolve", true) -> "no se encuentra el servidor. Comprueba la conexión o el nombre del servidor."
            raw.contains("timed out", true) || raw.contains("timeout", true) -> "el servidor no respondió a tiempo. Inténtalo más tarde o cambia de red."
            raw.contains("refused", true) -> "el servidor rechazó la conexión en el puerto configurado."
            raw.contains("certificate", true) || raw.contains("ssl", true) || raw.contains("tls", true) -> "falló la negociación de seguridad con el servidor: $raw"
            raw.contains("authentication", true) || raw.contains("credentials", true) || raw.contains("login", true) -> "el servidor rechazó la autenticación: $raw"
            else -> raw
        }
    }

    companion object {
        private const val IMAP_HOST = "imap.nauta.cu"
        private const val IMAP_PORT = 143
        private const val SMTP_HOST = "smtp.nauta.cu"
        private const val SMTP_PORT = 25
        private const val TIMEOUT = 20000
        private const val MAX_MESSAGES = 100
    }
}

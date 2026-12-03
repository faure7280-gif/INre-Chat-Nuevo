package cu.inre.chat.data

import android.content.Context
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
import javax.mail.MessagingException
import javax.mail.Multipart
import javax.mail.Session
import javax.mail.Store
import javax.mail.Transport
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage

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

    data class Incoming(val id: String, val sender: String, val senderName: String, val text: String, val timestamp: Long)

    suspend fun send(
        to: String, senderName: String, text: String,
        messageId: String = UUID.randomUUID().toString()
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val from = email()
            val password = secrets.getString("password", "") ?: error("Configura tu contraseña Nauta en Ajustes")
            require(from.isNotBlank() && password.isNotBlank()) { "Configura tu cuenta Nauta en Ajustes" }
            require(to.trim().matches(Regex("^[A-Za-z0-9._%+-]+@nauta\\.cu$"))) { "El destinatario debe tener correo @nauta.cu" }
            require(text.isNotBlank()) { "El mensaje está vacío" }

            val payload = JSONObject()
                .put("id", messageId)
                .put("sender", from)
                .put("senderName", senderName)
                .put("recipient", to.trim().lowercase())
                .put("text", text)
                .put("timestamp", System.currentTimeMillis())
                .toString()

            val session = Session.getInstance(smtpProperties())
            val message = MimeMessage(session).apply {
                setFrom(InternetAddress(from, senderName.take(80), "UTF-8"))
                setRecipients(Message.RecipientType.TO, InternetAddress.parse(to.trim(), false))
                subject = "[INRE] Mensaje de ${senderName.take(80)}"
                setText(payload, "UTF-8", "plain")
                setHeader("X-INRE-Message", "1")
                setHeader("X-INRE-Message-ID", messageId)
                sentDate = java.util.Date()
            }
            val transport = session.getTransport("smtp")
            try {
                transport.connect(SMTP_HOST, SMTP_PORT, from, password)
                transport.sendMessage(message, message.allRecipients)
            } catch (e: Exception) {
                throw IllegalStateException("No se pudo enviar por SMTP: ${describeFailure(e)}", e)
            } finally {
                if (transport.isConnected) runCatching { transport.close() }
            }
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
                        if (!(message.subject ?: "").startsWith("[INRE]", true)) continue
                        val raw = extractText(message)
                        val jsonText = raw.substringAfter('{', "").let { body -> if (body.isEmpty()) "" else "{" + body.substringBeforeLast('}', body) + "}" }
                        val data = runCatching { JSONObject(jsonText) }.getOrNull() ?: continue
                        val recipient = data.optString("recipient").trim()
                        val body = data.optString("text")
                        if (recipient.equals(account, true) && body.isNotBlank()) {
                            val sender = data.optString("sender").ifBlank {
                                (message.from?.firstOrNull() as? InternetAddress)?.address.orEmpty()
                            }
                            found += Incoming(
                                data.optString("id").ifBlank { "${message.messageNumber}" },
                                sender,
                                data.optString("senderName").ifBlank { sender.substringBefore('@') },
                                body,
                                data.optLong("timestamp", message.sentDate?.time ?: System.currentTimeMillis())
                            )
                            message.setFlag(Flags.Flag.SEEN, true)
                        }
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

    private fun extractText(message: Message): String {
        val content = message.content
        if (content is String) return content
        if (content is Multipart) {
            for (i in 0 until content.count) {
                val part = content.getBodyPart(i)
                if (part.isMimeType("text/plain")) {
                    val partContent = part.content
                    if (partContent is String) return partContent
                    if (partContent is Multipart) {
                        for (j in 0 until partContent.count) {
                            val nested = partContent.getBodyPart(j)
                            if (nested.isMimeType("text/plain")) return nested.content?.toString().orEmpty()
                        }
                    }
                }
            }
        }
        return ""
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

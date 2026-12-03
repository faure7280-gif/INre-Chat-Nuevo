package cu.inre.chat.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties
import java.util.UUID
import javax.mail.Flags
import javax.mail.Folder
import javax.mail.Message
import javax.mail.Session
import javax.mail.Store
import javax.mail.Transport
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage
import javax.mail.search.SubjectTerm

/** Nauta email transport. The app renders these emails as chat messages. */
class NautaMailTransport(context: Context) {
    private val app = context.applicationContext
    private val secrets by lazy {
        val master = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(app, "inre_mail_secure", master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    }

    fun saveCredentials(email: String, password: String) {
        secrets.edit().putString("email", email.trim().lowercase()).putString("password", password).apply()
    }
    fun email(): String = secrets.getString("email", "") ?: ""
    fun hasCredentials(): Boolean = email().isNotBlank() && !secrets.getString("password", "").isNullOrBlank()
    fun clearCredentials() { secrets.edit().clear().apply() }

    data class Incoming(val id: String, val sender: String, val senderName: String, val text: String, val timestamp: Long)

    suspend fun send(to: String, senderName: String, text: String, messageId: String = UUID.randomUUID().toString()): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val from = email()
            val password = secrets.getString("password", "") ?: error("Configura tu contraseña Nauta en Ajustes")
            require(from.isNotBlank() && password.isNotBlank()) { "Configura tu cuenta Nauta en Ajustes" }
            require(to.matches(Regex("^[A-Za-z0-9._%+-]+@nauta\\.cu$"))) { "El destinatario debe tener correo @nauta.cu" }
            val payload = JSONObject().put("id", messageId)
                .put("sender", from).put("senderName", senderName).put("recipient", to)
                .put("text", text).put("timestamp", System.currentTimeMillis()).toString()
            val props = Properties().apply {
                put("mail.smtp.host", "smtp.nauta.cu"); put("mail.smtp.port", "25")
                put("mail.smtp.auth", "true"); put("mail.smtp.connectiontimeout", "20000")
                put("mail.smtp.timeout", "20000"); put("mail.smtp.writetimeout", "20000")
                put("mail.smtp.starttls.enable", "true"); put("mail.smtp.starttls.required", "false")
                put("mail.smtp.ssl.checkserveridentity", "true")
            }
            val session = Session.getInstance(props)
            val message = MimeMessage(session).apply {
                setFrom(InternetAddress(from, senderName, "UTF-8")); setRecipients(Message.RecipientType.TO, InternetAddress.parse(to))
                subject = "[INRE] Mensaje de $senderName"
                setText(payload, "UTF-8", "plain")
                setHeader("X-INRE-Message", "1")
            }
            Transport.send(message, from, password)
        }
    }

    suspend fun receive(): Result<List<Incoming>> = withContext(Dispatchers.IO) {
        runCatching {
            val account = email(); val password = secrets.getString("password", "") ?: error("Contraseña Nauta no configurada")
            require(account.isNotBlank() && password.isNotBlank()) { "Configura tu cuenta Nauta en Ajustes" }
            val props = Properties().apply {
                put("mail.imap.host", "imap.nauta.cu"); put("mail.imap.port", "143")
                put("mail.imap.connectiontimeout", "20000"); put("mail.imap.timeout", "20000")
                put("mail.imap.starttls.enable", "true"); put("mail.imap.starttls.required", "false")
                put("mail.imap.ssl.checkserveridentity", "true")
                put("mail.imaps.ssl.enable", "true"); put("mail.imaps.ssl.checkserveridentity", "true")
                put("mail.imaps.connectiontimeout", "15000"); put("mail.imaps.timeout", "15000")
            }
            val session = Session.getInstance(props)
            val secureStore = session.getStore("imaps")
            val store: Store = try {
                secureStore.connect("imap.nauta.cu", 993, account, password)
                secureStore
            } catch (_: Exception) {
                runCatching { secureStore.close() }
                session.getStore("imap").also { it.connect("imap.nauta.cu", 143, account, password) }
            }
            try {
                val inbox = store.getFolder("INBOX"); inbox.open(Folder.READ_WRITE)
                try {
                    val all = inbox.messages
                    val start = (all.size - 100).coerceAtLeast(0)
                    val found = mutableListOf<Incoming>()
                    for (message in all.drop(start)) {
                        if (!(message.subject ?: "").startsWith("[INRE]", true)) continue
                        val raw = extractText(message)
                        val data = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                        if (data.optString("recipient").equals(account, true) && data.optString("text").isNotBlank()) {
                            found += Incoming(data.optString("id", message.messageNumber.toString()),
                                data.optString("sender", message.from?.firstOrNull()?.toString().orEmpty()),
                                data.optString("senderName", "Contacto Nauta"), data.optString("text"), data.optLong("timestamp", System.currentTimeMillis()))
                            message.setFlag(Flags.Flag.SEEN, true)
                        }
                    }
                    found
                } finally { inbox.close(false) }
            } finally { store.close() }
        }
    }

    private fun extractText(message: Message): String {
        val content = message.content
        if (content is String) return content
        if (content is javax.mail.Multipart) {
            for (i in 0 until content.count) {
                val part = content.getBodyPart(i)
                if (part.isMimeType("text/plain")) return part.content?.toString().orEmpty()
            }
        }
        return ""
    }
}

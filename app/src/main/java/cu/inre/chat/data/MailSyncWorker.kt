package cu.inre.chat.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class MailSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): androidx.work.ListenableWorker.Result = withContext(Dispatchers.IO) {
        val prefs = applicationContext.getSharedPreferences("inre_local", Context.MODE_PRIVATE)
        val transport = NautaMailTransport(applicationContext)
        if (!transport.hasCredentials()) return@withContext androidx.work.ListenableWorker.Result.success()
        val receiptOutbox = JSONArray(prefs.getString("inre_receipts", "[]") ?: "[]")
        val receiptsRemaining = JSONArray()
        for (i in 0 until receiptOutbox.length()) {
            val receipt = receiptOutbox.optJSONObject(i) ?: continue
            if (transport.sendReceipt(receipt.optString("to"), receipt.optString("kind"), receipt.optString("id")).isFailure) receiptsRemaining.put(receipt)
        }
        prefs.edit().putString("inre_receipts", receiptsRemaining.toString()).apply()
        val outbox = JSONArray(prefs.getString("inre_outbox", "[]") ?: "[]")
        val remaining = JSONArray()
        val sentIds = mutableSetOf<String>()
        var sendFailed = false
        for (i in 0 until outbox.length()) {
            val item = outbox.optJSONObject(i) ?: continue
            val attachments = mutableListOf<NautaMailTransport.OutgoingAttachment>()
            val files = item.optJSONArray("attachments") ?: JSONArray()
            for (j in 0 until files.length()) {
                val f = files.optJSONObject(j) ?: continue
                runCatching { attachments.add(NautaMailTransport.OutgoingAttachment(Uri.parse(f.optString("uri")), f.optString("name", "archivo"), f.optString("mime", "application/octet-stream"))) }
            }
            val sent = transport.send(item.optString("to"), item.optString("senderName"), item.optString("text"), item.optString("id"), attachments)
            if (sent.isFailure) { remaining.put(item); sendFailed = true }
            else sentIds += item.optString("id")
        }
        prefs.edit().putString("inre_outbox", remaining.toString()).apply()
        val incomingRaw = transport.receive().getOrElse { return@withContext androidx.work.ListenableWorker.Result.retry() }
        val incoming = incomingRaw.map { item ->
            if (item.kind == "status") item else item.copy(attachments = item.attachments.map { file ->
                val auto = when {
                    file.mimeType.startsWith("image/", true) -> prefs.getBoolean("download_images_auto", true)
                    file.mimeType.startsWith("video/", true) -> prefs.getBoolean("download_videos_auto", true)
                    file.mimeType.startsWith("audio/", true) -> prefs.getBoolean("download_audio_auto", false)
                    else -> prefs.getBoolean("download_documents_auto", false)
                }
                val publicPath = if (auto && !InreStorage.isInPublicFolder(file.path)) runCatching {
                    InreStorage.saveToPublicFolder(applicationContext, file.path, file.name, file.mimeType)
                }.getOrDefault(file.path) else file.path
                file.copy(path = publicPath)
            })
        }
        try {
            val root = JSONObject(prefs.getString("lines", "{}") ?: "{}")
            val chats = JSONArray(prefs.getString("chats", "[]") ?: "[]")
            val contacts = JSONArray(prefs.getString("contacts", "[]") ?: "[]")
            val known = mutableSetOf<String>()
            root.keys().forEach { key ->
                val arr = root.optJSONArray(key) ?: JSONArray()
                for (i in 0 until arr.length()) known += arr.optJSONObject(i)?.optString("id").orEmpty()
            }
            var added = 0
            val notifications = mutableListOf<Triple<String, String, NautaMailTransport.Incoming>>()
            if (sentIds.isNotEmpty()) {
                val keys = root.keys()
                while (keys.hasNext()) {
                    val arr = root.optJSONArray(keys.next()) ?: continue
                    for (i in 0 until arr.length()) {
                        val line = arr.optJSONObject(i) ?: continue
                        if (line.optString("id") in sentIds && line.optBoolean("mine")) { line.put("status", "sent"); arr.put(i, line); added++ }
                    }
                }
            }
            incoming.forEach incomingLoop@{ item ->
                if (item.kind == "status") {
                    val keys = root.keys()
                    while (keys.hasNext()) {
                        val arr = root.optJSONArray(keys.next()) ?: continue
                        for (i in 0 until arr.length()) {
                            val line = arr.optJSONObject(i) ?: continue
                            if (line.optString("id") == item.id && line.optBoolean("mine")) {
                                line.put("status", if (item.referenceId == "read") "read" else "delivered")
                                arr.put(i, line)
                            }
                        }
                    }
                    added++
                    return@incomingLoop
                }
                val ownMessage = item.sender.equals(transport.email(), true)
                if (item.id in known) {
                    if (ownMessage) {
                        val keys = root.keys()
                        while (keys.hasNext()) {
                            val arr = root.optJSONArray(keys.next()) ?: continue
                            for (i in 0 until arr.length()) { val line = arr.optJSONObject(i) ?: continue; if (line.optString("id") == item.id && line.optBoolean("mine")) { line.put("status", "read"); arr.put(i, line) } }
                        }
                        added++
                    }
                    return@incomingLoop
                }
                val chatId = if (ownMessage) "self-${transport.email()}" else "mail-${item.sender.lowercase()}"
                var chatFound = false
                for (i in 0 until chats.length()) if (chats.optJSONObject(i)?.optString("id") == chatId) chatFound = true
                val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(item.timestamp))
                if (!chatFound) chats.put(JSONObject().put("id", chatId).put("title", if (ownMessage) "Mis notas" else item.senderName).put("email", item.sender).put("preview", item.text).put("time", time).put("group", false))
                val arr = root.optJSONArray(chatId) ?: JSONArray().also { root.put(chatId, it) }
                val attachmentJson = JSONArray().also { a -> item.attachments.forEach { f -> a.put(JSONObject().put("name", f.name).put("path", f.path).put("mime", f.mimeType)) } }
                arr.put(JSONObject().put("id", item.id).put("text", item.text).put("mine", false).put("time", time).put("status", "received").put("supportsReceipts", item.kind == "message").put("attachments", attachmentJson))
                for (i in 0 until chats.length()) {
                    val c = chats.optJSONObject(i) ?: continue
                    if (c.optString("id") == chatId) { c.put("preview", item.text).put("time", time); chats.put(i, c); break }
                }
                if (!ownMessage) {
                    val muted = (0 until chats.length()).mapNotNull { chats.optJSONObject(it) }.firstOrNull { it.optString("id") == chatId }?.optBoolean("muted", false) == true
                    if (!muted) notifications.add(Triple(chatId, item.senderName, item))
                    var contactFound = false
                    for (i in 0 until contacts.length()) if (contacts.optJSONObject(i)?.optString("email")?.equals(item.sender, true) == true) contactFound = true
                    if (!contactFound) contacts.put(JSONObject().put("id", "c-${item.sender}").put("title", item.senderName).put("email", item.sender).put("preview", item.text).put("time", time))
                    if (item.kind == "message" && item.sender.endsWith("@nauta.cu", true) && transport.sendReceipt(item.sender, "delivered", item.id).isFailure) {
                        val queued = JSONArray(prefs.getString("inre_receipts", "[]") ?: "[]")
                        queued.put(JSONObject().put("to", item.sender).put("kind", "delivered").put("id", item.id))
                        prefs.edit().putString("inre_receipts", queued.toString()).apply()
                    }
                }
                known += item.id; added++
            }
            if (added > 0) prefs.edit().putString("lines", root.toString()).putString("chats", chats.toString()).putString("contacts", contacts.toString()).apply()
            notifications.forEach { (chatId, senderName, item) ->
                InreNotifications.showIncoming(applicationContext, item.id, chatId, senderName, item.sender, item.text.ifBlank { if (item.attachments.isNotEmpty()) "📎 ${item.attachments.size} archivo(s) adjunto(s)" else "Nuevo mensaje" })
            }
            if (sendFailed) androidx.work.ListenableWorker.Result.retry() else androidx.work.ListenableWorker.Result.success()
        } catch (_: Exception) { androidx.work.ListenableWorker.Result.retry() }
    }
}

fun cancelNautaSync(context: Context) {
    WorkManager.getInstance(context).cancelUniqueWork("inre-nauta-inbox-sync")
}

fun scheduleNautaSync(context: Context) {
    val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    val request = PeriodicWorkRequestBuilder<MailSyncWorker>(15, TimeUnit.MINUTES)
        .setConstraints(constraints).build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork("inre-nauta-inbox-sync", ExistingPeriodicWorkPolicy.UPDATE, request)
}

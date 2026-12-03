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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class MailSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): androidx.work.ListenableWorker.Result = withContext(Dispatchers.IO) {
        val prefs = applicationContext.getSharedPreferences("inre_local", Context.MODE_PRIVATE)
        val transport = NautaMailTransport(applicationContext)
        if (!transport.hasCredentials()) return@withContext androidx.work.ListenableWorker.Result.success()
        val outbox = JSONArray(prefs.getString("inre_outbox", "[]") ?: "[]")
        val remaining = JSONArray()
        var sendFailed = false
        for (i in 0 until outbox.length()) {
            val item = outbox.optJSONObject(i) ?: continue
            val sent = transport.send(item.optString("to"), item.optString("senderName"), item.optString("text"), item.optString("id"))
            if (sent.isFailure) { remaining.put(item); sendFailed = true }
        }
        prefs.edit().putString("inre_outbox", remaining.toString()).apply()
        val incoming = transport.receive().getOrElse { return@withContext androidx.work.ListenableWorker.Result.retry() }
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
            incoming.forEach { item ->
                if (item.id in known) return@forEach
                val chatId = "mail-${item.sender.lowercase()}"
                var chatFound = false
                for (i in 0 until chats.length()) if (chats.optJSONObject(i)?.optString("id") == chatId) chatFound = true
                val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(item.timestamp))
                if (!chatFound) chats.put(JSONObject().put("id", chatId).put("title", item.senderName).put("email", item.sender).put("preview", item.text).put("time", time).put("group", false))
                val arr = root.optJSONArray(chatId) ?: JSONArray().also { root.put(chatId, it) }
                arr.put(JSONObject().put("id", item.id).put("text", item.text).put("mine", false).put("time", time))
                for (i in 0 until chats.length()) {
                    val c = chats.optJSONObject(i) ?: continue
                    if (c.optString("id") == chatId) { c.put("preview", item.text).put("time", time); chats.put(i, c); break }
                }
                var contactFound = false
                for (i in 0 until contacts.length()) if (contacts.optJSONObject(i)?.optString("email")?.equals(item.sender, true) == true) contactFound = true
                if (!contactFound) contacts.put(JSONObject().put("id", "c-${item.sender}").put("title", item.senderName).put("email", item.sender).put("preview", item.text).put("time", time))
                known += item.id; added++
            }
            if (added > 0) prefs.edit().putString("lines", root.toString()).putString("chats", chats.toString()).putString("contacts", contacts.toString()).apply()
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

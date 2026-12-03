package cu.inre.chat.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.media.MediaRecorder
import android.media.MediaPlayer
import android.os.Build
import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import cu.inre.chat.data.InreStorage
import java.io.File
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import cu.inre.chat.data.InreNotifications
import cu.inre.chat.data.NautaMailTransport
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ChatItem(val id: String, val title: String, val email: String, val preview: String, val time: String, val group: Boolean = false, val archived: Boolean = false, val pinned: Boolean = false, val muted: Boolean = false, val unread: Boolean = false)
private data class ChatFile(val name: String, val path: String, val mimeType: String)
private data class ChatLine(val id: String, val text: String, val mine: Boolean, val time: String, val attachments: List<ChatFile> = emptyList(), val status: String = if (mine) "pending" else "received", val supportsReceipts: Boolean = true)
private enum class MainTab { Chats, Contacts, Groups, Settings }

private data class IntroPage(
    val title: String,
    val description: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

private val InreRed = Color(0xFFE32636)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InreApp(themeMode: String, openChatId: String? = null, onOpenChatHandled: () -> Unit = {}, onThemeModeChange: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("inre_local", Context.MODE_PRIVATE) }
    val mail = remember { NautaMailTransport(context) }
    val scope = rememberCoroutineScope()
    var mailConfigured by remember { mutableStateOf(mail.hasCredentials()) }
    var mailValidated by remember { mutableStateOf(false) }
    var mailStatus by remember { mutableStateOf(if (mail.hasCredentials()) "Credenciales guardadas; pendientes de validar" else "Cuenta Nauta sin configurar") }
    var mailStatusDetail by remember { mutableStateOf("") }
    var showMailSetup by remember { mutableStateOf(false) }
    var mailPassword by remember { mutableStateOf("") }
    var mailBusy by remember { mutableStateOf(false) }
    var profileName by remember { mutableStateOf(prefs.getString("name", "") ?: "") }
    var profileEmail by remember { mutableStateOf(prefs.getString("email", "") ?: "") }
    var profileAvatarUri by remember { mutableStateOf(prefs.getString("profile_avatar_uri", null)) }
    var avatarTargetId by remember { mutableStateOf<String?>(null) }
    var downloadImagesAuto by remember { mutableStateOf(prefs.getBoolean("download_images_auto", true)) }
    var downloadVideosAuto by remember { mutableStateOf(prefs.getBoolean("download_videos_auto", true)) }
    var downloadDocumentsAuto by remember { mutableStateOf(prefs.getBoolean("download_documents_auto", false)) }
    var downloadAudioAuto by remember { mutableStateOf(prefs.getBoolean("download_audio_auto", false)) }
    var onboardingDone by remember { mutableStateOf(prefs.getBoolean("profile_ready", false)) }
    // -1 bienvenida, 0..3 presentación, 4 registro, -2 presentación completada.
    var introPage by remember { mutableIntStateOf(if (onboardingDone) -2 else -1) }
    var nameInput by remember { mutableStateOf(profileName) }
    var emailInput by remember { mutableStateOf(profileEmail) }
    var tab by remember { mutableStateOf(MainTab.Chats) }
    var selectedChat by remember { mutableStateOf<ChatItem?>(null) }
    var chats by remember { mutableStateOf(loadChats(prefs)) }
    var avatarUris by remember { mutableStateOf(chats.associate { it.id to (prefs.getString("chat_avatar_${it.id}", null) ?: "") }) }
    var contacts by remember { mutableStateOf(loadContacts(prefs)) }
    var lines by remember { mutableStateOf(loadLines(prefs)) }
    var composer by remember { mutableStateOf("") }
    var selectedAttachments by remember { mutableStateOf<List<NautaMailTransport.OutgoingAttachment>>(emptyList()) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var voiceFile by remember { mutableStateOf<File?>(null) }
    DisposableEffect(recording, recorder) {
        onDispose { if (recording) runCatching { recorder?.stop(); recorder?.release() } }
    }
    var notice by remember { mutableStateOf("") }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startVoiceRecording(context, onStarted = { r, f -> recorder = r; voiceFile = f; recording = true }, onError = { notice = it })
        else notice = "INRE necesita permiso de micrófono para grabar notas de voz."
    }
    val notificationsEnabled = remember { mutableStateOf(InreNotifications.hasPermission(context)) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsEnabled.value = granted && InreNotifications.hasPermission(context)
        if (notificationsEnabled.value) notice = "Notificaciones de INRE activadas."
        else notice = "Las notificaciones están desactivadas. Puedes habilitarlas desde los ajustes de Android."
    }
    fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            notificationsEnabled.value = InreNotifications.hasPermission(context)
            if (!notificationsEnabled.value) {
                notice = "Abriendo los ajustes de notificaciones de INRE."
                runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            } else notice = "Las notificaciones ya están activadas."
        }
    }
    fun appendPicked(uris: List<Uri>) {
        val additions = uris.map { uri ->
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val name = runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }.getOrNull() ?: "archivo"
            NautaMailTransport.OutgoingAttachment(uri, name, context.contentResolver.getType(uri) ?: "application/octet-stream")
        }
        selectedAttachments = selectedAttachments + additions
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { appendPicked(it) }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { appendPicked(it) }
    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { appendPicked(it) }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { appendPicked(it) }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val target = avatarTargetId
            if (target == null) {
                profileAvatarUri = uri.toString()
                prefs.edit().putString("profile_avatar_uri", profileAvatarUri).apply()
            } else {
                prefs.edit().putString("chat_avatar_$target", uri.toString()).apply()
                avatarUris = avatarUris.toMutableMap().apply { put(target, uri.toString()) }
            }
        }
        avatarTargetId = null
    }
    var search by remember { mutableStateOf("") }
    var showAddContact by remember { mutableStateOf(false) }
    var showCreateGroup by remember { mutableStateOf(false) }
    var dialogName by remember { mutableStateOf("") }
    var dialogEmail by remember { mutableStateOf("") }
    val introPages = remember {
        listOf(
            IntroPage("Conversaciones", "Conecta con otras personas en conversaciones individuales y grupales.", Icons.Default.ChatBubbleOutline),
            IntroPage("Comparte tus archivos", "Prepara el envío de fotografías, vídeos, notas de voz y documentos.", Icons.Default.Image),
            IntroPage("Pensado para Internet lento", "Una experiencia diseñada para conexiones inestables y operaciones pendientes.", Icons.Default.Sync),
            IntroPage("Privacidad y seguridad", "La protección de tus datos será una prioridad en cada función de INRE.", Icons.Default.Lock)
        )
    }

    fun saveAll() {
        saveChats(prefs, chats); saveContacts(prefs, contacts); saveLines(prefs, lines)
    }
    fun ensureSelfChat() {
        val own = mail.email()
        if (own.isBlank()) return
        val self = ChatItem("self-$own", "Mis notas", own, "Envíate mensajes y archivos", "")
        chats = listOf(self) + chats.filterNot { it.title == "Mis notas" }
        saveAll()
    }
    fun openContact(contact: ChatItem) {
        val existing = chats.firstOrNull { it.email.equals(contact.email, true) }
        val stable = existing ?: contact.copy(id = "mail-${contact.email.lowercase()}", preview = "Inicia una conversación", time = "")
        if (existing == null) { chats = listOf(stable) + chats; saveAll() }
        selectedChat = stable
    }
    fun updateChatItem(item: ChatItem, transform: (ChatItem) -> ChatItem) {
        chats = chats.map { if (it.id == item.id) transform(it) else it }
        saveAll()
    }
    fun deleteChat(item: ChatItem) {
        chats = chats.filterNot { it.id == item.id }
        lines = lines - item.id
        avatarUris = avatarUris - item.id
        prefs.edit().remove("chat_avatar_${item.id}").apply()
        if (selectedChat?.id == item.id) selectedChat = null
        saveAll()
        notice = "Conversación eliminada de este dispositivo."
    }
    fun deleteContact(item: ChatItem) {
        contacts = contacts.filterNot { it.id == item.id || it.email.equals(item.email, true) }
        saveAll()
        notice = "Contacto eliminado. La conversación existente no se ha borrado."
    }
    fun queueReceipt(to: String, kind: String, id: String) {
        val queue = runCatching { JSONArray(prefs.getString("inre_receipts", "[]") ?: "[]") }.getOrElse { JSONArray() }
        val exists = (0 until queue.length()).any { i -> queue.optJSONObject(i)?.optString("id") == id && queue.optJSONObject(i)?.optString("kind") == kind && queue.optJSONObject(i)?.optString("to") == to }
        if (!exists) queue.put(JSONObject().put("to", to).put("kind", kind).put("id", id))
        prefs.edit().putString("inre_receipts", queue.toString()).apply()
    }
    fun setDownloadAuto(type: String, enabled: Boolean) {
        when (type) {
            "image" -> { downloadImagesAuto = enabled; prefs.edit().putBoolean("download_images_auto", enabled).apply() }
            "video" -> { downloadVideosAuto = enabled; prefs.edit().putBoolean("download_videos_auto", enabled).apply() }
            "document" -> { downloadDocumentsAuto = enabled; prefs.edit().putBoolean("download_documents_auto", enabled).apply() }
            "audio" -> { downloadAudioAuto = enabled; prefs.edit().putBoolean("download_audio_auto", enabled).apply() }
        }
    }
    fun downloadChatFile(chatId: String, file: ChatFile) {
        if (InreStorage.isInPublicFolder(file.path)) { notice = "El archivo ya está guardado en INREchat."; return }
        scope.launch(Dispatchers.IO) {
            val result = runCatching { InreStorage.saveToPublicFolder(context, file.path, file.name, file.mimeType) }
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                result.onSuccess { newPath ->
                    lines = lines.mapValues { (_, list) -> list.map { line -> if (line.attachments.any { it.path == file.path && it.name == file.name }) line.copy(attachments = line.attachments.map { if (it.path == file.path && it.name == file.name) it.copy(path = newPath) else it }) else line } }
                    saveAll()
                    notice = "Guardado en INREchat/${InreStorage.folderFor(file.mimeType)}."
                }.onFailure { notice = "No se pudo guardar el archivo: ${it.message ?: "error de almacenamiento"}" }
            }
        }
    }
    fun syncNauta() {
        if (!mailValidated || mailBusy) return
        mailBusy = true
        scope.launch {
            val receipts = runCatching { JSONArray(prefs.getString("inre_receipts", "[]") ?: "[]") }.getOrElse { JSONArray() }
            val receiptsPending = JSONArray()
            for (i in 0 until receipts.length()) {
                val receipt = receipts.optJSONObject(i) ?: continue
                if (mail.sendReceipt(receipt.optString("to"), receipt.optString("kind"), receipt.optString("id")).isFailure) receiptsPending.put(receipt)
            }
            prefs.edit().putString("inre_receipts", receiptsPending.toString()).apply()
            val pending = runCatching { JSONArray(prefs.getString("inre_outbox", "[]") ?: "[]") }.getOrElse { JSONArray() }
            val stillPending = JSONArray()
            for (i in 0 until pending.length()) {
                val item = pending.optJSONObject(i) ?: continue
                val queuedFiles = mutableListOf<NautaMailTransport.OutgoingAttachment>()
                val filesJson = item.optJSONArray("attachments") ?: JSONArray()
                for (j in 0 until filesJson.length()) {
                    val f = filesJson.optJSONObject(j) ?: continue
                    val uri = runCatching { Uri.parse(f.optString("uri")) }.getOrNull() ?: continue
                    queuedFiles.add(NautaMailTransport.OutgoingAttachment(uri, f.optString("name", "archivo"), f.optString("mime", "application/octet-stream")))
                }
                val sent = mail.send(item.optString("to") ?: "", item.optString("senderName") ?: "", item.optString("text") ?: "", item.optString("id") ?: "", queuedFiles)
                if (sent.isFailure) stillPending.put(item)
                else {
                    val id = item.optString("id")
                    lines = lines.mapValues { (_, list) -> list.map { line -> if (line.id == id) line.copy(status = "sent") else line } }
                    saveLines(prefs, lines)
                }
            }
            prefs.edit().putString("inre_outbox", stillPending.toString()).apply()
            val result = mail.receive()
            result.onSuccess { incoming ->
                var updatedLines = lines.toMutableMap()
                var updatedChats = chats.toMutableList()
                var updatedContacts = contacts.toMutableList()
                var count = 0
                val newNotifications = mutableListOf<Triple<String, String, NautaMailTransport.Incoming>>()
                incoming.forEach { item ->
                    if (item.kind == "status") {
                        updatedLines.entries.forEach { entry ->
                            entry.setValue(entry.value.map { line -> if (line.id == item.id && line.mine) line.copy(status = if (item.referenceId == "read") "read" else "delivered") else line })
                        }
                    } else {
                        val duplicate = updatedLines.values.flatten().any { it.id == item.id }
                        val ownMessage = item.sender.equals(mail.email(), true)
                        if (duplicate && ownMessage) {
                            updatedLines.entries.forEach { entry -> entry.setValue(entry.value.map { line -> if (line.id == item.id && line.mine) line.copy(status = "read") else line }) }
                        }
                        if (!duplicate) {
                            val contact = updatedContacts.firstOrNull { it.email.equals(item.sender, true) }
                            val chatId = if (ownMessage) "self-${mail.email()}" else "mail-${item.sender.lowercase()}"
                            val chat = updatedChats.firstOrNull { it.id == chatId || (!ownMessage && it.email.equals(item.sender, true)) }
                                ?: ChatItem(chatId, if (ownMessage) "Mis notas" else (contact?.title ?: item.senderName), item.sender, item.text, SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(item.timestamp))).also { updatedChats.add(0, it) }
                            val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(item.timestamp))
                            val receivedFiles = item.attachments.map { saved ->
                                val auto = when {
                                    saved.mimeType.startsWith("image/", true) -> downloadImagesAuto
                                    saved.mimeType.startsWith("video/", true) -> downloadVideosAuto
                                    saved.mimeType.startsWith("audio/", true) -> downloadAudioAuto
                                    else -> downloadDocumentsAuto
                                }
                                val path = if (auto && !InreStorage.isInPublicFolder(saved.path)) runCatching { InreStorage.saveToPublicFolder(context, saved.path, saved.name, saved.mimeType) }.getOrDefault(saved.path) else saved.path
                                ChatFile(saved.name, path, saved.mimeType)
                            }
                            updatedLines[chat.id] = (updatedLines[chat.id] ?: emptyList()) + ChatLine(item.id, item.text, false, time, receivedFiles, supportsReceipts = item.kind == "message")
                            updatedChats.removeAll { it.id == chat.id }; updatedChats.add(0, chat.copy(preview = item.text, time = time))
                            if (!ownMessage && contact == null) updatedContacts.add(ChatItem("c-${item.sender}", item.senderName, item.sender, item.text, time))
                            if (item.kind == "message" && item.sender.endsWith("@nauta.cu", true)) {
                                scope.launch { if (mail.sendReceipt(item.sender, "delivered", item.id).isFailure) queueReceipt(item.sender, "delivered", item.id) }
                            }
                            if (!ownMessage && !chat.muted) newNotifications.add(Triple(chat.id, chat.title, item))
                            count++
                        }
                    }
                }
                lines = updatedLines; chats = updatedChats; contacts = updatedContacts
                saveAll()
                newNotifications.forEach { (chatId, senderName, item) ->
                    if (selectedChat?.id != chatId) InreNotifications.showIncoming(context, item.id, chatId, senderName, item.sender, item.text.ifBlank { if (item.attachments.isNotEmpty()) "📎 ${item.attachments.size} archivo(s) adjunto(s)" else "Nuevo mensaje" })
                }
                if (count > 0) notice = "Llegaron $count mensaje(s) nuevo(s) al buzón." else notice = "Buzón revisado. No hay mensajes nuevos."
            }.onFailure { notice = "No se pudo revisar Nauta: ${it.message ?: "comprueba conexión y contraseña"}" }
            mailBusy = false
        }
    }

    fun validateSavedAccount() {
        if (!mail.hasCredentials() || mailBusy) { showMailSetup = true; return }
        mailBusy = true
        mailValidated = false
        mailStatus = "Comprobando usuario y contraseña…"
        mailStatusDetail = "Se probarán los accesos IMAP y SMTP de Nauta."
        scope.launch {
            val result = mail.validateSavedCredentials()
            result.onSuccess { message ->
                mailValidated = true
                mailStatus = "Cuenta validada"
                mailStatusDetail = message
                mailConfigured = true
                ensureSelfChat()
                profileEmail = mail.email()
                prefs.edit().putString("email", profileEmail).apply()
                cu.inre.chat.data.scheduleNautaSync(context)
            }.onFailure { error ->
                mailValidated = false
                mailStatus = "No se pudo validar la cuenta"
                mailStatusDetail = error.message ?: "Comprueba la contraseña y la conexión."
            }
            mailBusy = false
            if (mailValidated) syncNauta()
        }
    }
    fun sendLocal() {
        val target = selectedChat ?: return
        if (recording) { notice = "Termina la grabación antes de enviar la nota de voz."; return }
        val value = composer.trim()
        val files = selectedAttachments
        if (value.isEmpty() && files.isEmpty()) return
        if (target.group) { notice = "El envío a grupos aún no está disponible; Nauta permite por ahora chats individuales."; return }
        if (!mailValidated) { showMailSetup = true; notice = "Valida tu cuenta Nauta en Ajustes antes de enviar mensajes."; return }
        val now = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val lineId = System.currentTimeMillis().toString()
        val displayFiles = files.map { ChatFile(it.name, "uri:${it.uri}", it.mimeType) }
        val displayText = value.ifBlank { "📎 ${files.size} archivo(s)" }
        val updated = lines.toMutableMap()
        updated[target.id] = (updated[target.id] ?: emptyList()) + ChatLine(lineId, displayText, true, now, displayFiles)
        lines = updated
        val current = target.copy(preview = displayText, time = now)
        chats = listOf(current) + chats.filterNot { it.id == current.id }
        saveAll(); composer = ""; selectedAttachments = emptyList()
        mailBusy = true
        notice = "Enviando mensaje y archivos al correo del contacto…"
        scope.launch {
            val result = mail.send(target.email, profileName, value, lineId, files)
            result.onSuccess {
                val changed = lines.toMutableMap(); changed[target.id] = (changed[target.id] ?: emptyList()).map { if (it.id == lineId) it.copy(status = "sent") else it }; lines = changed; saveAll()
                notice = "Correo enviado. La entrega depende del servidor del destinatario."
            }
                .onFailure {
                    val queue = runCatching { JSONArray(prefs.getString("inre_outbox", "[]") ?: "[]") }.getOrElse { JSONArray() }
                    val filesJson = JSONArray().also { a -> files.forEach { a.put(JSONObject().put("uri", it.uri.toString()).put("name", it.name).put("mime", it.mimeType)) } }
                    queue.put(JSONObject().put("id", lineId).put("to", target.email).put("senderName", profileName).put("text", value).put("attachments", filesJson))
                    prefs.edit().putString("inre_outbox", queue.toString()).apply()
                    cu.inre.chat.data.scheduleNautaSync(context)
                    notice = "Sin conexión con Nauta. El mensaje y sus archivos quedaron pendientes para reintentar."
                }
            mailBusy = false
        }
    }
    LaunchedEffect(selectedChat?.id, selectedChat?.let { lines[it.id]?.size }, mailValidated) {
        val target = selectedChat
        if (target != null && mailValidated) {
            val sentReads = runCatching { JSONArray(prefs.getString("inre_read_receipts_sent", "[]") ?: "[]") }.getOrElse { JSONArray() }
            val sentIds = (0 until sentReads.length()).map { sentReads.optString(it) }.toMutableSet()
            val unread = (lines[target.id] ?: emptyList()).filter { !it.mine && it.supportsReceipts && it.id !in sentIds && target.email.endsWith("@nauta.cu", true) }
            unread.forEach { line ->
                if (mail.sendReceipt(target.email, "read", line.id).isFailure) queueReceipt(target.email, "read", line.id)
                sentIds.add(line.id)
            }
            prefs.edit().putString("inre_read_receipts_sent", JSONArray().also { a -> sentIds.forEach { a.put(it) } }.toString()).apply()
        }
    }
    LaunchedEffect(Unit) {
        InreNotifications.ensureChannel(context)
        if (mail.hasCredentials()) validateSavedAccount()
    }
    LaunchedEffect(onboardingDone) {
        if (onboardingDone && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(openChatId, chats) {
        val requestedId = openChatId
        if (!requestedId.isNullOrBlank()) {
            val target = chats.firstOrNull { it.id == requestedId }
            if (target != null) {
                tab = MainTab.Chats
                selectedChat = target
                chats = chats.map { if (it.id == target.id) it.copy(unread = false) else it }
                saveAll()
            }
            onOpenChatHandled()
        }
    }
    LaunchedEffect(onboardingDone, mailValidated) {
        if (onboardingDone && mailValidated) {
            while (true) { syncNauta(); delay(60_000) }
        }
    }

    // InreTheme from MainActivity owns the complete light/dark color palette.
    // Do not override it here: doing so reset onSurface/onBackground and caused poor contrast.
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (!onboardingDone || introPage != -2) {
                AnimatedContent(
                    targetState = introPage,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "intro-navigation"
                ) { step ->
                    when (step) {
                        -1 -> Welcome(onTheme = onThemeModeChange, onStart = { introPage = 0 })
                        in 0..3 -> Intro(
                            page = step,
                            item = introPages[step],
                            onBack = { introPage = if (step > 0) step - 1 else -1 },
                            onNext = { introPage = if (step < 3) step + 1 else if (onboardingDone) -2 else 4 }
                        )
                        4 -> WelcomeSetup(nameInput, { nameInput = it }, emailInput, { emailInput = it }) {
                            val clean = emailInput.trim().lowercase()
                            if (nameInput.isBlank()) notice = "Escribe tu nombre visible."
                            else if (!clean.matches(Regex("^[a-z0-9._%+-]+@nauta\\.cu$"))) notice = "La cuenta principal de INRE debe ser una dirección @nauta.cu."
                            else {
                                profileName = nameInput.trim(); profileEmail = clean
                                prefs.edit().putString("name", profileName).putString("email", profileEmail).putBoolean("profile_ready", true).apply()
                                onboardingDone = true; introPage = -2
                                notice = "Perfil local creado. La cuenta todavía no ha sido verificada con Nauta."
                            }
                        }
                        else -> Welcome(onTheme = onThemeModeChange, onStart = { introPage = 0 })
                    }
                }
            } else if (selectedChat != null) {
                val target = selectedChat!!
                Column(Modifier.fillMaxSize().imePadding()) {
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selectedChat = null; notice = "" }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                        Avatar(target.title, 42, avatarUris[target.id])
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(target.title, fontWeight = FontWeight.SemiBold)
                            Text(if (target.group) "Grupo · envío aún no disponible" else target.email, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { notice = "Los detalles del contacto estarán disponibles al activar la red INRE." }) { Icon(Icons.Default.Info, "Información") }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.surfaceVariant)))) {
                        val conversation = lines[target.id] ?: emptyList()
                        if (conversation.isEmpty()) {
                            Column(Modifier.align(Alignment.Center).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Avatar(target.title, 64)
                                Spacer(Modifier.height(12.dp)); Text(target.title, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                                Text("Usa tu buzón Nauta para enviar y recibir mensajes con cualquier dirección de correo. Las respuestas externas también aparecerán aquí.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            }
                        } else {
                            val messageListState = rememberLazyListState()
                            LaunchedEffect(target.id, conversation.size) {
                                if (conversation.isNotEmpty()) messageListState.animateScrollToItem(conversation.lastIndex)
                            }
                            LazyColumn(state = messageListState, modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(conversation, key = { it.id }) { line ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.mine) Arrangement.End else Arrangement.Start) {
                                    Column(Modifier.clip(RoundedCornerShape(18.dp)).background(if (line.mine) Color(0xFF7E202B) else MaterialTheme.colorScheme.surface).padding(horizontal = 14.dp, vertical = 9.dp).widthIn(max = 290.dp)) {
                                        if (line.text.isNotBlank()) Text(line.text, color = if (line.mine) Color.White else MaterialTheme.colorScheme.onSurface)
                                        line.attachments.forEach { file ->
                                            if (file.mimeType.startsWith("audio/", true)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    VoiceNoteAttachment(file, line.mine) { notice = it }
                                                    if (!InreStorage.isInPublicFolder(file.path) && !line.mine) {
                                                        IconButton(onClick = { downloadChatFile(target.id, file) }) { Icon(Icons.Default.Download, "Guardar audio en INREchat", tint = if (line.mine) Color.White else InreRed) }
                                                    }
                                                }
                                            } else {
                                                val downloaded = InreStorage.isInPublicFolder(file.path) || file.path.startsWith("uri:")
                                                if (file.mimeType.startsWith("image/", true) || file.mimeType.startsWith("video/", true)) {
                                                    MediaAttachmentPreview(file, line.mine, downloaded,
                                                        onDownload = { downloadChatFile(target.id, file) },
                                                        onOpen = {
                                                            runCatching {
                                                                val uri = when {
                                                                    file.path.startsWith("uri:") -> Uri.parse(file.path.removePrefix("uri:"))
                                                                    file.path.startsWith("content://") -> Uri.parse(file.path)
                                                                    else -> FileProvider.getUriForFile(context, "${context.packageName}.files", File(file.path))
                                                                }
                                                                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, file.mimeType.ifBlank { "*/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                                                            }.onFailure { notice = "No se pudo abrir el archivo: ${it.message ?: "formato no compatible"}" }
                                                        })
                                                } else {
                                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 5.dp)) {
                                                        Icon(Icons.Default.Description, null, tint = if (line.mine) Color.White else InreRed, modifier = Modifier.size(16.dp))
                                                        Text(file.name, color = if (line.mine) Color.White else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall, maxLines = 2, modifier = Modifier.weight(1f).clickable {
                                                            runCatching {
                                                                val uri = if (file.path.startsWith("content://")) Uri.parse(file.path) else FileProvider.getUriForFile(context, "${context.packageName}.files", File(file.path))
                                                                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, file.mimeType.ifBlank { "*/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                                                            }.onFailure { notice = "No se pudo abrir el archivo: ${it.message ?: "formato no compatible"}" }
                                                        })
                                                        if (!downloaded && !line.mine) IconButton(onClick = { downloadChatFile(target.id, file) }) { Icon(Icons.Default.Download, "Descargar", tint = if (line.mine) Color.White else InreRed) }
                                                    }
                                                }
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.align(Alignment.End)) {
                                            Text(line.time, style = MaterialTheme.typography.labelSmall, color = if (line.mine) Color.White.copy(alpha = .76f) else MaterialTheme.colorScheme.onSurfaceVariant)
                                            if (line.mine) {
                                                Spacer(Modifier.width(4.dp))
                                                when (line.status) {
                                                    "read" -> Icon(Icons.Default.DoneAll, "Leído", tint = Color(0xFF67C8FF), modifier = Modifier.size(15.dp))
                                                    "delivered" -> Icon(Icons.Default.Check, "Recibido", tint = Color.White.copy(alpha = .85f), modifier = Modifier.size(14.dp))
                                                    else -> Icon(Icons.Default.Schedule, if (line.status == "sent") "Enviado; esperando recepción" else "Pendiente", tint = Color.White.copy(alpha = .78f), modifier = Modifier.size(14.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                    if (notice.isNotBlank()) Text(notice, modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
                    if (selectedAttachments.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${selectedAttachments.size} archivo(s): ${selectedAttachments.joinToString { it.name }.take(90)}", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 2)
                            IconButton(onClick = { selectedAttachments = emptyList() }) { Icon(Icons.Default.Close, "Quitar adjuntos") }
                        }
                    }
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { showAttachSheet = true }) { Icon(Icons.Default.AttachFile, "Adjuntar: imágenes, vídeos, documentos o audio") }
                        BasicTextField(
                            value = composer,
                            onValueChange = { composer = it },
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.background).padding(horizontal = 15.dp, vertical = 13.dp),
                            textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                            decorationBox = { inner -> if (composer.isEmpty()) Text("Mensaje", color = MaterialTheme.colorScheme.onSurfaceVariant); inner() }
                        )
                        IconButton(onClick = {
                            if (recording) {
                                val stopped = runCatching { recorder?.stop(); recorder?.release() }.isSuccess
                                recorder = null; recording = false
                                if (stopped) voiceFile?.takeIf { it.exists() && it.length() > 0L }?.let { f ->
                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)
                                    selectedAttachments = selectedAttachments + NautaMailTransport.OutgoingAttachment(uri, "Nota de voz ${System.currentTimeMillis()}.m4a", "audio/mp4")
                                    notice = "Nota de voz añadida al mensaje."
                                } else { voiceFile?.delete(); notice = "La grabación fue demasiado corta o no pudo finalizarse. Inténtalo otra vez." }
                            } else {
                                if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                    startVoiceRecording(context, onStarted = { r, f -> recorder = r; voiceFile = f; recording = true; notice = "Grabando nota de voz… Pulsa el micrófono para terminar." }, onError = { notice = it })
                                } else permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                            }
                        }) { Icon(if (recording) Icons.Default.Stop else Icons.Default.Mic, if (recording) "Detener grabación" else "Grabar nota de voz", tint = if (recording) InreRed else MaterialTheme.colorScheme.onSurfaceVariant) }
                        IconButton(onClick = { sendLocal() }) { Icon(Icons.Default.Send, "Enviar mensaje", tint = InreRed) }
                    }
                    if (showAttachSheet) {
                        ModalBottomSheet(onDismissRequest = { showAttachSheet = false }) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Adjuntar contenido", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text("Selecciona el tipo de archivo", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    AttachCategory(Icons.Default.Image, "Imágenes", Modifier.weight(1f)) { showAttachSheet = false; imagePicker.launch(arrayOf("image/*")) }
                                    AttachCategory(Icons.Default.Videocam, "Vídeos", Modifier.weight(1f)) { showAttachSheet = false; videoPicker.launch(arrayOf("video/*")) }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    AttachCategory(Icons.Default.Description, "Documentos", Modifier.weight(1f)) { showAttachSheet = false; documentPicker.launch(arrayOf("application/pdf", "text/*", "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.ms-powerpoint", "application/vnd.openxmlformats-officedocument.presentationml.presentation")) }
                                    AttachCategory(Icons.Default.AudioFile, "Audio", Modifier.weight(1f)) { showAttachSheet = false; audioPicker.launch(arrayOf("audio/*")) }
                                }
                            }
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("INRE", fontSize = 27.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp); Text("CHAT", color = InreRed, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp) }
                        IconButton(onClick = { if (!mailValidated) { if (mailConfigured) validateSavedAccount() else showMailSetup = true } else syncNauta() }) { Icon(if (mailBusy) Icons.Default.Sync else Icons.Default.Sync, "Sincronizar") }
                        Avatar(profileName, 38, profileAvatarUri)
                    }
                    if (notice.isNotBlank()) Text(notice, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
                    AnimatedContent(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        targetState = tab,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "tab"
                    ) { current ->
                        when (current) {
                            MainTab.Chats -> ChatsPage(chats, lines, search, { search = it }, { item -> selectedChat = item; updateChatItem(item) { it.copy(unread = false) } }, { tab = MainTab.Contacts },
                                { item -> avatarTargetId = item.id; avatarPicker.launch(arrayOf("image/*")) }, avatarUris,
                                { item -> updateChatItem(item) { it.copy(archived = !it.archived) } },
                                { item -> deleteChat(item) },
                                { item -> updateChatItem(item) { it.copy(pinned = !it.pinned) } },
                                { item -> updateChatItem(item) { it.copy(muted = !it.muted) } },
                                { item -> updateChatItem(item) { it.copy(unread = !it.unread) } })
                            MainTab.Contacts -> ContactsPage(contacts, search, { search = it }, { openContact(it) }, { showAddContact = true }, { deleteContact(it) })
                            MainTab.Groups -> GroupsPage(chats.filter { it.group }, { selectedChat = it }, { showCreateGroup = true })
                            MainTab.Settings -> SettingsPage(profileName, if (mailConfigured) mail.email() else profileEmail, themeMode, onThemeModeChange, mailConfigured, mailValidated, mailStatus, mailStatusDetail, mailBusy,
                            { showMailSetup = true },
                            { if (mailConfigured) validateSavedAccount() else showMailSetup = true },
                            { if (mailValidated) syncNauta() else { notice = "Primero valida tu cuenta Nauta."; if (!mailConfigured) showMailSetup = true } },
                            { notice = if (mailValidated) "Cuenta Nauta validada: ${mail.email()}." else "Estado de Nauta: $mailStatus. $mailStatusDetail" },
                            { introPage = -1 },
                            { prefs.edit().clear().apply(); mail.clearCredentials(); cu.inre.chat.data.cancelNautaSync(context); mailConfigured = false; mailValidated = false; mailStatus = "Cuenta Nauta sin configurar"; mailStatusDetail = ""; chats = emptyList(); contacts = emptyList(); lines = emptyMap(); profileName = ""; profileEmail = ""; profileAvatarUri = null; avatarUris = emptyMap(); onboardingDone = false; introPage = -1 },
                            profileAvatarUri, { avatarTargetId = null; avatarPicker.launch(arrayOf("image/*")) },
                            downloadImagesAuto, downloadVideosAuto, downloadDocumentsAuto, downloadAudioAuto, ::setDownloadAuto, notificationsEnabled.value, ::requestNotifications)
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .shadow(12.dp, RoundedCornerShape(28.dp)),
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 8.dp
                    ) {
                        NavigationBar(
                            modifier = Modifier.clip(RoundedCornerShape(28.dp)),
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            windowInsets = WindowInsets(0, 0, 0, 0)
                        ) {
                            val navColors = NavigationBarItemDefaults.colors(
                                selectedIconColor = InreRed,
                                selectedTextColor = InreRed,
                                indicatorColor = InreRed.copy(alpha = 0.12f),
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            NavigationBarItem(selected = tab == MainTab.Chats, onClick = { tab = MainTab.Chats }, icon = { Icon(Icons.Default.ChatBubble, null) }, label = { Text("Chats") }, colors = navColors)
                            NavigationBarItem(selected = tab == MainTab.Contacts, onClick = { tab = MainTab.Contacts }, icon = { Icon(Icons.Default.People, null) }, label = { Text("Contactos") }, colors = navColors)
                            NavigationBarItem(selected = tab == MainTab.Groups, onClick = { tab = MainTab.Groups }, icon = { Icon(Icons.Default.Groups, null) }, label = { Text("Grupos") }, colors = navColors)
                            NavigationBarItem(selected = tab == MainTab.Settings, onClick = { tab = MainTab.Settings }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Ajustes") }, colors = navColors)
                        }
                    }
                }
            }
    }

    if (showAddContact || showCreateGroup) {
        val isGroup = showCreateGroup
        AlertDialog(onDismissRequest = { showAddContact = false; showCreateGroup = false; dialogName = ""; dialogEmail = "" },
            title = { Text(if (isGroup) "Crear grupo" else "Añadir contacto") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(dialogName, { dialogName = it }, label = { Text(if (isGroup) "Nombre del grupo" else "Nombre visible") }, singleLine = true)
                if (!isGroup) OutlinedTextField(dialogEmail, { dialogEmail = it }, label = { Text("Correo del contacto") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), singleLine = true)
                Text(if (isGroup) "El grupo se crea localmente. La invitación y sincronización grupal requieren el protocolo INRE." else "Puedes enviarle correos desde INRE aunque utilice Gmail, Outlook, Yahoo u otro proveedor. Sus respuestas aparecerán en este chat cuando lleguen a tu buzón Nauta.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } },
            confirmButton = { TextButton(onClick = {
                val n = dialogName.trim(); val e = dialogEmail.trim().lowercase()
                if (n.isNotBlank() && (isGroup || e.matches(Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")))) {
                    if (isGroup) chats = listOf(ChatItem("g-${System.currentTimeMillis()}", n, "", "Grupo creado", "", true)) + chats
                    else contacts = listOf(ChatItem("c-${System.currentTimeMillis()}", n, e, "Contacto", "")) + contacts
                    saveAll(); showAddContact = false; showCreateGroup = false; dialogName = ""; dialogEmail = ""
                }
            }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { showAddContact = false; showCreateGroup = false }) { Text("Cancelar") } })
    }

    if (showMailSetup) {
        var accountInput by remember(showMailSetup) { mutableStateOf(if (mail.email().isNotBlank()) mail.email() else profileEmail) }
        AlertDialog(onDismissRequest = { if (!mailBusy) { showMailSetup = false; mailPassword = "" } },
            title = { Text("Cuenta de correo Nauta") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Introduce los datos de la cuenta que INRE utilizará para enviar y recibir tus mensajes.", style = MaterialTheme.typography.bodySmall)
                val accountFieldColors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    disabledTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .65f),
                    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    focusedLabelColor = MaterialTheme.colorScheme.primary,
                    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .60f),
                    cursorColor = MaterialTheme.colorScheme.primary,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                )
                OutlinedTextField(accountInput, { accountInput = it }, label = { Text("Correo Nauta") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), enabled = !mailBusy, textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface), colors = accountFieldColors)
                OutlinedTextField(mailPassword, { mailPassword = it }, label = { Text("Contraseña Nauta") }, singleLine = true, enabled = !mailBusy, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface), colors = accountFieldColors)
                if (mailBusy) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp); Text("Validando acceso a IMAP y SMTP…", style = MaterialTheme.typography.bodySmall) }
                } else if (mailStatusDetail.isNotBlank()) {
                    Text(mailStatusDetail, color = if (mailValidated) Color(0xFF23864A) else InreRed, style = MaterialTheme.typography.bodySmall)
                }
                Text("La cuenta solo se guardará si los servidores aceptan las credenciales. La contraseña se conserva cifrada en el dispositivo. Si Nauta no ofrece STARTTLS, la conexión heredada podría no estar cifrada; utiliza una contraseña exclusiva para el correo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } },
            confirmButton = { TextButton(enabled = !mailBusy, onClick = {
                val clean = accountInput.trim().lowercase()
                if (!clean.matches(Regex("^[a-z0-9._%+-]+@nauta\\.cu$")) || mailPassword.isBlank()) {
                    mailStatus = "Datos incompletos"
                    mailStatusDetail = "Introduce un correo @nauta.cu y su contraseña."
                } else {
                    mailBusy = true
                    mailValidated = false
                    mailStatus = "Comprobando credenciales…"
                    mailStatusDetail = "Conectando con los servidores de correo."
                    scope.launch {
                        val result = mail.validateCredentials(clean, mailPassword)
                        result.onSuccess { message ->
                            mail.saveCredentials(clean, mailPassword)
                            mailConfigured = true
                            mailValidated = true
                            ensureSelfChat()
                            mailStatus = "Cuenta validada"
                            mailStatusDetail = message
                            profileEmail = clean
                            prefs.edit().putString("email", clean).apply()
                            cu.inre.chat.data.scheduleNautaSync(context)
                            mailPassword = ""
                            showMailSetup = false
                            notice = "Cuenta Nauta validada correctamente."
                        }.onFailure { error ->
                            mailConfigured = mail.hasCredentials()
                            mailValidated = false
                            mailStatus = "Error de autenticación"
                            mailStatusDetail = error.message ?: "No se pudo validar la cuenta. Comprueba los datos y la conexión."
                        }
                        mailBusy = false
                        if (mailValidated) syncNauta()
                    }
                }
            }) { Text("Validar y guardar") } },
            dismissButton = { TextButton(enabled = !mailBusy, onClick = { showMailSetup = false; mailPassword = "" }) { Text("Cancelar") } })
    }
}

@Composable
private fun Welcome(
    onTheme: (String) -> Unit,
    onStart: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    var expanded by remember { mutableStateOf(false) }

    val background = if (dark) {
        Brush.verticalGradient(
            listOf(Color(0xFF25212A), Color(0xFF101114), Color(0xFF0B0C10))
        )
    } else {
        Brush.verticalGradient(
            listOf(Color(0xFFFFF5F5), Color(0xFFF5F5F8), Color(0xFFEDEFF4))
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 25.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterEnd
        ) {
            TextButton(onClick = { expanded = true }) {
                Icon(
                    Icons.Default.DarkMode,
                    contentDescription = null,
                    tint = colors.onBackground
                )
                Spacer(Modifier.width(6.dp))
                Text("Apariencia", color = colors.onBackground)
            }

            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                listOf(
                    "system" to "Automático",
                    "light" to "Claro",
                    "dark" to "Oscuro"
                ).forEach { (key, label) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            onTheme(key)
                            expanded = false
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(42.dp))

        Text(
            "INRE Chat",
            color = colors.onBackground,
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(9.dp))

        Text(
            "Conecta. Comparte. Conversa.",
            color = colors.primary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(Modifier.height(16.dp))

        Text(
            "Un espacio de comunicación creado para la comunidad INRE.",
            color = colors.onBackground.copy(alpha = 0.90f),
            fontSize = 14.sp
        )

        Spacer(Modifier.height(48.dp))

        Button(
            onClick = onStart,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(19.dp)
        ) {
            Text("Continuar", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(9.dp))
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
        }

        Spacer(Modifier.height(18.dp))

        Text(
            "INRE Chat",
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun Intro(
    page: Int,
    item: IntroPage,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás")
            }
            Spacer(Modifier.weight(1f))
            Text(
                "${page + 1} / 4",
                color = colors.secondary,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(Modifier.height(28.dp))

        IntroArtwork(item, dark)

        Spacer(Modifier.height(30.dp))

        Text(
            item.title,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = colors.onBackground
        )

        Spacer(Modifier.height(14.dp))

        Text(
            item.description,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurfaceVariant
        )

        Spacer(Modifier.height(28.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(4) { index ->
                Box(
                    modifier = Modifier
                        .width(if (index == page) 26.dp else 8.dp)
                        .height(8.dp)
                        .background(
                            if (index == page) colors.primary
                            else colors.secondary.copy(alpha = 0.30f),
                            CircleShape
                        )
                )
            }
        }

        Spacer(Modifier.height(34.dp))

        Button(
            onClick = onNext,
            modifier = Modifier
                .fillMaxWidth()
                .height(55.dp),
            shape = RoundedCornerShape(18.dp)
        ) {
            Text(
                if (page == 3) "Empezar" else "Siguiente",
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun IntroArtwork(item: IntroPage, dark: Boolean) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(32.dp)
    val top = if (dark) Color(0xFF29242D) else Color(0xFFFFF1F1)
    val bottom = if (dark) Color(0xFF191B23) else Color(0xFFF0F2F8)
    val accent = colors.primary

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(245.dp)
            .shadow(
                16.dp,
                shape,
                ambientColor = accent.copy(alpha = 0.10f),
                spotColor = accent.copy(alpha = 0.13f)
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(top, bottom)))
            .border(
                1.dp,
                colors.onSurface.copy(alpha = if (dark) 0.12f else 0.08f),
                shape
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(180.dp)
                .offset(x = 78.dp, y = (-78).dp)
                .background(accent.copy(alpha = if (dark) 0.16f else 0.10f), CircleShape)
        )

        Box(
            Modifier
                .size(130.dp)
                .offset(x = (-105).dp, y = 88.dp)
                .background(accent.copy(alpha = 0.07f), CircleShape)
        )

        Box(
            modifier = Modifier
                .size(126.dp)
                .shadow(12.dp, RoundedCornerShape(36.dp))
                .background(
                    colors.surface.copy(alpha = 0.98f),
                    RoundedCornerShape(36.dp)
                )
                .border(
                    1.dp,
                    colors.onSurface.copy(alpha = 0.08f),
                    RoundedCornerShape(36.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                item.icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(62.dp)
            )
        }

        Box(
            Modifier
                .align(Alignment.TopStart)
                .padding(start = 28.dp, top = 28.dp)
                .size(10.dp)
                .background(accent.copy(alpha = 0.55f), CircleShape)
        )

        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 34.dp, bottom = 30.dp)
                .size(16.dp)
                .background(accent.copy(alpha = 0.18f), CircleShape)
        )
    }
}

@Composable private fun WelcomeSetup(name: String, onName: (String) -> Unit, email: String, onEmail: (String) -> Unit, onContinue: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxWidth().align(Alignment.Center).padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(92.dp).clip(RoundedCornerShape(28.dp)).background(InreRed), contentAlignment = Alignment.Center) { Icon(Icons.Default.Forum, null, tint = Color.White, modifier = Modifier.size(48.dp)) }
            Spacer(Modifier.height(22.dp)); Text("INRE CHAT", fontSize = 30.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onBackground, letterSpacing = 2.sp)
            Text("Conecta. Comparte. Conversa.", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(34.dp)); Text("Tu espacio de conversación", color = MaterialTheme.colorScheme.onBackground, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text("Un mensajero pensado para Cuba, ligero y centrado en tu privacidad.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            val fieldColors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                disabledTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .65f),
                focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                focusedLabelColor = MaterialTheme.colorScheme.primary,
                unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .60f),
                cursorColor = MaterialTheme.colorScheme.primary,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline
            )
            Spacer(Modifier.height(24.dp)); OutlinedTextField(name, onName, modifier = Modifier.fillMaxWidth(), label = { Text("Nombre visible") }, singleLine = true, textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface), colors = fieldColors)
            Spacer(Modifier.height(10.dp)); OutlinedTextField(email, onEmail, modifier = Modifier.fillMaxWidth(), label = { Text("Correo Nauta (@nauta.cu)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface), colors = fieldColors)
            Spacer(Modifier.height(18.dp)); Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(17.dp)) { Text("Crear perfil local", fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(12.dp)); Text("Este paso crea un perfil en el dispositivo; todavía no verifica la cuenta ni activa el envío de mensajes.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun ChatsPage(
    chats: List<ChatItem>, lines: Map<String, List<ChatLine>>, search: String,
    onSearch: (String) -> Unit, onOpen: (ChatItem) -> Unit, onFindContacts: () -> Unit,
    onChooseAvatar: (ChatItem) -> Unit, avatarUris: Map<String, String>,
    onArchive: (ChatItem) -> Unit, onDelete: (ChatItem) -> Unit,
    onPin: (ChatItem) -> Unit, onMute: (ChatItem) -> Unit, onUnread: (ChatItem) -> Unit
) {
    var showArchived by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<ChatItem?>(null) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(search, onSearch, Modifier.fillMaxWidth(), placeholder = { Text("Buscar conversaciones") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, shape = RoundedCornerShape(16.dp))
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (showArchived) "ARCHIVADOS" else "MENSAJES", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = 1.5.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { showArchived = !showArchived }) {
                Icon(if (showArchived) Icons.Default.Forum else Icons.Default.Archive, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp)); Text(if (showArchived) "Chats" else "Archivados")
            }
        }
        val visibleChats = chats.filter { it.archived == showArchived && (it.title.contains(search, true) || it.preview.contains(search, true) || it.email.contains(search, true)) }.sortedByDescending { it.pinned }
        if (visibleChats.isEmpty()) {
            if (showArchived) EmptyState(Icons.Default.Archive, "No hay chats archivados", "Los chats que archives aparecerán aquí.", "Volver a mensajes", { showArchived = false })
            else if (chats.isEmpty()) EmptyState(Icons.Default.Forum, "Tus conversaciones empiezan aquí", "Añade un contacto para preparar tu primer chat.", "Ver contactos", onFindContacts)
            else EmptyState(Icons.Default.SearchOff, "No hay conversaciones", "Prueba otra búsqueda o revisa los chats archivados.", "Ver archivados", { showArchived = true })
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(visibleChats, key = { it.id }) { item ->
                var menuExpanded by remember(item.id) { mutableStateOf(false) }
                val lastLine = lines[item.id]?.lastOrNull()
                Box {
                    Row(Modifier.fillMaxWidth().combinedClickable(onClick = { onOpen(item) }, onLongClick = { menuExpanded = true }).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            Avatar(item.title, 52, avatarUris[item.id])
                            IconButton(onClick = { onChooseAvatar(item) }, modifier = Modifier.align(Alignment.BottomEnd).size(20.dp)) {
                                Icon(Icons.Default.Edit, "Cambiar foto de ${item.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(13.dp))
                            }
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(item.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
                                if (item.pinned) Icon(Icons.Default.PushPin, "Fijado", tint = InreRed, modifier = Modifier.size(14.dp).padding(end = 2.dp))
                                if (item.muted) Icon(Icons.Default.NotificationsOff, "Silenciado", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp).padding(end = 2.dp))
                                Text(item.time, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(item.preview, maxLines = 1, color = if (item.unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = if (item.unread) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                if (lastLine?.mine == true) {
                                    when (lastLine.status) {
                                        "read" -> Icon(Icons.Default.DoneAll, "Leído", tint = Color(0xFF2695D5), modifier = Modifier.size(16.dp))
                                        "delivered" -> Icon(Icons.Default.Check, "Recibido", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                                        else -> Icon(Icons.Default.Schedule, "Pendiente", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                                    }
                                }
                                if (item.unread) Box(Modifier.padding(start = 5.dp).size(8.dp).clip(CircleShape).background(InreRed))
                            }
                        }
                        if (item.group) Icon(Icons.Default.Groups, null, tint = InreRed, modifier = Modifier.padding(start = 8.dp))
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(text = { Text("Abrir chat") }, leadingIcon = { Icon(Icons.Default.Chat, null) }, onClick = { menuExpanded = false; onOpen(item) })
                        DropdownMenuItem(text = { Text(if (item.pinned) "Desfijar chat" else "Fijar arriba") }, leadingIcon = { Icon(Icons.Default.PushPin, null) }, onClick = { menuExpanded = false; onPin(item) })
                        DropdownMenuItem(text = { Text(if (item.unread) "Marcar como leído" else "Marcar como no leído") }, leadingIcon = { Icon(Icons.Default.MarkChatUnread, null) }, onClick = { menuExpanded = false; onUnread(item) })
                        DropdownMenuItem(text = { Text(if (item.muted) "Activar notificaciones" else "Silenciar notificaciones") }, leadingIcon = { Icon(Icons.Default.NotificationsOff, null) }, onClick = { menuExpanded = false; onMute(item) })
                        DropdownMenuItem(text = { Text(if (item.archived) "Desarchivar" else "Archivar") }, leadingIcon = { Icon(Icons.Default.Archive, null) }, onClick = { menuExpanded = false; onArchive(item) })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Eliminar conversación", color = MaterialTheme.colorScheme.error) }, leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) }, onClick = { menuExpanded = false; deleteCandidate = item })
                    }
                }
            }
        }
    }
    if (deleteCandidate != null) AlertDialog(
        onDismissRequest = { deleteCandidate = null },
        title = { Text("Eliminar conversación") },
        text = { Text("Se eliminarán de este dispositivo los mensajes y archivos asociados a «${deleteCandidate?.title}». Esta acción no puede deshacerse y no elimina los correos del buzón remoto.") },
        confirmButton = { TextButton(onClick = { deleteCandidate?.let(onDelete); deleteCandidate = null }) { Text("Eliminar", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("Cancelar") } }
    )
}
@OptIn(ExperimentalFoundationApi::class)
@Composable private fun ContactsPage(contacts: List<ChatItem>, search: String, onSearch: (String) -> Unit, onOpen: (ChatItem) -> Unit, onAdd: () -> Unit, onDelete: (ChatItem) -> Unit) {
    var deleteCandidate by remember { mutableStateOf<ChatItem?>(null) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Contactos", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); IconButton(onClick = onAdd) { Icon(Icons.Default.PersonAdd, "Añadir") } }
        OutlinedTextField(search, onSearch, Modifier.fillMaxWidth(), placeholder = { Text("Buscar contacto") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, shape = RoundedCornerShape(16.dp))
        Spacer(Modifier.height(12.dp))
        if (contacts.isEmpty()) EmptyState(Icons.Default.People, "Todavía no tienes contactos", "Añade direcciones de correo para conversar desde INRE.", "Añadir contacto", onAdd)
        else LazyColumn {
            items(contacts.filter { it.title.contains(search, true) || it.email.contains(search, true) }, key = { it.id }) { c ->
                var menuExpanded by remember(c.id) { mutableStateOf(false) }
                Box {
                    Row(Modifier.fillMaxWidth().combinedClickable(onClick = { onOpen(c) }, onLongClick = { menuExpanded = true }).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c.title, 46)
                        Column(Modifier.padding(start = 12.dp).weight(1f)) { Text(c.title, fontWeight = FontWeight.SemiBold); Text(c.email, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                        Icon(Icons.Default.MoreVert, "Opciones del contacto", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(text = { Text("Abrir conversación") }, leadingIcon = { Icon(Icons.Default.Chat, null) }, onClick = { menuExpanded = false; onOpen(c) })
                        DropdownMenuItem(text = { Text("Eliminar contacto", color = MaterialTheme.colorScheme.error) }, leadingIcon = { Icon(Icons.Default.PersonRemove, null, tint = MaterialTheme.colorScheme.error) }, onClick = { menuExpanded = false; deleteCandidate = c })
                    }
                }
            }
        }
    }
    if (deleteCandidate != null) AlertDialog(onDismissRequest = { deleteCandidate = null }, title = { Text("Eliminar contacto") }, text = { Text("¿Quieres quitar a ${deleteCandidate?.title} de tu lista de contactos? La conversación no se eliminará.") }, confirmButton = { TextButton(onClick = { deleteCandidate?.let(onDelete); deleteCandidate = null }) { Text("Eliminar", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("Cancelar") } })
}
@Composable private fun GroupsPage(groups: List<ChatItem>, onOpen: (ChatItem) -> Unit, onCreate: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Text("Grupos", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); IconButton(onClick = onCreate) { Icon(Icons.Default.Add, "Crear grupo") } }; if (groups.isEmpty()) EmptyState(Icons.Default.Groups, "Conversa en grupo", "Crea espacios para familia, amigos o compañeros.", "Crear grupo", onCreate) else LazyColumn { items(groups, key = { it.id }) { g -> Row(Modifier.fillMaxWidth().clickable { onOpen(g) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { Avatar(g.title, 48); Column(Modifier.padding(start = 12.dp)) { Text(g.title, fontWeight = FontWeight.SemiBold); Text(g.preview, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) } } } } }
}
@Composable private fun SettingsPage(
    name: String, email: String, theme: String, onTheme: (String) -> Unit,
    mailConfigured: Boolean, mailValidated: Boolean, mailStatus: String, mailStatusDetail: String, mailBusy: Boolean,
    onMailConfig: () -> Unit, onValidate: () -> Unit, onSync: () -> Unit, onInfo: () -> Unit,
    onReplayIntro: () -> Unit, onReset: () -> Unit,
    profileAvatarUri: String?, onChooseProfileAvatar: () -> Unit,
    downloadImagesAuto: Boolean, downloadVideosAuto: Boolean, downloadDocumentsAuto: Boolean, downloadAudioAuto: Boolean,
    onDownloadAuto: (String, Boolean) -> Unit,
    notificationsEnabled: Boolean, onRequestNotifications: () -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text("Ajustes", fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clickable { onChooseProfileAvatar() }) { Avatar(name, 58, profileAvatarUri) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(name, fontWeight = FontWeight.Bold)
                Text(email, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onChooseProfileAvatar) { Text("Cambiar foto") }
        }
        HorizontalDivider(Modifier.padding(vertical = 18.dp))
        Text("APARIENCIA", color = InreRed, style = MaterialTheme.typography.labelSmall, letterSpacing = 1.4.sp)
        listOf("system" to "Automática", "dark" to "Oscura", "light" to "Clara").forEach { (v, label) ->
            Row(Modifier.fillMaxWidth().clickable { onTheme(v) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f)); RadioButton(selected = theme == v, onClick = { onTheme(v) })
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Text("NOTIFICACIONES", color = InreRed, style = MaterialTheme.typography.labelSmall, letterSpacing = 1.2.sp)
        Text(if (notificationsEnabled) "Las notificaciones de mensajes están activadas." else "Permite que INRE muestre avisos en la barra superior del teléfono.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
        OutlinedButton(onClick = onRequestNotifications, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.NotificationsActive, null); Spacer(Modifier.width(8.dp)); Text(if (notificationsEnabled) "Comprobar notificaciones" else "Activar notificaciones")
        }
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Text("CUENTA DE CORREO", color = InreRed, style = MaterialTheme.typography.labelSmall, letterSpacing = 1.2.sp)
        Text("Configura el correo y la contraseña que INRE utilizará para enviar y recibir conversaciones.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Email, null, tint = InreRed)
                    Text(if (mailConfigured) "${email.ifBlank { "Cuenta Nauta" }}" else "Correo Nauta no configurado", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    if (mailBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(if (mailValidated) Icons.Default.CheckCircle else Icons.Default.ErrorOutline, null, tint = if (mailValidated) Color(0xFF23864A) else InreRed)
                }
                Text(mailStatus, color = if (mailValidated) Color(0xFF23864A) else InreRed, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                if (mailStatusDetail.isNotBlank()) Text(mailStatusDetail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = onMailConfig, modifier = Modifier.fillMaxWidth(), enabled = !mailBusy) {
                    Icon(Icons.Default.Settings, null); Spacer(Modifier.width(8.dp)); Text(if (mailConfigured) "Cambiar cuenta o contraseña" else "Configurar cuenta y contraseña")
                }
                if (mailConfigured && !mailValidated) OutlinedButton(onClick = onValidate, modifier = Modifier.fillMaxWidth(), enabled = !mailBusy) {
                    Icon(Icons.Default.CheckCircle, null); Spacer(Modifier.width(8.dp)); Text("Validar cuenta guardada")
                }
                OutlinedButton(onClick = onSync, modifier = Modifier.fillMaxWidth(), enabled = mailValidated && !mailBusy) {
                    Icon(Icons.Default.Sync, null); Spacer(Modifier.width(8.dp)); Text("Comprobar mensajes nuevos")
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("DESCARGA AUTOMÁTICA", color = InreRed, style = MaterialTheme.typography.labelSmall, letterSpacing = 1.1.sp)
        Text("Activa la descarga automática por tipo. Si está desactivada, el archivo queda disponible en el chat y se guarda en INREchat al pulsar la flecha.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
        DownloadSettingRow("Imágenes", downloadImagesAuto) { onDownloadAuto("image", it) }
        DownloadSettingRow("Vídeos", downloadVideosAuto) { onDownloadAuto("video", it) }
        DownloadSettingRow("Documentos", downloadDocumentsAuto) { onDownloadAuto("document", it) }
        DownloadSettingRow("Audio", downloadAudioAuto) { onDownloadAuto("audio", it) }
        Spacer(Modifier.height(14.dp))
        Text("PRIVACIDAD Y ALMACENAMIENTO", color = InreRed, style = MaterialTheme.typography.labelSmall, letterSpacing = 1.1.sp)
        Text("La contraseña se almacena cifrada en este dispositivo. La validación comprueba el acceso a IMAP y SMTP. Si el servidor heredado de Nauta no ofrece STARTTLS, la conexión podría no estar cifrada; utiliza una contraseña exclusiva para el correo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
        OutlinedButton(onClick = onInfo, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Info, null); Spacer(Modifier.width(8.dp)); Text("Estado de conexión") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onReplayIntro, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.AutoAwesome, null); Spacer(Modifier.width(8.dp)); Text("Volver a ver la presentación") }
        Spacer(Modifier.height(18.dp))
        TextButton(onClick = onReset, modifier = Modifier.align(Alignment.End)) { Text("Borrar datos locales y salir", color = InreRed) }
        Text("INRE Chat · Proyecto en desarrollo", modifier = Modifier.align(Alignment.CenterHorizontally), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable private fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, action: String, onAction: () -> Unit) { Column(Modifier.fillMaxWidth().padding(top = 70.dp), horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(76.dp).clip(CircleShape).background(InreRed.copy(alpha = .13f)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = InreRed, modifier = Modifier.size(34.dp)) }; Spacer(Modifier.height(18.dp)); Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp); Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp)); Button(onClick = onAction, shape = RoundedCornerShape(14.dp)) { Text(action) } } }
@Composable private fun Avatar(label: String, size: Int, imageUri: String? = null) {
    val letter = label.trim().firstOrNull()?.uppercase() ?: "I"
    Box(Modifier.size(size.dp).clip(CircleShape).background(Brush.linearGradient(listOf(InreRed, Color(0xFF681D2A)))), contentAlignment = Alignment.Center) {
        if (!imageUri.isNullOrBlank()) AsyncImage(model = imageUri, contentDescription = "Foto de perfil de $label", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(letter, color = Color.White, fontSize = (size / 2.3).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable private fun DownloadSettingRow(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}

@Composable private fun MediaAttachmentPreview(
    file: ChatFile, mine: Boolean, downloaded: Boolean, onDownload: () -> Unit, onOpen: () -> Unit
) {
    val isVideo = file.mimeType.startsWith("video/", true)
    var videoFrame by remember(file.path) { mutableStateOf<Bitmap?>(null) }
    val context = LocalContext.current
    LaunchedEffect(file.path, isVideo, downloaded) {
        if (isVideo && downloaded) {
            videoFrame = withContext(Dispatchers.IO) {
                runCatching {
                    val retriever = MediaMetadataRetriever()
                    try {
                        when {
                            file.path.startsWith("uri:") -> retriever.setDataSource(context, Uri.parse(file.path.removePrefix("uri:")))
                            file.path.startsWith("content://") -> retriever.setDataSource(context, Uri.parse(file.path))
                            else -> retriever.setDataSource(file.path)
                        }
                        retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } finally { retriever.release() }
                }.getOrNull()
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 7.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 74.dp, max = 210.dp).clip(RoundedCornerShape(13.dp)).background(if (mine) Color.White.copy(alpha = .10f) else MaterialTheme.colorScheme.surfaceVariant).clickable(enabled = downloaded) { onOpen() }, contentAlignment = Alignment.Center) {
            if (!downloaded) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
                    Icon(if (isVideo) Icons.Default.Videocam else Icons.Default.Image, null, tint = if (mine) Color.White else InreRed, modifier = Modifier.size(30.dp))
                    Text(if (isVideo) "Vídeo pendiente de descarga" else "Imagen pendiente de descarga", color = if (mine) Color.White else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall)
                    Text(file.name, color = if (mine) Color.White.copy(alpha = .8f) else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    Text("↓ Descargar", color = if (mine) Color.White else InreRed, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clickable { onDownload() }.padding(top = 4.dp))
                }
            } else if (isVideo) {
                if (videoFrame != null) Image(videoFrame!!.asImageBitmap(), contentDescription = "Vista previa de ${file.name}", modifier = Modifier.fillMaxWidth().heightIn(max = 210.dp), contentScale = ContentScale.Crop)
                else Icon(Icons.Default.Videocam, null, tint = if (mine) Color.White else InreRed, modifier = Modifier.size(40.dp))
                Box(Modifier.align(Alignment.Center).size(46.dp).clip(CircleShape).background(Color.Black.copy(alpha = .58f)), contentAlignment = Alignment.Center) { Icon(Icons.Default.PlayArrow, "Reproducir vídeo", tint = Color.White, modifier = Modifier.size(32.dp)) }
            } else {
                AsyncImage(model = when { file.path.startsWith("uri:") -> Uri.parse(file.path.removePrefix("uri:")); file.path.startsWith("content://") -> Uri.parse(file.path); else -> File(file.path) }, contentDescription = "Vista previa de ${file.name}", modifier = Modifier.fillMaxWidth().heightIn(max = 210.dp), contentScale = ContentScale.Crop)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(file.name, color = if (mine) Color.White.copy(alpha = .86f) else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.weight(1f))
            if (!downloaded) IconButton(onClick = onDownload) { Icon(Icons.Default.Download, "Descargar ${file.name}", tint = if (mine) Color.White else InreRed) }
            else if (isVideo) Text("Tocar para reproducir", color = if (mine) Color.White else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun VoiceNoteAttachment(file: ChatFile, mine: Boolean, onError: (String) -> Unit) {
    val context = LocalContext.current
    var player by remember(file.path) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(file.path) { mutableStateOf(false) }
    DisposableEffect(file.path) { onDispose { runCatching { player?.release() }; player = null } }
    Row(
        modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(14.dp))
            .background(if (mine) Color.White.copy(alpha = .12f) else MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = {
            if (playing) {
                runCatching { player?.pause() }
                playing = false
            } else {
                runCatching {
                    player?.release()
                    val uri = when {
                        file.path.startsWith("uri:") -> Uri.parse(file.path.removePrefix("uri:"))
                        file.path.startsWith("content://") -> Uri.parse(file.path)
                        else -> FileProvider.getUriForFile(context, "${context.packageName}.files", File(file.path))
                    }
                    val mp = MediaPlayer()
                    mp.setDataSource(context, uri)
                    mp.setOnPreparedListener { it.start(); playing = true }
                    mp.setOnCompletionListener { playing = false; runCatching { it.release() }; player = null }
                    mp.setOnErrorListener { mpError, _, _ -> playing = false; runCatching { mpError.release() }; player = null; onError("No se pudo reproducir esta nota de voz."); true }
                    player = mp
                    mp.prepareAsync()
                }.onFailure { onError("No se pudo reproducir la nota de voz: ${it.message ?: "archivo no disponible"}") }
            }
        }, modifier = Modifier.size(38.dp)) {
            Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pausar nota de voz" else "Reproducir nota de voz", tint = if (mine) Color.White else InreRed)
        }
        Icon(Icons.Default.GraphicEq, null, tint = if (mine) Color.White.copy(alpha = .9f) else InreRed, modifier = Modifier.padding(horizontal = 4.dp))
        Text("Nota de voz", color = if (mine) Color.White else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun AttachCategory(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(modifier = modifier.height(92.dp).clickable(onClick = onClick), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, tint = InreRed, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(7.dp))
            Text(label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
        }
    }
}

private fun startVoiceRecording(context: Context, onStarted: (MediaRecorder, File) -> Unit, onError: (String) -> Unit) {
    val folder = File(context.filesDir, "voice_notes").apply { mkdirs() }
    val file = File(folder, "inre_voice_${System.currentTimeMillis()}.m4a")
    val media = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
    runCatching {
        media.setAudioSource(MediaRecorder.AudioSource.MIC)
        media.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        media.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        media.setAudioEncodingBitRate(96000)
        media.setAudioSamplingRate(44100)
        media.setOutputFile(file.absolutePath)
        media.prepare()
        media.start()
        onStarted(media, file)
    }.onFailure { runCatching { media.release() }; file.delete(); onError("No se pudo iniciar la grabación: ${it.message ?: "comprueba el micrófono"}") }
}

private fun loadChats(p: android.content.SharedPreferences): List<ChatItem> = runCatching { val a = JSONArray(p.getString("chats", "[]")); (0 until a.length()).map { val o = a.getJSONObject(it); ChatItem(o.getString("id"), o.getString("title"), o.optString("email") ?: "", o.optString("preview") ?: "", o.optString("time") ?: "", o.optBoolean("group"), o.optBoolean("archived"), o.optBoolean("pinned"), o.optBoolean("muted"), o.optBoolean("unread")) } }.getOrDefault(emptyList())
private fun loadContacts(p: android.content.SharedPreferences): List<ChatItem> = runCatching { val a = JSONArray(p.getString("contacts", "[]")); (0 until a.length()).map { val o = a.getJSONObject(it); ChatItem(o.getString("id"), o.getString("title"), o.getString("email"), o.optString("preview") ?: "", o.optString("time") ?: "") } }.getOrDefault(emptyList())
private fun loadLines(p: android.content.SharedPreferences): Map<String, List<ChatLine>> = runCatching { val root = JSONObject(p.getString("lines", "{}")); root.keys().asSequence().associateWith { k -> val a = root.getJSONArray(k); (0 until a.length()).map { i -> val o = a.getJSONObject(i); ChatLine(o.getString("id"), o.getString("text"), o.getBoolean("mine"), o.getString("time"), (o.optJSONArray("attachments") ?: JSONArray()).let { a -> (0 until a.length()).map { j -> a.getJSONObject(j).let { f -> ChatFile(f.optString("name"), f.optString("path"), f.optString("mime")) } } }, o.optString("status", if (o.optBoolean("mine")) "pending" else "received"), o.optBoolean("supportsReceipts", true)) } } }.getOrDefault(emptyMap())
private fun saveChats(p: android.content.SharedPreferences, items: List<ChatItem>) { val a = JSONArray(); items.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("email", it.email).put("preview", it.preview).put("time", it.time).put("group", it.group).put("archived", it.archived).put("pinned", it.pinned).put("muted", it.muted).put("unread", it.unread)) }; p.edit().putString("chats", a.toString()).apply() }
private fun saveContacts(p: android.content.SharedPreferences, items: List<ChatItem>) { val a = JSONArray(); items.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("email", it.email).put("preview", it.preview).put("time", it.time)) }; p.edit().putString("contacts", a.toString()).apply() }
private fun saveLines(p: android.content.SharedPreferences, items: Map<String, List<ChatLine>>) { val root = JSONObject(); items.forEach { (k, v) -> val a = JSONArray(); v.forEach { a.put(JSONObject().put("id", it.id).put("text", it.text).put("mine", it.mine).put("time", it.time).put("status", it.status).put("supportsReceipts", it.supportsReceipts).put("attachments", JSONArray().also { files -> it.attachments.forEach { f -> files.put(JSONObject().put("name", f.name).put("path", f.path).put("mime", f.mimeType)) } })) }; root.put(k, a) }; p.edit().putString("lines", root.toString()).apply() }

package cu.inre.chat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import cu.inre.chat.data.PreferencesRepository
import cu.inre.chat.ui.InreApp
import cu.inre.chat.ui.theme.InreTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import cu.inre.chat.data.InreNotifications
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    companion object { const val EXTRA_OPEN_CHAT_ID = "inre_open_chat_id" }
    private var notificationChatId by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        notificationChatId = intent.getStringExtra(EXTRA_OPEN_CHAT_ID)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        notificationChatId = intent?.getStringExtra(EXTRA_OPEN_CHAT_ID)
        InreNotifications.ensureChannel(applicationContext)
        val preferences = PreferencesRepository(applicationContext)
        setContent {
            val themeMode by preferences.themeMode.collectAsState(initial = "system")
            InreTheme(themeMode) {
                InreApp(themeMode, openChatId = notificationChatId, onOpenChatHandled = { notificationChatId = null }, onThemeModeChange = { mode ->
                    MainScope().launch { preferences.setThemeMode(mode) }
                })
            }
        }
    }
}

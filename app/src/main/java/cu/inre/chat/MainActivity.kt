package cu.inre.chat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import cu.inre.chat.data.PreferencesRepository
import cu.inre.chat.ui.InreApp
import cu.inre.chat.ui.theme.InreTheme
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = PreferencesRepository(applicationContext)
        setContent {
            val themeMode by preferences.themeMode.collectAsState(initial = "system")
            InreTheme(themeMode) {
                InreApp(themeMode, onThemeModeChange = { mode ->
                    MainScope().launch { preferences.setThemeMode(mode) }
                })
            }
        }
    }
}

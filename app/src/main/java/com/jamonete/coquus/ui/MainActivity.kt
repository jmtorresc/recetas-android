package com.jamonete.coquus.ui

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jamonete.coquus.AppGraph
import com.jamonete.coquus.R
import com.jamonete.coquus.RecetasApplication
import com.jamonete.coquus.data.Appearance
import com.jamonete.coquus.data.Session
import com.jamonete.coquus.data.TimerAlarms
import com.jamonete.coquus.ui.login.LoginScreen
import com.jamonete.coquus.ui.theme.RecetasTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** La única actividad. La pantalla de arranque sigue hasta saber si hay sesión y con qué tema se pinta. */
class MainActivity : ComponentActivity() {
    private val shortcuts = MutableSharedFlow<Shortcut>(extraBufferCapacity = 1)
    private val cooking = MutableStateFlow<CookRoute?>(null)
    private var escaping = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val graph = (application as RecetasApplication).graph
        installSplashScreen().setKeepOnScreenCondition {
            graph.session.state.value == Session.State.Loading || graph.appearance.value == null
        }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Con algo enfocado, Compose se quedaría con Esc para quitarle el foco: se mira antes
        val keys = Modifier.onPreviewKeyEvent { it.key == Key.Escape && onEscape(it.nativeKeyEvent) }
        setContent { RecetasApp(graph, shortcuts, cooking, keys) }
        // Al girar vuelve a llegar el mismo, y ya se ha atendido
        if (savedInstanceState == null) showTimer(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        showTimer(intent)
    }

    /** Desde la notificación de un temporizador se va a su receta, por su paso. */
    private fun showTimer(intent: Intent) {
        val recipe = intent.getStringExtra(TimerAlarms.EXTRA_RECIPE) ?: return
        cooking.value = CookRoute(recipe, intent.getIntExtra(TimerAlarms.EXTRA_STEP, 0))
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        val shortcut = SHORTCUTS.find { it.key == keyCode }?.shortcut
        if (shortcut == null || !event.isCtrlPressed) return super.onKeyShortcut(keyCode, event)
        shortcuts.tryEmit(shortcut)
        return true
    }

    /**
     * Esc es como Atrás. Tiene que haberse pulsado aquí: si estaba cerrando un menú, que es otra ventana,
     * aquí solo llega el final.
     */
    private fun onEscape(event: KeyEvent): Boolean {
        val released = escaping && event.action == KeyEvent.ACTION_UP && !event.isCanceled
        escaping = event.action == KeyEvent.ACTION_DOWN
        // En el inicio no hay a dónde volver, y Esc no tiene que cerrar la aplicación
        if (released && onBackPressedDispatcher.hasEnabledCallbacks()) onBackPressedDispatcher.onBackPressed()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) onEscape(event) else super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) onEscape(event) else super.onKeyUp(keyCode, event)

    /** La lista que enseña Android con Meta + /. */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        val items = SHORTCUTS.map { KeyboardShortcutInfo(getString(it.label), it.key, KeyEvent.META_CTRL_ON) }
        data += KeyboardShortcutGroup(getString(R.string.app_name), items)
    }

    private class KeyShortcut(val key: Int, val shortcut: Shortcut, @param:StringRes val label: Int)

    private companion object {
        val SHORTCUTS = listOf(
            KeyShortcut(KeyEvent.KEYCODE_F, Shortcut.Search, R.string.search),
            KeyShortcut(KeyEvent.KEYCODE_N, Shortcut.New, R.string.new_recipe),
            KeyShortcut(KeyEvent.KEYCODE_S, Shortcut.Save, R.string.save),
            KeyShortcut(KeyEvent.KEYCODE_1, Shortcut.Home, R.string.nav_home),
            KeyShortcut(KeyEvent.KEYCODE_2, Shortcut.Recipes, R.string.nav_recipes),
            KeyShortcut(KeyEvent.KEYCODE_3, Shortcut.Favorites, R.string.nav_favorites),
            KeyShortcut(KeyEvent.KEYCODE_4, Shortcut.Account, R.string.nav_account)
        )
    }
}

@Composable
private fun RecetasApp(graph: AppGraph, shortcuts: Flow<Shortcut>, cooking: MutableStateFlow<CookRoute?>, modifier: Modifier) {
    val session by graph.session.state.collectAsStateWithLifecycle()
    val appearance by graph.appearance.collectAsStateWithLifecycle()
    RecetasTheme(appearance ?: Appearance()) {
        Surface(modifier.fillMaxSize()) {
            when (val current = session) {
                Session.State.Loading -> Unit
                is Session.State.SignedOut -> LoginScreen(graph, current.expired)
                is Session.State.SignedIn -> MainScreen(graph, current.config, shortcuts, cooking)
            }
        }
    }
}

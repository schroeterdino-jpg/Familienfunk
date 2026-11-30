package de.familienfunk.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf

class MainActivity : ComponentActivity() {
    private val zielChat: MutableState<String?> = mutableStateOf(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Hinweise.kanaeleAnlegen(this)
        zielChat.value = intent?.getStringExtra("chat")
        FunkService.starte(this)
        setContent { Thema { FunkApp(zielChat) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        zielChat.value = intent.getStringExtra("chat")
    }
}

/** Nur der Funk-Bildschirm – erscheint auch über dem Sperrbildschirm */
class FunkActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        FunkService.starte(this)
        setContent { Thema { FunkBildschirm(zurueck = { finish() }) } }
    }
}

/** Videoanruf – erscheint auch über dem Sperrbildschirm */
class AnrufActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { Thema { AnrufBildschirm(fertig = { finish() }) } }
    }
}

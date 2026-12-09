package it.ron1n.tv

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import it.ron1n.tv.ui.RonTvRoot
import it.ron1n.tv.ui.theme.DpadSignal
import it.ron1n.tv.ui.theme.RonTvTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RonTvTheme {
                RonTvRoot()
            }
        }
        // Lo sfondo lo disegna Compose: lo sfondo della finestra sarebbe una passata a tutto schermo in più.
        window.setBackgroundDrawable(null)
    }

    override fun onResume() {
        super.onResume()
        graph.registerInForeground()
        graph.configServer.startSafely()
    }

    override fun onPause() {
        super.onPause()
        graph.configServer.stopSafely()
    }

    // Le frecce del telecomando guidano l'inclinazione della card a fuoco.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> DpadSignal.push(-1, 0)
                KeyEvent.KEYCODE_DPAD_RIGHT -> DpadSignal.push(1, 0)
                KeyEvent.KEYCODE_DPAD_UP -> DpadSignal.push(0, -1)
                KeyEvent.KEYCODE_DPAD_DOWN -> DpadSignal.push(0, 1)
            }
        }
        return super.dispatchKeyEvent(event)
    }
}

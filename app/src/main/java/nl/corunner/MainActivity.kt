package nl.corunner

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.wear.ambient.AmbientLifecycleObserver
import nl.corunner.ui.CorunnerApp

class MainActivity : ComponentActivity() {
    private val ambient = mutableStateOf(false)

    /** De startknop van de tegel; blijft staan tot het beginscherm er iets mee deed. */
    private val start = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) start.value = intent.hasExtra(START)
        lifecycle.addObserver(
            AmbientLifecycleObserver(this, object : AmbientLifecycleObserver.AmbientLifecycleCallback {
                override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
                    ambient.value = true
                }

                override fun onExitAmbient() {
                    ambient.value = false
                }
            }),
        )
        setContent { CorunnerApp(isAmbient = ambient.value, start = start) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra(START)) start.value = true
    }

    companion object {
        const val START = "start"
    }
}

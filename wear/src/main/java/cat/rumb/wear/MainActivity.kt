package cat.rumb.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.wear.ambient.AmbientLifecycleObserver
import androidx.wear.compose.material3.MaterialTheme
import cat.rumb.wear.ui.RumbWatch

class MainActivity : ComponentActivity() {
    private var ambient by mutableStateOf(false)
    private var minute by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycle.addObserver(AmbientLifecycleObserver(this, object : AmbientLifecycleObserver.AmbientLifecycleCallback {
            override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
                minute = System.currentTimeMillis()
                ambient = true
            }

            override fun onUpdateAmbient() {
                minute = System.currentTimeMillis()
            }

            override fun onExitAmbient() {
                ambient = false
            }
        }))
        setContent { MaterialTheme { RumbWatch(ambient, minute) } }
    }
}

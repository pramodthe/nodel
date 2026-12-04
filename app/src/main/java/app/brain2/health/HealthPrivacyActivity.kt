package app.brain2.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.brain2.core.ui.Brain2Theme

/** Shown by Health Connect when the user asks how Brain2 uses their health data. */
class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Brain2Theme {
                Surface {
                    Column(Modifier.systemBarsPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("How Brain2 uses your health data", style = MaterialTheme.typography.headlineSmall)
                        Text("Brain2 reads your steps, active calories, workouts and weight from Health Connect to show what you burned " +
                            "each day next to what you ate, and to answer questions like \"how many steps today?\".")
                        Text("It only reads. These numbers stay on this phone: they are never sent to the cloud, never shared, " +
                            "and Delete everything in Brain2 removes Brain2's copy.")
                        Text("Meal photos are the one exception: when you log a meal from a photo, the photo (only the photo) " +
                            "is sent to the cloud model to estimate its calories, and only if you saved your own key. Each one is listed in Brain2's privacy ledger.")
                        Button(onClick = { finish() }) { Text("Close") }
                    }
                }
            }
        }
    }
}

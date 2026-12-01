package io.github.bags156.dailyfacts.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bags156.dailyfacts.ui.DailyTheme
import io.github.bags156.dailyfacts.ui.InkButton
import io.github.bags156.dailyfacts.ui.LocalInk

/** Shown by Health Connect when you ask how this app uses health data. */
class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DailyTheme {
                Surface(Modifier.fillMaxSize(), color = LocalInk.current.bg) {
                    Column(Modifier.safeDrawingPadding().padding(24.dp).verticalScroll(rememberScrollState())) {
                        Text("How Daily Facts uses health data", fontSize = 28.sp, fontWeight = FontWeight.Black, lineHeight = 32.sp)
                        Text(
                            "\nDaily Facts only READS from Health Connect: your daily step totals, so the step row on " +
                                "your day fills itself in, and, if you turn it on, your nightly sleep, so the Health tab can " +
                                "notice short nights. It writes nothing to Health Connect.\n\n" +
                                "Everything stays in this app's private storage on this phone. The app has no account, " +
                                "no cloud service and no analytics, and its AI runs on the phone.\n\n" +
                                "You can remove access at any time in Health Connect.",
                            fontSize = 17.sp,
                            lineHeight = 25.sp,
                        )
                        InkButton("Close", onClick = { finish() }, modifier = Modifier.padding(top = 24.dp))
                    }
                }
            }
        }
    }
}

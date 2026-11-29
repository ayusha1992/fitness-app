package com.healthcoach.ircoach.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.healthcoach.ircoach.ui.CoachTheme

/** Shown by Health Connect when the user asks why this app wants health data. */
class PrivacyRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CoachTheme {
                Column(Modifier.padding(24.dp)) {
                    Text("Why IR Coach reads your health data", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                    Text(
                        "\nIR Coach reads steps, active calories, workouts, sleep, resting heart rate and weight from Health Connect " +
                            "to adjust your daily calorie, protein and water targets and to coach you. It only reads; it never writes or " +
                            "shares this data. It stays on your phone, and you can revoke access any time in Health Connect.",
                    )
                }
            }
        }
    }
}

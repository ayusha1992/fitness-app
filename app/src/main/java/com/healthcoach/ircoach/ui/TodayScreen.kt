package com.healthcoach.ircoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.healthcoach.ircoach.coach.Mind
import com.healthcoach.ircoach.coach.TodayState

@Composable
private fun Panel(title: String, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, CoachColors.Outline),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = CoachColors.Ink)
            content()
        }
    }
}

@Composable
private fun Bar(label: String, value: Double, target: Int, unit: String, color: Color = CoachColors.Green) {
    val frac = if (target > 0) (value / target).toFloat().coerceIn(0f, 1f) else 0f
    Column(
        Modifier.semantics { contentDescription = "$label ${value.toInt()} of $target $unit" },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = CoachColors.Ink)
            Text("${value.toInt()} / $target $unit", style = MaterialTheme.typography.bodyMedium, color = CoachColors.InkMuted)
        }
        LinearProgressIndicator(
            progress = { frac }, Modifier.fillMaxWidth().heightIn(min = 8.dp),
            color = color, trackColor = CoachColors.Mint,
        )
    }
}

@Composable
fun TodayScreen(vm: TodayViewModel, deviceConnected: Boolean, modifier: Modifier = Modifier) {
    val st by vm.state.collectAsState()
    val syncing by vm.syncing.collectAsState()
    val note by vm.syncNote.collectAsState()
    LaunchedEffect(Unit) { vm.syncDevice() }
    val s = st ?: return

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Today", style = MaterialTheme.typography.headlineSmall, color = CoachColors.Ink)

        Card(
            Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = CoachColors.Mint),
        ) { Text(s.motivation, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge, color = CoachColors.GreenDark) }

        Panel("Nutrition") {
            Bar("Calories", s.eatenKcal.toDouble(), s.targets.kcal, "kcal")
            Bar("Protein", s.eaten.proteinG, s.targets.proteinG, "g")
            Bar("Carbs", s.eaten.carbsG, s.targets.carbsG, "g", CoachColors.Amber)
            Bar("Fat", s.eaten.fatG, s.targets.fatG, "g", CoachColors.Amber)
            Bar("Fibre", s.eaten.fibreG, s.targets.fibreG, "g")
            Text(
                com.healthcoach.ircoach.coach.Nutrition.remainingText(s.remaining),
                style = MaterialTheme.typography.bodyMedium, color = CoachColors.InkMuted,
            )
            Text("Snap meals in the Coach tab to fill these in.", style = MaterialTheme.typography.bodySmall, color = CoachColors.InkMuted)
        }

        Panel("Next meal") {
            Text(s.next.text, style = MaterialTheme.typography.bodyLarge, color = CoachColors.Ink)
        }

        Panel("Water") {
            Bar("Hydration", s.waterMl.toDouble(), s.targets.waterMl, "ml", Color(0xFF3B8FD9))
            Text(s.hydrationNote, style = MaterialTheme.typography.bodyMedium, color = CoachColors.InkMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    { vm.addWater(250) }, Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = CoachColors.Mint, contentColor = CoachColors.GreenDark),
                ) { Text("+250 ml") }
                FilledTonalButton(
                    { vm.addWater(500) }, Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = CoachColors.Mint, contentColor = CoachColors.GreenDark),
                ) { Text("+500 ml") }
                TextButton({ vm.undoWater() }, Modifier.heightIn(min = 48.dp)) { Text("Undo", color = CoachColors.InkMuted) }
            }
        }

        Panel("Fitness device") {
            val a = s.activity
            if (!deviceConnected) {
                Text("Connect a watch, band or scale in Settings to see steps, workouts and sleep here.", color = CoachColors.InkMuted)
            } else if (a == null) {
                Text(note ?: "Waiting for data from Health Connect…", color = CoachColors.InkMuted)
            } else {
                Text("👟 ${a.steps} steps   🔥 ${a.activeKcal} active kcal", style = MaterialTheme.typography.bodyLarge, color = CoachColors.Ink)
                Text(
                    "🏋️ ${a.workoutMinutes} min exercise   😴 ${a.sleepMinutes / 60}h ${a.sleepMinutes % 60}m sleep" +
                        (a.restingHr?.let { "   ❤️ $it bpm resting" } ?: ""),
                    style = MaterialTheme.typography.bodyLarge, color = CoachColors.Ink,
                )
                if (a.activeKcal >= 100) Text(
                    "Today's goals include a small boost for your activity.",
                    style = MaterialTheme.typography.bodySmall, color = CoachColors.InkMuted,
                )
            }
            if (deviceConnected) OutlinedButton({ vm.syncDevice() }, enabled = !syncing, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (syncing) "Syncing…" else "Sync now")
            }
        }

        Panel("How are you feeling?") {
            if (s.lastMood != null) {
                Text("Checked in today: ${Mind.MOOD_LABELS[s.lastMood - 1]}", color = CoachColors.InkMuted)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Mind.MOOD_LABELS.forEachIndexed { i, label ->
                    Button(
                        { vm.mood(i + 1) },
                        Modifier.weight(1f).heightIn(min = 48.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CoachColors.Mint, contentColor = CoachColors.GreenDark),
                    ) { Text(label.substringBefore(' '), style = MaterialTheme.typography.titleLarge) }
                }
            }
            Text("The coach replies in the Coach tab.", style = MaterialTheme.typography.bodySmall, color = CoachColors.InkMuted)
        }
    }
}

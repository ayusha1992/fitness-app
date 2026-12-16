package com.gluvanta.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.gluvanta.app.data.Access
import com.gluvanta.app.data.Plan
import com.gluvanta.app.data.Subscription

fun openUrl(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Free yoga suggestions. Always available, never behind the paywall. */
@Composable
fun YogaCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Card(
        modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = CoachColors.MintSoft),
        border = BorderStroke(1.dp, CoachColors.Outline),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Free yoga, always 🧘", style = MaterialTheme.typography.titleMedium, color = CoachColors.Ink)
            Text(
                "A few minutes of yoga eases stress and helps sleep. Yoga nidra opens on YouTube.",
                style = MaterialTheme.typography.bodyMedium, color = CoachColors.InkMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ openUrl(ctx, Subscription.YOGA_URL) }) { Text("Yoga") }
                OutlinedButton({ openUrl(ctx, Subscription.YOGA_NIDRA_URL) }) { Text("Yoga nidra") }
            }
        }
    }
}

@Composable
fun PaywallScreen(access: Access, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Gluvanta Premium", style = MaterialTheme.typography.headlineSmall, color = CoachColors.Ink)
        Text(
            when (access) {
                is Access.Trial -> "Free trial: ${access.daysLeft} of ${Subscription.TRIAL_DAYS} days left. Subscribe any time."
                is Access.Subscribed -> "You're subscribed (${access.plan.label.lowercase()})."
                Access.Expired -> "Your ${Subscription.TRIAL_DAYS}-day free trial has ended. Subscribe to keep using the AI coach."
            },
            style = MaterialTheme.typography.bodyLarge, color = CoachColors.InkMuted,
        )
        Plan.values().forEach { plan ->
            Card(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, CoachColors.Outline),
            ) {
                Row(Modifier.padding(16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text(plan.label, style = MaterialTheme.typography.titleMedium, color = CoachColors.Ink)
                        Text("${plan.price} / ${plan.period}", color = CoachColors.InkMuted)
                    }
                    Button({
                        // Real purchase flow (Google Play Billing) needs Play Console products; see README.
                        Toast.makeText(ctx, "Purchases open once the app is published on Google Play.", Toast.LENGTH_LONG).show()
                    }) { Text("Choose") }
                }
            }
        }
        YogaCard()
    }
}

package com.gluvanta.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gluvanta.app.data.Settings
import com.gluvanta.app.reminders.Reminders
import com.gluvanta.app.ui.ChatScreen
import com.gluvanta.app.ui.ChatViewModel
import com.gluvanta.app.ui.CoachColors
import com.gluvanta.app.ui.CoachTheme
import com.gluvanta.app.ui.PaywallScreen
import com.gluvanta.app.ui.ProgressScreen
import com.gluvanta.app.ui.SettingsScreen
import com.gluvanta.app.ui.TodayScreen
import com.gluvanta.app.ui.TodayViewModel
import kotlinx.coroutines.flow.MutableSharedFlow

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Reminders.createChannel(this)
        Reminders.scheduleAll(this)
        // New users land on the Coach tab, where the onboarding chat starts by itself.
        val startTab = 0
        askForNotificationsOnce()
        setContent {
            CoachTheme {
                val vm: ChatViewModel = viewModel()
                val todayVm: TodayViewModel = viewModel()
                val access = Settings(this@MainActivity).access()
                var tab by rememberSaveable { mutableIntStateOf(startTab) }
                val navColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = CoachColors.Green,
                    selectedTextColor = CoachColors.Green,
                    indicatorColor = CoachColors.Mint,
                    unselectedIconColor = CoachColors.InkMuted,
                    unselectedTextColor = CoachColors.InkMuted,
                )
                Scaffold(
                    containerColor = Color.White,
                    bottomBar = {
                        Column {
                            HorizontalDivider(color = CoachColors.Outline)
                            NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
                                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(painterResource(R.drawable.ic_chat), null) }, label = { Text("Coach") }, colors = navColors)
                                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(painterResource(R.drawable.ic_chart), null) }, label = { Text("Progress") }, colors = navColors)
                                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(painterResource(R.drawable.ic_flame), null) }, label = { Text("Today") }, colors = navColors)
                                NavigationBarItem(tab == 3, { tab = 3 }, { Icon(painterResource(R.drawable.ic_settings), null) }, label = { Text("Settings") }, colors = navColors)
                            }
                        }
                    },
                ) { pad ->
                    val m = Modifier.padding(pad).consumeWindowInsets(pad)
                    when (tab) {
                        0 -> if (access.allowed) ChatScreen(vm, m) else PaywallScreen(access, m)
                        1 -> ProgressScreen(vm, m)
                        2 -> TodayScreen(todayVm, Settings(this@MainActivity).deviceSync, m)
                        else -> SettingsScreen(m, onSaved = { Reminders.scheduleAll(this@MainActivity); tab = 0 }, onStartIntake = { vm.startIntake(); tab = 0 })
                    }
                }
            }
        }
    }

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    /** Reminders need notification permission (Android 13+). Ask once on first launch; Settings can ask again. */
    private fun askForNotificationsOnce() {
        val settings = Settings(this)
        if (settings.notifAsked || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        settings.notifAsked = true
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh.tryEmit(Unit)
    }

    companion object {
        /** Ping to make the UI reload from the database (e.g. after a reminder fires). */
        val refresh = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    }
}

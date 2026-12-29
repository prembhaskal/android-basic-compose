package com.prem.callarchive

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import com.prem.callarchive.data.prefs.UserPreferences
import com.prem.callarchive.ui.nav.AppNavHost
import com.prem.callarchive.ui.theme.CallArchiveTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var userPreferences: UserPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            CallArchiveTheme {
                val onboardingDone by userPreferences.onboardingDone
                    .collectAsStateWithLifecycle(initialValue = null)
                val done = onboardingDone ?: return@CallArchiveTheme
                val navController = rememberNavController()
                AppNavHost(navController = navController, startOnboarding = !done)
            }
        }
    }
}

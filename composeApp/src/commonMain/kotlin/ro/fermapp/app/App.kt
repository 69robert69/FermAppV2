package ro.fermapp.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.rememberNavController
import ro.fermapp.app.data.Auth
import ro.fermapp.app.data.AuthStatus
import ro.fermapp.app.data.Toast
import ro.fermapp.app.di.AppContainer
import ro.fermapp.app.navigation.AppNavHost
import ro.fermapp.app.navigation.Navigator
import ro.fermapp.app.navigation.Tab
import ro.fermapp.app.presentation.loading.AppLoader
import ro.fermapp.app.presentation.screens.AuthScreen
import ro.fermapp.app.presentation.theme.FarmColors
import ro.fermapp.app.presentation.theme.FarmTheme

/** The app on Android and iOS: the loading screen, sign-in, then the tabs. */
@Composable
fun App() {
    FarmTheme {
        LaunchedEffect(Unit) { AppContainer.startSession() }
        val auth by Auth.flow.collectAsState()
        var loaderDone by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxSize().background(FarmColors.loam)) {
            when (auth.status) {
                AuthStatus.LOADING -> Unit
                AuthStatus.SIGNED_OUT -> AuthScreen()
                AuthStatus.SIGNED_IN -> SignedIn()
            }
            // Loading steps: the app itself, then the saved session. The app composes underneath.
            val sessionReady = auth.status != AuthStatus.LOADING
            if (!loaderDone) AppLoader(progress = if (sessionReady) 1.0 else 0.5, onFinish = { loaderDone = true })
        }
    }
}

@Composable
private fun SignedIn() {
    val controller = rememberNavController()
    var tab by rememberSaveable { mutableIntStateOf(Tab.DASHBOARD) }
    val navigator = remember(controller) { Navigator(controller) { tab = it } }
    val snackbar = remember { SnackbarHostState() }
    val toast by Toast.flow.collectAsState()

    LaunchedEffect(Unit) { AppContainer.warmOfflineData() }
    LaunchedEffect(toast) {
        val message = toast ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        Toast.hide()
    }

    Scaffold(containerColor = FarmColors.loam, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        AppNavHost(controller, navigator, tab, { tab = it }, Modifier.padding(padding))
    }
}

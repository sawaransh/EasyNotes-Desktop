package com.sawaransh.lilacnotes.presentation
import com.sawaransh.lilacnotes.UpdateDialog

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.sawaransh.lilacnotes.widget.NotesWidget
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.provider.MediaStore
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.rememberNavController
import com.sawaransh.lilacnotes.presentation.navigation.AppNavHost
import com.sawaransh.lilacnotes.presentation.navigation.NavRoutes
import com.sawaransh.lilacnotes.presentation.screens.settings.model.SettingsViewModel
import com.sawaransh.lilacnotes.presentation.theme.LilacNotesTheme
import dagger.hilt.android.AndroidEntryPoint

fun NavOptionsBuilder.popUpToTop(navController: NavController) {
    popUpTo(navController.currentBackStackEntry?.destination?.route ?: return) {
        inclusive =  true
    }
}

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private lateinit var navController: NavHostController
    private var settingsViewModel: SettingsViewModel? = null

    private var requestedNote by androidx.compose.runtime.mutableIntStateOf(-1)

    private fun handleOAuthIntent(intent: android.content.Intent?) {
        val data = intent?.data ?: return
        if (data.scheme?.startsWith("com.googleusercontent.apps.") == true && data.path == "/oauth2redirect") {
            intent.data = null
            lifecycleScope.launch {
                runCatching {
                    val cfg = com.sawaransh.lilacnotes.sync.GoogleDriveAuth.handleCallback(data)
                        ?: return@launch
                    (application as com.sawaransh.lilacnotes.App).sync.sync(newConfig = cfg)
                    Status.show("Connected to Google Drive")
                }.onFailure {
                    Status.show("Google Drive sign-in failed. Please try again.", error = true)
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthIntent(intent)
        requestedNote = intent.getIntExtra("noteId", -1)
        intent.removeExtra("noteId")
    }

    private var watchingGallery = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installSplashScreen()
        enableEdgeToEdge()
        lifecycleScope.launch { NotesWidget.rebind(application) }

        handleOAuthIntent(intent)
        requestedNote = intent.getIntExtra("noteId", -1)
        intent.removeExtra("noteId")
        setContent {
            settingsViewModel = hiltViewModel<SettingsViewModel>()


            if (settingsViewModel!!.settings.value.gallerySync && !watchingGallery) {
                watchingGallery = true
                contentResolver.registerContentObserver(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    true,
                    settingsViewModel!!.galleryObserver
                )
            }

            LilacNotesTheme(settingsViewModel!!) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                ) {
                    navController = rememberNavController()
                    AppNavHost(settingsViewModel!!, navController, requestedNote, settingsViewModel!!.defaultRoute!!) { requestedNote = -1 }
                    UpdateDialog()
                    Status.Host()
                }
            }
        }
    }

    override fun onDestroy() {
        if (watchingGallery) settingsViewModel?.let { contentResolver.unregisterContentObserver(it.galleryObserver) }
        super.onDestroy()
    }

    override fun onStop() {
        super.onStop()
        com.sawaransh.lilacnotes.sync.BackgroundSync.editing = false
        com.sawaransh.lilacnotes.sync.BackgroundSync.soon(application)
    }

    override fun onResume() {
        super.onResume()
        // Also cover launches into settings, lock screens and existing editor tasks.
        com.sawaransh.lilacnotes.sync.BackgroundSync.soon(application)
        if (::navController.isInitialized)
            com.sawaransh.lilacnotes.sync.BackgroundSync.editing = navController.currentDestination?.route == NavRoutes.Edit.route
        if (!com.sawaransh.lilacnotes.sync.BackgroundSync.editing)
            (application as com.sawaransh.lilacnotes.App).sync.requestSoon(250L)
        settingsViewModel?.let {
            it.loadDefaultRoute()
            if (it.defaultRoute != NavRoutes.Home.route) {
                if (it.settings.value.passcode != null || it.settings.value.fingerprint || it.settings.value.pattern != null) {
                    if (it.settings.value.lockImmediately) {
                        navController.navigate(it.defaultRoute!!) { popUpToTop(navController) }
                    }
                }
            }
        }
    }
}

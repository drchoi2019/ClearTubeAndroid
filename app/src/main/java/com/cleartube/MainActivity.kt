package com.cleartube

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onStart() {
        super.onStart()
        takeSharedToken()
        model.syncFavorites()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (takeSharedToken()) model.syncFavorites()
    }

    /** 빌드설치.command passes the Mac's shared GitHub token as an extra; saved once, then removed from the intent. */
    private fun takeSharedToken(): Boolean {
        val t = intent?.getStringExtra(EXTRA_TOKEN)?.trim() ?: return false
        intent.removeExtra(EXTRA_TOKEN)
        if (!t.startsWith("github_pat_") || t == model.favSync.token) return false
        model.favSync.saveToken(t)
        return true
    }

    companion object {
        const val EXTRA_TOKEN = "githubToken"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
        setContent {
            val dark = model.settings.dark
            val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
            val audioMode = model.settings.audioOnly || model.playingLocalAudio
            val fullscreen = landscape && model.current != null && !audioMode

            LaunchedEffect(model.playTrigger, audioMode) {
                val v = model.current ?: return@LaunchedEffect
                requestedOrientation = if (!audioMode && v.kind != ResultKind.SHORT) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            }

            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            LaunchedEffect(fullscreen) {
                val c = WindowCompat.getInsetsController(window, window.decorView)
                if (fullscreen) {
                    c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    c.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    c.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            BackHandler(enabled = true) {
                if (!model.back()) finish()
            }

            ClearTubeTheme(dark) {
                MainScreen(model, fullscreen, onRotate = { land ->
                    if (land && model.current?.kind == ResultKind.SHORT) return@MainScreen
                    requestedOrientation = if (land) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                })
            }
        }
    }
}

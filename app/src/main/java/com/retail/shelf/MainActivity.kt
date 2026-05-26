package com.retail.shelf

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.NavHost
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.retail.shelf.data.ar.ArManager
import com.retail.shelf.domain.manager.SettingsManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
@OptIn(ExperimentalPermissionsApi::class)
class MainActivity : ComponentActivity() {

    @Inject lateinit var arManager: ArManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val navController = rememberNavController()
                    NavHost(navController = navController, startDestination = "scan") {
                        composable("scan") {
                            // CameraScreen needs support for navigation parameter
                            com.retail.shelf.presentation.camera.CameraScreen(
                                onNavigateToList = { navController.navigate("list") }
                            )
                        }
                        composable("list") {
                            com.retail.shelf.presentation.list.ListScreen(navController)
                        }
                        composable("achieved") {
                             // Placeholder for finished mission, just go back to scan
                             navController.navigate("scan") { popUpTo("scan") { inclusive = true } }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (SettingsManager.isArEnabled) {
            arManager.onResume(this)
        }
    }

    override fun onPause() {
        if (SettingsManager.isArEnabled) {
            arManager.onPause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        arManager.onDestroy()
        super.onDestroy()
    }
}

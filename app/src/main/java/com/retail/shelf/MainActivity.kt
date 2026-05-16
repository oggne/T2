package com.retail.shelf

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.NavHost
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
@OptIn(ExperimentalPermissionsApi::class)
class MainActivity : ComponentActivity() {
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
}

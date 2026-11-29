package fr.fdscan

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import fr.fdscan.ui.CameraScreen
import fr.fdscan.ui.CropScreen
import fr.fdscan.ui.ExportScreen
import fr.fdscan.ui.FdScanTheme
import fr.fdscan.ui.HomeScreen
import fr.fdscan.ui.ReviewScreen
import fr.fdscan.ui.ScanViewModel
import fr.fdscan.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    private val vm: ScanViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { FdScanTheme { App(vm) } }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshRecent()
    }
}

@Composable
private fun App(vm: ScanViewModel) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                vm,
                onScan = { nav.navigate("camera") },
                onReview = { nav.navigate("review") },
                onSettings = { nav.navigate("settings") },
            )
        }
        composable("camera") {
            CameraScreen(vm, onBack = { nav.popBackStack() }, onDone = {
                nav.navigate("review") { popUpTo("home") }
            })
        }
        composable("review") {
            ReviewScreen(
                vm,
                onBack = { nav.popBackStack("home", false) },
                onAddPage = { nav.navigate("camera") },
                onCrop = { id -> nav.navigate("crop/$id") },
                onNext = { nav.navigate("export") },
            )
        }
        composable("crop/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            CropScreen(vm, entry.arguments?.getString("id").orEmpty(), onDone = { nav.popBackStack() })
        }
        composable("export") {
            ExportScreen(
                vm,
                onBack = { nav.popBackStack() },
                onSettings = { nav.navigate("settings") },
                onFinished = { nav.popBackStack("home", false) },
            )
        }
        composable("settings") { SettingsScreen(vm, onBack = { nav.popBackStack() }) }
    }
}

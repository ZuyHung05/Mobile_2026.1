package vn.tv3.instructir

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import vn.tv3.instructir.benchmark.BenchmarkRoute
import vn.tv3.instructir.restoration.RestorationRoute
import vn.tv3.instructir.yolo.YoloEvaluationRoute

/** Ba màn hình cấp 1 của app, hiển thị trên bottom navigation. */
private enum class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    RESTORATION("restoration", "Restoration", Icons.Filled.Build),
    YOLO_EVALUATION("yolo", "YOLO Evaluation", Icons.Filled.Search),
    BENCHMARK("benchmark", "Benchmark", Icons.Filled.PlayArrow),
}

@Composable
fun InstructIrApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar {
                TopLevelDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = currentRoute == destination.route,
                        onClick = {
                            if (currentRoute != destination.route) {
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        },
                        icon = { Icon(destination.icon, contentDescription = null) },
                        label = { Text(destination.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopLevelDestination.RESTORATION.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(TopLevelDestination.RESTORATION.route) {
                RestorationRoute()
            }
            composable(TopLevelDestination.YOLO_EVALUATION.route) {
                YoloEvaluationRoute()
            }
            composable(TopLevelDestination.BENCHMARK.route) {
                BenchmarkRoute()
            }
        }
    }
}

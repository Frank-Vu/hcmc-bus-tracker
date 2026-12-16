package vn.hcmc.bustracker.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import vn.hcmc.bustracker.data.model.Direction
import vn.hcmc.bustracker.ui.home.HomeScreen
import vn.hcmc.bustracker.ui.journey.JourneyScreen

/**
 * [deepLink] is fed by MainActivity from notification taps (onCreate /
 * onNewIntent extras): navigation taps on a trip notification open that
 * line's journey screen directly instead of Home. The Pair's seq component
 * changes on every tap so repeated taps re-trigger navigation.
 */
@Composable
fun AppNavHost(deepLink: State<Pair<Int, String?>>? = null) {
    val navController = rememberNavController()
    LaunchedEffect(deepLink?.value) {
        val lineId = deepLink?.value?.second ?: return@LaunchedEffect
        navController.navigate("journey/${Uri.encode(lineId)}") { launchSingleTop = true }
    }
    NavHost(navController = navController, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onLineClick = { lineId ->
                    // android.net.Uri.encode matches Navigation Compose's Uri.decode.
                    navController.navigate("journey/${Uri.encode(lineId)}")
                },
                onTripClick = { trip ->
                    // Favorites/recents restore direction + destination directly.
                    navController.navigate(
                        "journey/${Uri.encode(trip.lineId)}?reverse=${trip.direction == Direction.REVERSE}&destIndex=${trip.destIndex}"
                    )
                },
            )
        }
        composable(
            route = "journey/{lineId}?reverse={reverse}&destIndex={destIndex}",
            arguments = listOf(
                navArgument("lineId") { type = NavType.StringType },
                navArgument("reverse") { type = NavType.BoolType; defaultValue = false },
                navArgument("destIndex") { type = NavType.IntType; defaultValue = -1 },
            ),
        ) {
            JourneyScreen(onBack = { navController.popBackStack() })
        }
    }
}
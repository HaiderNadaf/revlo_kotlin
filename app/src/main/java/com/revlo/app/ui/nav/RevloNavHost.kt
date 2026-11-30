package com.revlo.app.ui.nav

import android.util.Log
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.revlo.app.alarm.AlarmRingService
import com.revlo.app.data.Mission
import com.revlo.app.data.goal
import com.revlo.app.ui.LocalGraph
import com.revlo.app.ui.screens.AlarmEditScreen
import com.revlo.app.ui.screens.ForgotScreen
import com.revlo.app.ui.screens.MainScreen
import com.revlo.app.ui.screens.OnboardingScreen
import com.revlo.app.ui.screens.SignInScreen
import com.revlo.app.ui.screens.SignUpScreen
import com.revlo.app.ui.screens.SplashScreen
import com.revlo.app.ui.screens.WelcomeScreen
import com.revlo.app.ui.screens.missions.PushupMission
import com.revlo.app.ui.screens.missions.ScanMission
import com.revlo.app.ui.screens.missions.SearchMission
import com.revlo.app.ui.screens.missions.WalkMission
import kotlinx.coroutines.delay

object Routes {
    const val SPLASH = "splash"
    const val WELCOME = "welcome"
    const val SIGN_IN = "signin"
    const val SIGN_UP = "signup"
    const val FORGOT = "forgot"
    const val ONBOARDING = "onboarding"
    const val MAIN = "main"
    const val EDIT = "edit?id={id}"
    const val MISSION = "mission/{type}?alarmId={alarmId}&goal={goal}"

    fun edit(id: String? = null) = if (id == null) "edit" else "edit?id=$id"
    fun mission(type: Mission, alarmId: String?, goal: Int) =
        "mission/${type.key}?alarmId=${alarmId.orEmpty()}&goal=$goal"

    val AUTH = setOf(WELCOME, SIGN_IN, SIGN_UP, FORGOT)
}

/** The animated brand splash always gets at least this long, so it never flickers. */
private const val SPLASH_MIN_MS = 1800L

@Composable
fun RevloNavHost() {
    val graph = LocalGraph.current
    val nav = rememberNavController()
    val auth by graph.auth.state.collectAsState()
    val onboardingSeen by remember(auth.userId) {
        graph.settings.onboardingSeen(auth.userId ?: "-")
    }.collectAsState(initial = null)
    val pendingAlarm by graph.pendingAlarm.collectAsState()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route

    var splashDone by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(SPLASH_MIN_MS); splashDone = true }

    val settled = auth.ready && splashDone && (!auth.isSignedIn || onboardingSeen != null)

    // Gate: signed out → auth, signed in first time → onboarding, otherwise → app.
    LaunchedEffect(settled, auth.isSignedIn, onboardingSeen, route) {
        if (!settled || route == null) return@LaunchedEffect
        // A ringing alarm outranks routing — never pull the user off a mission.
        if (route == Routes.MISSION) return@LaunchedEffect
        // Password reset signs in (recovery session) before the new password is set.
        if (route == Routes.FORGOT) return@LaunchedEffect

        val target = when {
            !auth.isSignedIn -> if (route in Routes.AUTH) null else Routes.WELCOME
            onboardingSeen != true -> if (route == Routes.ONBOARDING) null else Routes.ONBOARDING
            route in Routes.AUTH || route == Routes.ONBOARDING || route == Routes.SPLASH -> Routes.MAIN
            else -> null
        }
        if (target != null) nav.resetTo(target)
    }

    // A ringing alarm → open its mission directly (it's the only way to turn it off).
    LaunchedEffect(settled, pendingAlarm) {
        val id = pendingAlarm ?: return@LaunchedEffect
        if (!settled) return@LaunchedEffect
        graph.pendingAlarm.value = null
        val current = nav.currentBackStackEntry
        if (current?.destination?.route == Routes.MISSION && current.arguments?.getString("alarmId") == id) return@LaunchedEffect

        val alarm = graph.alarmRepository.get(id)
        if (alarm == null) {
            // Deleted between ringing and opening — nothing to complete, so silence it.
            Log.w("RevloNav", "alarm $id not found; stopping ring")
            AlarmRingService.stop(nav.context)
            return@LaunchedEffect
        }
        nav.navigate(Routes.mission(alarm.mission, alarm.id, alarm.goal())) { launchSingleTop = true }
    }

    NavHost(
        navController = nav,
        startDestination = Routes.SPLASH,
        enterTransition = { fadeIn() },
        exitTransition = { fadeOut() },
    ) {
        composable(Routes.SPLASH) { SplashScreen() }
        composable(Routes.WELCOME) { WelcomeScreen(onSignUp = { nav.navigate(Routes.SIGN_UP) }, onLogIn = { nav.navigate(Routes.SIGN_IN) }) }
        composable(Routes.SIGN_IN) {
            SignInScreen(onForgot = { nav.navigate(Routes.FORGOT) }, onSignUp = { nav.navigate(Routes.SIGN_UP) { popUpTo(Routes.WELCOME) } })
        }
        composable(Routes.SIGN_UP) {
            SignUpScreen(onLogIn = { nav.navigate(Routes.SIGN_IN) { popUpTo(Routes.WELCOME) } })
        }
        composable(Routes.FORGOT) {
            ForgotScreen(onBack = { nav.popBackStack() }, onDone = { nav.resetTo(Routes.MAIN) })
        }
        composable(Routes.ONBOARDING) { OnboardingScreen() }
        composable(Routes.MAIN) {
            MainScreen(onEdit = { id -> nav.navigate(Routes.edit(id)) })
        }
        composable(
            Routes.EDIT,
            arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null }),
        ) { entry ->
            AlarmEditScreen(alarmId = entry.arguments?.getString("id"), onClose = { nav.popBackStack() })
        }
        composable(
            Routes.MISSION,
            arguments = listOf(
                navArgument("type") { type = NavType.StringType },
                navArgument("alarmId") { type = NavType.StringType; defaultValue = "" },
                navArgument("goal") { type = NavType.IntType; defaultValue = 0 },
            ),
        ) { entry ->
            val type = Mission.from(entry.arguments?.getString("type"))
            val alarmId = entry.arguments?.getString("alarmId")?.takeIf { it.isNotBlank() }
            val goal = entry.arguments?.getInt("goal") ?: 0
            val done = { nav.resetTo(Routes.MAIN) }
            when (type) {
                Mission.PUSHUP -> PushupMission(alarmId, goal, onDone = done)
                Mission.WALK -> WalkMission(alarmId, goal, onDone = done)
                Mission.SCAN -> ScanMission(alarmId, onDone = done)
                Mission.SEARCH -> SearchMission(alarmId, onDone = done)
            }
        }
    }
}

/** Clears the back stack and lands on [route]. */
private fun NavHostController.resetTo(route: String) {
    navigate(route) {
        popUpTo(0) { inclusive = true }
        launchSingleTop = true
    }
}

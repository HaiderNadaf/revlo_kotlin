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
import com.revlo.app.data.Difficulty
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
import com.revlo.app.ui.screens.missions.MathMission
import com.revlo.app.ui.screens.missions.PushupMission
import com.revlo.app.ui.screens.missions.SquatMission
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
    const val MISSION = "mission/{type}?alarmId={alarmId}&goal={goal}&diff={diff}"

    fun edit(id: String? = null) = if (id == null) "edit" else "edit?id=$id"
    fun mission(type: Mission, alarmId: String?, goal: Int, difficulty: Difficulty? = null) =
        "mission/${type.key}?alarmId=${alarmId.orEmpty()}&goal=$goal&diff=${difficulty?.key.orEmpty()}"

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
    val ringing by AlarmRingService.ringing.collectAsState()
    val activeAlarm by graph.settings.activeAlarm.collectAsState(initial = null)
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val routeAlarmId = backStack?.arguments?.getString("alarmId")

    var splashDone by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(SPLASH_MIN_MS); splashDone = true }

    val settled = auth.ready && splashDone && (!auth.isSignedIn || onboardingSeen != null)

    /** The alarm whose mission must be finished before the app can be used. */
    val forcedAlarm = ringing ?: activeAlarm ?: pendingAlarm

    // Gate: signed out → auth, signed in first time → onboarding, otherwise → app.
    LaunchedEffect(settled, auth.isSignedIn, onboardingSeen, route, forcedAlarm) {
        if (!settled || route == null) return@LaunchedEffect
        // An unfinished alarm mission outranks everything — never route away from it.
        if (forcedAlarm != null || route == Routes.MISSION) return@LaunchedEffect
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

    // An unfinished alarm → its mission is the ONLY screen, every time the app is
    // open, until the mission is completed. Nothing else is left on the back stack.
    LaunchedEffect(settled, forcedAlarm, route, routeAlarmId) {
        val id = forcedAlarm ?: return@LaunchedEffect
        if (!settled || route == null) return@LaunchedEffect
        graph.pendingAlarm.value = null
        if (route == Routes.MISSION && routeAlarmId == id) return@LaunchedEffect

        val alarm = graph.alarmRepository.get(id)
        if (alarm == null) {
            // Deleted between ringing and opening — nothing to complete, so release it.
            Log.w("RevloNav", "alarm $id not found; stopping ring")
            AlarmRingService.stop(nav.context)
            graph.settings.clearActiveAlarm()
            return@LaunchedEffect
        }
        Log.i("RevloNav", "forcing mission ${alarm.mission.key} for alarm $id (was on $route)")
        nav.resetTo(Routes.mission(alarm.mission, alarm.id, alarm.goal()))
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
                navArgument("diff") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { entry ->
            val type = Mission.from(entry.arguments?.getString("type"))
            val alarmId = entry.arguments?.getString("alarmId")?.takeIf { it.isNotBlank() }
            val goal = entry.arguments?.getInt("goal") ?: 0
            val difficulty = entry.arguments?.getString("diff")?.takeIf { it.isNotBlank() }?.let { Difficulty.from(it) }
            val done = { nav.resetTo(Routes.MAIN) }
            // No internet for an AI mission: switch to Math (Hard) for the same alarm,
            // so nobody is stuck with an alarm they cannot turn off.
            val offlineFallback = {
                nav.resetTo(Routes.mission(Mission.MATH, alarmId, Difficulty.HARD.sums, Difficulty.HARD))
            }
            when (type) {
                Mission.PUSHUP -> PushupMission(alarmId, goal, onDone = done)
                Mission.SQUAT -> SquatMission(alarmId, goal, onDone = done)
                Mission.WALK -> WalkMission(alarmId, goal, onDone = done)
                Mission.MATH -> MathMission(alarmId, goal, difficulty, onDone = done)
                Mission.SCAN -> ScanMission(alarmId, onDone = done, onOfflineFallback = offlineFallback)
                Mission.SEARCH -> SearchMission(alarmId, onDone = done, onOfflineFallback = offlineFallback)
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

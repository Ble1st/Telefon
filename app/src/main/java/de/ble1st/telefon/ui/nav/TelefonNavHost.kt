package de.ble1st.telefon.ui.nav

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import android.app.role.RoleManager
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.ble1st.telefon.telecom.CallRepository
import de.ble1st.telefon.ui.incall.InCallActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.ble1st.telefon.MainViewModel
import de.ble1st.telefon.R
import de.ble1st.telefon.telecom.DialerRoles
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.ui.logs.LogsScreen
import de.ble1st.telefon.ui.dial.DialScreen
import de.ble1st.telefon.ui.placeholder.PlaceholderScreen
import de.ble1st.telefon.ui.setup.SetupScreen
import de.ble1st.telefon.ui.settings.SettingsScreen

private object Routes {
    const val FAVORITES = "favorites"
    const val CALLLOG = "calllog"
    const val CONTACTS = "contacts"
    const val DIALPAD = "dialpad"
    const val SETTINGS = "settings"
    const val LOGS = "logs"
    const val SETUP = "setup"
}

private enum class TopLevel(
    val route: String,
    @param:StringRes val label: Int,
    val selectedIcon: ImageVector,
    val icon: ImageVector,
) {
    FAVORITES(Routes.FAVORITES, R.string.nav_favorites, Icons.Filled.Star, Icons.Outlined.StarOutline),
    CALLLOG(Routes.CALLLOG, R.string.nav_calllog, Icons.Filled.History, Icons.Outlined.History),
    CONTACTS(Routes.CONTACTS, R.string.nav_contacts, Icons.Filled.Contacts, Icons.Outlined.Contacts),
}

/**
 * Hauptnavigation. [NavigationSuiteScaffold] wählt selbst zwischen Leiste unten (Telefon) und
 * Navigation Rail (≥ 600 dp, Foldable/Tablet) – Android 16 ignoriert auf großen Displays ohnehin
 * jede feste Ausrichtung, das Layout muss also adaptiv sein.
 */
@Composable
fun TelefonNavHost(vm: MainViewModel, nav: NavHostController = rememberNavController()) {
    val context = LocalContext.current
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val topLevel = TopLevel.entries.firstOrNull { it.route == currentRoute }
    val dialRequest by vm.dialRequest.collectAsStateWithLifecycle()

    // Wähl-Intent einer anderen App → Wähltastatur (nur vorbefüllen, nie selbst wählen).
    LaunchedEffect(dialRequest) {
        if (dialRequest != null && currentRoute != Routes.DIALPAD) nav.navigate(Routes.DIALPAD) { launchSingleTop = true }
    }
    // Nicht (mehr) Standard-Telefon-App → Einrichtung zeigen, außer du hast „Später“ gewählt.
    LifecycleResumeEffect(Unit) {
        val held = runCatching { DialerRoles.isHeld(context, RoleManager.ROLE_DIALER) }.getOrDefault(false)
        if (!held && !vm.setupDismissed && nav.currentDestination?.route != Routes.SETUP) {
            TLog.i("Nav", "Nicht Standard-Telefon-App → Einrichtung")
            nav.navigate(Routes.SETUP) { launchSingleTop = true }
        }
        onPauseOrDispose { }
    }

    val openSettings = { nav.navigate(Routes.SETTINGS) }
    val openDialpad = { nav.navigate(Routes.DIALPAD) }

    val host: @Composable () -> Unit = {
        NavHost(nav, startDestination = Routes.CALLLOG) {
            composable(Routes.FAVORITES) {
                PlaceholderScreen(R.string.nav_favorites, R.string.placeholder_favorites, phase = 4, Icons.Outlined.StarOutline, openSettings, openDialpad)
            }
            composable(Routes.CALLLOG) {
                PlaceholderScreen(R.string.nav_calllog, R.string.placeholder_calllog, phase = 4, Icons.Outlined.History, openSettings, openDialpad)
            }
            composable(Routes.CONTACTS) {
                PlaceholderScreen(R.string.nav_contacts, R.string.placeholder_contacts, phase = 4, Icons.Outlined.Contacts, openSettings, openDialpad)
            }
            composable(Routes.DIALPAD) {
                DialScreen(prefill = dialRequest, onBack = {
                    vm.dialRequest.value = null
                    nav.popBackStack()
                })
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { nav.popBackStack() },
                    onOpenLogs = { nav.navigate(Routes.LOGS) },
                    onOpenSetup = { nav.navigate(Routes.SETUP) },
                )
            }
            composable(Routes.SETUP) {
                SetupScreen(onDone = {
                    vm.setupDismissed = true
                    if (!nav.popBackStack()) nav.navigate(Routes.CALLLOG)
                })
            }
            composable(Routes.LOGS) {
                LogsScreen(onBack = { nav.popBackStack() })
            }
        }
    }

    // Unterseiten (Wählen, Einstellungen, Protokoll) ohne Navigationsleiste – aber im selben
    // Scaffold, damit der NavHost beim Wechsel nicht neu aufgebaut wird.
    val subPage = topLevel == null && currentRoute != null
    val adaptiveType = NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfoV2())

    NavigationSuiteScaffold(
        layoutType = if (subPage) NavigationSuiteType.None else adaptiveType,
        navigationSuiteItems = {
            TopLevel.entries.forEach { item ->
                val selected = item == (topLevel ?: TopLevel.CALLLOG)
                item(
                    selected = selected,
                    onClick = {
                        if (item.route == currentRoute) return@item
                        TLog.d("Nav", "Tab → ${item.route}")
                        nav.navigate(item.route) {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = { Icon(if (selected) item.selectedIcon else item.icon, contentDescription = null) },
                    label = { Text(stringResource(item.label)) },
                )
            }
        },
    ) {
        val calls by CallRepository.calls.collectAsStateWithLifecycle()
        val inCall = calls.any { !it.state.isEnded }
        Column {
            if (inCall) ReturnToCallBanner()
            // Das Banner hat die Statusleiste schon eingerückt – darunter nicht noch einmal.
            Box(Modifier.weight(1f).then(if (inCall) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) { host() }
        }
    }
}

/**
 * Weg zurück in einen laufenden Anruf, solange es noch keine Anruf-Benachrichtigung gibt (Phase 2).
 */
@Composable
private fun ReturnToCallBanner() {
    val context = LocalContext.current
    FilledTonalButton(
        onClick = {
            TLog.i("Nav", "Zurück zum Anruf")
            context.startActivity(Intent(context, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        },
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Icon(Icons.Filled.Call, contentDescription = null)
        Text("  " + stringResource(R.string.nav_return_to_call))
    }
}

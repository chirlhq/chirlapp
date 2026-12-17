package dev.connect.app

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.EnterTransition
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import androidx.navigation.toRoute

private fun NavHostController.open(target: Screen) {
    if (currentBackStackEntry?.toRoute<Screen>() == target) return
    if (target.page in tabs) {
        popBackStack(Screen(Page.Activity), false)
        if (target.page == Page.Activity) return
    }
    navigate(target)
}

@Composable
fun ConnectApp(model: ConnectModel, launch: Screen?, consumed: () -> Unit) {
    val state by model.ui.collectAsStateWithLifecycle()
    val prefs = state.prefs
    val request = accessRequester(model::refresh)
    ConnectTheme(prefs?.theme ?: "System", prefs?.reducedMotion == true, prefs?.haptics != false) {
        val view = LocalView.current
        val light = MaterialTheme.colorScheme.background.luminance() > .5f
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = light
                isAppearanceLightNavigationBars = light
            }
        }
        Surface(Modifier.fillMaxSize()) {
            when {
                prefs == null -> CenterMessage(state.error, model::refresh)
                !prefs.onboarded -> {
                    val finish = { model.change { it.copy(onboarded = true) } }
                    BackHandler { finish() }
                    Scaffold { padding ->
                        Column(Modifier.padding(padding)) {
                            Header(Page.Setup, null) {}
                            Setup(state, request, finish)
                        }
                    }
                }
                else -> {
                    val nav = rememberNavController()
                    val active by nav.currentBackStackEntryAsState()
                    val holder = rememberSaveableStateHolder()
                    val owners = remember { mutableMapOf<Page, String>() }
                    var dial by rememberSaveable { mutableStateOf<String?>(null) }
                    val lastTab = remember { mutableStateOf(Page.Activity) }
                    val motion = remember(prefs.reducedMotion) { ScreenMotion(prefs.reducedMotion) }
                    val back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
                    val go: (Screen) -> Unit = {
                        model.clearError()
                        // The keypad is part of Calls, not a screen of its own.
                        if (it.page == Page.Dial) dial = it.id.orEmpty()
                        nav.open(if (it.page == Page.Dial) Screen(Page.Calls) else it)
                    }
                    LaunchedEffect(launch, active != null) {
                        if (active != null && launch != null) {
                            go(launch)
                            consumed()
                        }
                    }
                    Column(Modifier.statusBarsPadding()) {
                        dev.connect.app.phone.OngoingCall()
                        NavHost(
                            navController = nav,
                            startDestination = Screen(Page.Activity),
                            modifier = Modifier.weight(1f),
                            enterTransition = {
                                motion.enter(targetState.toRoute<Screen>().page)
                            },
                            exitTransition = {
                                motion.exit(targetState.toRoute<Screen>().page)
                            },
                            popEnterTransition = { EnterTransition.None },
                            popExitTransition = {
                                motion.popExit(initialState.toRoute<Screen>().page)
                            },
                            predictivePopEnterTransition = { EnterTransition.None },
                            predictivePopExitTransition = { edge -> motion.swipeExit(edge) },
                        ) {
                            composable<Screen> { entry ->
                                val route = entry.toRoute<Screen>()
                                // Selecting messages uses the whole screen, with its own bars.
                                var covered by remember { mutableStateOf(false) }
                                var dialling by remember { mutableStateOf(false) }
                                val body: @Composable () -> Unit = {
                                    when (route.page) {
                                        Page.Setup -> Setup(state, request) { nav.popBackStack() }
                                        Page.Calls,
                                        Page.Dial ->
                                            dev.connect.app.phone.CallsScreen(
                                                state,
                                                model,
                                                go,
                                                dial,
                                                { dial = null },
                                                { dialling = it },
                                            )
                                        Page.Messages,
                                        Page.NewMessage,
                                        Page.Trash,
                                        Page.Codes,
                                        Page.Archived,
                                        Page.Chat ->
                                            dev.connect.app.chat.MessagingScreen(
                                                route,
                                                state,
                                                go,
                                                model,
                                                back = { nav.popBackStack() },
                                                covering = { covered = it },
                                            )
                                        Page.Timeline,
                                        Page.Unknown,
                                        Page.Details ->
                                            PersonScreen(route, state, model, go)
                                        Page.Calling ->
                                            dev.connect.app.phone.CallSettingsScreen(
                                                state,
                                                go,
                                                model::change,
                                            )
                                        Page.SpeedDial ->
                                            dev.connect.app.phone.SpeedDialScreen(
                                                state,
                                                model::change,
                                            )
                                        Page.Widgets ->
                                            dev.connect.app.widget.WidgetsScreen(state, go)
                                        Page.Backup -> BackupScreen(model) { nav.popBackStack() }
                                        Page.Restore -> RestoreScreen(model) { nav.popBackStack() }
                                        Page.Recordings ->
                                            dev.connect.app.recording.RecordingsScreen(
                                                state,
                                                go,
                                                model::retryRecordings,
                                            )
                                        Page.Recording ->
                                            dev.connect.app.recording.RecordingScreen(
                                                route,
                                                state,
                                                go,
                                            ) {
                                                if (nav.currentBackStackEntry == entry)
                                                    nav.popBackStack()
                                            }
                                        Page.Summary ->
                                            dev.connect.app.recording.SummaryScreen(
                                                route,
                                                state,
                                                model,
                                                go,
                                            ) {
                                                if (nav.currentBackStackEntry == entry)
                                                    nav.popBackStack()
                                            }
                                        Page.Scheduled ->
                                            dev.connect.app.chat.ScheduledList(state, go)
                                        Page.Schedule ->
                                            dev.connect.app.chat.ScheduleScreen(
                                                route,
                                                state,
                                                model,
                                                go,
                                            ) {
                                                if (nav.currentBackStackEntry == entry)
                                                    nav.popBackStack()
                                            }
                                        Page.Channels -> ChannelsScreen(state)
                                        Page.ContactTools -> ContactToolsScreen(state, model, go)
                                        Page.Import ->
                                            ImportScreen(route.id.orEmpty(), state, model) {
                                                nav.popBackStack()
                                                go(it)
                                            }
                                        Page.Protection ->
                                            dev.connect.app.phone.ProtectionScreen(
                                                state,
                                                model,
                                                go,
                                            )
                                        Page.Note ->
                                            NoteScreen(route, state, model, go) {
                                                nav.popBackStack()
                                            }
                                        Page.Reminders ->
                                            dev.connect.app.reminders.RemindersScreen(
                                                state,
                                                model,
                                                go,
                                            )
                                        Page.Reminder ->
                                            dev.connect.app.reminders.ReminderEditor(
                                                route,
                                                state,
                                                model,
                                                go,
                                            ) {
                                                if (nav.currentBackStackEntry == entry)
                                                    nav.popBackStack()
                                            }
                                        Page.NewNumber,
                                        Page.EditContact,
                                        Page.AddContact -> {
                                            val original =
                                                state.contacts.find {
                                                    it.id == route.id &&
                                                        route.page == Page.EditContact
                                                }
                                            if (route.page == Page.EditContact && original == null)
                                                Text("Contact unavailable")
                                            else
                                                ContactForm(
                                                    initial = original,
                                                    prefill =
                                                        if (route.page == Page.NewNumber)
                                                            route.id.orEmpty()
                                                        else "",
                                                    onSave = { person, photo ->
                                                        model.add(person, photo) {
                                                            if (
                                                                nav.currentBackStackEntry == entry
                                                            ) {
                                                                nav.popBackStack()
                                                                if (
                                                                    route.page == Page.NewNumber &&
                                                                        nav.currentBackStackEntry
                                                                            ?.toRoute<Screen>()
                                                                            ?.page == Page.Unknown
                                                                )
                                                                    nav.popBackStack()
                                                                if (route.page != Page.EditContact)
                                                                    nav.open(
                                                                        Screen(
                                                                            Page.Timeline,
                                                                            person.id,
                                                                        )
                                                                    )
                                                            }
                                                        }
                                                    },
                                                    showBird = prefs.suggestions,
                                                    saving = state.saving,
                                                    saveError = state.error,
                                                    onBack = { nav.popBackStack() },
                                                )
                                        }
                                        else ->
                                            ContentScreen(
                                                route,
                                                state,
                                                go,
                                                model::refresh,
                                                model::change,
                                                model::dismiss,
                                                model::changeReminders,
                                            )
                                    }
                                }
                                // Pop only when the tab changes, not when a page closes over it.
                                val pop =
                                    rememberPop(
                                        route.page in tabs &&
                                            lastTab.value != route.page &&
                                            !prefs.reducedMotion
                                    )
                                val reveal = rememberReveal(!prefs.reducedMotion)
                                if (route.page in tabs)
                                    LaunchedEffect(Unit) { lastTab.value = route.page }
                                // Each screen owns its bars, so a whole screen moves as one.
                                Scaffold(
                                    topBar = {
                                        if (route.page != Page.Chat && !covered)
                                            Header(
                                                route.page,
                                                if (route.page in tabs) null
                                                else {
                                                    { back.onBackPressed() }
                                                },
                                                go,
                                            )
                                    },
                                    bottomBar = {
                                        if (route.page in tabs && !covered && !dialling)
                                            TabBar(route.page, badges(state), { pop.value }) {
                                                go(Screen(it))
                                            }
                                    },
                                ) { padding ->
                                    Box(
                                        Modifier.padding(padding)
                                            .consumeWindowInsets(padding)
                                            .imePadding()
                                            .graphicsLayer {
                                                translationY = (1f - pop.value) * 36.dp.toPx()
                                                scaleX = reveal.value
                                                scaleY = reveal.value
                                            }
                                    ) {
                                        if (route.page in tabs)
                                            holder.SaveableStateProvider(
                                                tabKey(owners, route.page, entry.id),
                                                body,
                                            )
                                        else body()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Returning to a tab before its last copy has finished leaving shows that tab twice. A state key
 * can only be used once at a time, so the second copy gets its own.
 */
@Composable
private fun tabKey(owners: MutableMap<Page, String>, page: Page, entry: String): String {
    DisposableEffect(page, entry) { onDispose { owners.remove(page, entry) } }
    return remember(page, entry) {
        if (owners.getOrPut(page) { entry } == entry) page.name else page.name + entry
    }
}

@Composable
private fun Header(page: Page, back: (() -> Unit)?, go: (Screen) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        if (back != null)
            SpringIconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
        if (page == Page.Activity) BrandMark()
        Text(
            page.title,
            Modifier.weight(1f).padding(start = 4.dp),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        )
        if (page in tabs) {
            if (page == Page.Activity)
                SpringIconButton({ go(Screen(Page.Search)) }) { Icon(Icons.Outlined.Search, "Search") }
            SpringIconButton({ go(Screen(Page.Notifications)) }) {
                Icon(Icons.Outlined.Notifications, "Notifications")
            }
            SpringIconButton({ go(Screen(Page.Settings)) }) { Icon(Icons.Outlined.Settings, "Settings") }
        }
    }
}

@Composable
private fun badges(state: AppState): Map<Page, Int> =
    remember(state.calls, state.conversations) {
        mapOf(
            Page.Calls to (state.calls as? Content.Ready)?.value.orEmpty().count { it.unread },
            Page.Messages to state.conversations.count { it.unread > 0 },
        )
    }

@Composable
private fun TabBar(
    page: Page,
    badges: Map<Page, Int>,
    pop: () -> Float,
    select: (Page) -> Unit,
) {
    val icons =
        listOf(
            Icons.Outlined.History,
            Icons.Outlined.Phone,
            Icons.Outlined.ChatBubbleOutline,
            Icons.Outlined.PeopleOutline,
        )
    Capped {
    val haptics = LocalHapticFeedback.current
    ShortNavigationBar(containerColor = MaterialTheme.colorScheme.background) {
        tabs.forEachIndexed { i, destination ->
            ShortNavigationBarItem(
                selected = page == destination,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    select(destination)
                },
                icon = {
                    val count = badges[destination] ?: 0
                    BadgedBox({
                        if (count > 0)
                            Badge(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ) {
                                Text(if (count > 99) "99+" else count.toString())
                            }
                    }) {
                        Icon(
                            icons[i],
                            null,
                            Modifier.graphicsLayer {
                                val size = if (page == destination) .5f + .5f * pop() else 1f
                                scaleX = size
                                scaleY = size
                            },
                        )
                    }
                },
                label = { Text(if (i == 0) "Activity" else destination.title) },
            )
        }
    }
    }
}

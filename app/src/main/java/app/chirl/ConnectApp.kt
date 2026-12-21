package app.chirl

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop

/** The four tabs are pages of one screen, so opening a tab goes back to it and turns to that page. */
private fun NavHostController.open(target: Screen, turn: (Page) -> Unit) {
    if (target.page in tabs) {
        popBackStack(Screen(Page.Activity), false)
        turn(target.page)
        return
    }
    if (currentBackStackEntry?.toRoute<Screen>() == target) return
    // A page that is already open further back is gone back to, so Chat and Timeline never pile up.
    val below = runCatching { getBackStackEntry(target) }.isSuccess
    if (below) popBackStack(target, inclusive = false) else navigate(target)
}

/** False for a tab that is out of sight, so it lets go of the bars and of Back. */
val LocalPageActive = compositionLocalOf { true }

/**
 * [value] while this page is in sight. A page beside it stays built, so a swipe is smooth, but keeps
 * the value it last had: changes elsewhere do not redraw it until it is turned to.
 */
@Composable
private fun <T> heldAway(value: T): T {
    val active = LocalPageActive.current
    val last = remember { arrayOf<Any?>(value) }
    if (active) last[0] = value
    @Suppress("UNCHECKED_CAST")
    return if (active) value else last[0] as T
}

@Composable
fun ConnectApp(model: ConnectModel) {
    val state by model.ui.collectAsStateWithLifecycle()
    val launch by model.places.link().collectAsStateWithLifecycle(null)
    val snackbars = remember { SnackbarHostState() }
    LaunchedEffect(model) {
        model.notices.all.collectLatest { notice ->
            snackbars.currentSnackbarData?.dismiss()
            val answer =
                snackbars.showSnackbar(
                    notice.text,
                    notice.action,
                    duration = if (notice.long) SnackbarDuration.Long else SnackbarDuration.Short,
                )
            if (answer == SnackbarResult.ActionPerformed) notice.act?.invoke()
        }
    }
    var onTabs by remember { mutableStateOf(true) }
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
          Box(Modifier.fillMaxSize()) {
            when {
                prefs == null -> CenterMessage(state.error, model::retry)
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
                    var dial by rememberSaveable { mutableStateOf<String?>(null) }
                    var tab by rememberSaveable { mutableStateOf(Page.Activity) }
                    val motion = remember(prefs.reducedMotion) { ScreenMotion(prefs.reducedMotion) }
                    val back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
                    val guard = remember { LeaveGuard() }
                    val go: (Screen) -> Unit = {
                        model.clearError()
                        // The keypad is part of Calls, not a screen of its own.
                        if (it.page == Page.Dial) dial = it.id.orEmpty()
                        // A link can open Calls on one filter, as the missed call alert does.
                        if (it.page == Page.Calls) it.item?.let(model.places::callFilter)
                        nav.open(if (it.page == Page.Dial) Screen(Page.Calls) else it) { page -> tab = page }
                    }
                    // A link from outside asks a screen with unsaved edits first.
                    LaunchedEffect(launch, active != null) {
                        val target = launch ?: return@LaunchedEffect
                        if (active == null) return@LaunchedEffect
                        model.places.opened()
                        if (!guard.ask(target)) go(target)
                    }
                    LaunchedEffect(guard) {
                        snapshotFlow { guard.take() }.collect { it?.let(go) }
                    }
                    LaunchedEffect(active) {
                        onTabs = active?.toRoute<Screen>()?.page?.let { it in tabs } ?: true
                    }
                    CompositionLocalProvider(LocalLeaveGuard provides guard) {
                    Column(Modifier.statusBarsPadding()) {
                        app.chirl.phone.OngoingCall()
                        NavHost(
                            navController = nav,
                            startDestination = Screen(Page.Activity),
                            modifier = Modifier.weight(1f),
                            enterTransition = {
                                motion.enter()
                            },
                            exitTransition = {
                                motion.exit()
                            },
                            popEnterTransition = { EnterTransition.None },
                            popExitTransition = {
                                motion.popExit()
                            },
                            predictivePopEnterTransition = { EnterTransition.None },
                            predictivePopExitTransition = { edge -> motion.swipeExit(edge) },
                        ) {
                            composable<Screen> { entry ->
                                val screen = entry.toRoute<Screen>()
                                // Selecting messages uses the whole screen, with its own bars.
                                var covered by remember { mutableStateOf(false) }
                                var dialling by remember { mutableStateOf(false) }
                                val body: @Composable (Screen, AppState) -> Unit = { route, state ->
                                    when (route.page) {
                                        Page.Setup -> Setup(state, request) { nav.popBackStack() }
                                        Page.Calls,
                                        Page.Dial ->
                                            app.chirl.phone.CallsScreen(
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
                                            app.chirl.chat.MessagingScreen(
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
                                            app.chirl.phone.CallSettingsScreen(
                                                state,
                                                go,
                                                model::change,
                                            )
                                        Page.SpeedDial ->
                                            app.chirl.phone.SpeedDialScreen(
                                                state,
                                                model::change,
                                            )
                                        Page.Widgets ->
                                            app.chirl.widget.WidgetsScreen(state, go)
                                        Page.Backup -> BackupScreen(model) { nav.popBackStack() }
                                        Page.Restore -> RestoreScreen(model) { nav.popBackStack() }
                                        Page.Recordings ->
                                            app.chirl.recording.RecordingsScreen(
                                                state,
                                                go,
                                                model::retryRecordings,
                                            )
                                        Page.Recording ->
                                            app.chirl.recording.RecordingScreen(
                                                route,
                                                state,
                                                go,
                                            ) {
                                                if (nav.currentBackStackEntry == entry)
                                                    nav.popBackStack()
                                            }
                                        Page.Summary ->
                                            app.chirl.recording.SummaryScreen(
                                                route,
                                                state,
                                                model,
                                                go,
                                            ) {
                                                if (nav.currentBackStackEntry == entry)
                                                    nav.popBackStack()
                                            }
                                        Page.Scheduled ->
                                            app.chirl.chat.ScheduledList(state, go, model::retry)
                                        Page.Schedule ->
                                            app.chirl.chat.ScheduleScreen(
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
                                            app.chirl.phone.ProtectionScreen(
                                                state,
                                                model,
                                                go,
                                            )
                                        Page.Note ->
                                            NoteScreen(route, state, model, go) {
                                                nav.popBackStack()
                                            }
                                        Page.Reminders ->
                                            app.chirl.reminders.RemindersScreen(
                                                state,
                                                model,
                                                go,
                                            )
                                        Page.Reminder ->
                                            app.chirl.reminders.ReminderEditor(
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
                                                if (route.page == Page.EditContact) state.directory.person(route.id) else null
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
                                                                    go(Screen(Page.Timeline, person.id))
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
                                                model::retry,
                                                model::change,
                                                model::dismiss,
                                                model::changeReminders,
                                            )
                                    }
                                }
                                if (screen.page in tabs)
                                    Tabs(
                                        tab,
                                        { tab = it },
                                        badges(state),
                                        prefs.reducedMotion,
                                        bars = !covered && !dialling,
                                        go = go,
                                    ) { page ->
                                        holder.SaveableStateProvider(page.name) { body(Screen(page), heldAway(state)) }
                                    }
                                else {
                                    val reveal = rememberReveal(!prefs.reducedMotion)
                                    // Each screen owns its bars, so a whole screen moves as one.
                                    Scaffold(
                                        topBar = {
                                            if (screen.page != Page.Chat && !covered)
                                                Header(screen.page, { back.onBackPressed() }, go)
                                        },
                                    ) { padding ->
                                        Box(
                                            Modifier.padding(padding)
                                                .consumeWindowInsets(padding)
                                                .imePadding()
                                                .graphicsLayer {
                                                    scaleX = reveal.value
                                                    scaleY = reveal.value
                                                }
                                        ) {
                                            body(screen, state)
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
            // One place for every notice, above the tab bar, so an Undo outlives its screen.
            SnackbarHost(
                snackbars,
                Modifier.fillMaxSize()
                    .wrapContentHeight(androidx.compose.ui.Alignment.Bottom)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = if (onTabs) 152.dp else 72.dp),
            )
        }
    }
}

/**
 * Activity, Calls, Messages and Contacts side by side. A sideways swipe turns to the next one and
 * the tab bar follows the finger. Each page keeps its own header, so the header moves with it.
 */
@Composable
private fun Tabs(
    tab: Page,
    turn: (Page) -> Unit,
    badges: Map<Page, Int>,
    reduced: Boolean,
    bars: Boolean,
    go: (Screen) -> Unit,
    page: @Composable (Page) -> Unit,
) {
    val pager = rememberPagerState(tabs.indexOf(tab).coerceAtLeast(0)) { tabs.size }
    // A tab chosen elsewhere, by the tab bar or a link, turns the pager. Only a neighbour slides
    // in. A tab further away appears at once, so no page flashes past on the way.
    LaunchedEffect(tab) {
        val wanted = tabs.indexOf(tab)
        if (wanted >= 0 && pager.targetPage != wanted)
            if (reduced || kotlin.math.abs(wanted - pager.currentPage) > 1) pager.scrollToPage(wanted)
            else pager.animateScrollToPage(wanted)
    }
    // A swipe that settles on another page chooses that tab. The first value is only where the
    // pager started, and a link may have chosen another tab since.
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.drop(1).collect { turn(tabs[it]) } }
    // Back from Calls, Messages or Contacts goes to Activity first, as it did before.
    BackHandler(bars && tab != Page.Activity) { turn(Page.Activity) }
    // The icon pops as the tab bar moves to it, mid-swipe included.
    val pop = remember { Animatable(1f) }
    var shown by remember { mutableIntStateOf(pager.targetPage) }
    LaunchedEffect(pager.targetPage) {
        if (pager.targetPage != shown && !reduced) {
            pop.snapTo(.5f)
            pop.animateTo(1f, spring(.45f, 420f))
        }
        shown = pager.targetPage
    }
    val reveal = rememberReveal(!reduced)
    Scaffold(
        bottomBar = {
            if (bars)
                TabBar(tabs[pager.targetPage], badges, { pop.value }) { turn(it) }
        },
    ) { padding ->
        HorizontalPager(
            pager,
            Modifier.padding(padding).consumeWindowInsets(padding).imePadding().graphicsLayer {
                scaleX = reveal.value
                scaleY = reveal.value
            },
            // Selecting messages or dialling owns the whole screen until it ends.
            userScrollEnabled = bars,
            beyondViewportPageCount = 1,
            key = { tabs[it] },
        ) { i ->
            Column(Modifier.fillMaxSize()) {
                if (bars) Header(tabs[i], null, go)
                // A page out of sight lets go of the bars and of Back.
                CompositionLocalProvider(LocalPageActive provides (i == pager.targetPage)) {
                    Box(Modifier.weight(1f)) { page(tabs[i]) }
                }
            }
        }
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
        // The same three on every tab.
        if (page in tabs) {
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
                                val size = if (page == destination) pop() else 1f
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

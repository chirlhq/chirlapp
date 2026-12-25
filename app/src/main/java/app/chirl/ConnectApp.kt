package app.chirl

import app.chirl.look.*
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.*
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clip
import androidx.navigation.NavBackStackEntry
import kotlinx.coroutines.flow.drop

/** The four tabs are pages of one screen, so opening a tab goes back to it and turns to that page. */
private fun NavHostController.open(target: Screen, turn: (Page) -> Unit) {
    if (target.page in tabs) {
        popBackStack(Screen(Page.Activity), false)
        turn(target.page)
        return
    }
    if (currentBackStackEntry?.toRoute<Screen>() == target) return
    // The person is chosen, so Back from the chat goes to the list and not to choosing again.
    if (target.page == Page.Chat && currentBackStackEntry?.toRoute<Screen>()?.page == Page.NewMessage) popBackStack()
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
        model.notices.current.collectLatest { notice ->
            if (notice == null) return@collectLatest
            snackbars.currentSnackbarData?.dismiss()
            val answer =
                snackbars.showSnackbar(
                    notice.text,
                    notice.action,
                    duration = if (notice.long) SnackbarDuration.Long else SnackbarDuration.Short,
                )
            model.notices.seen(notice)
            if (answer == SnackbarResult.ActionPerformed) notice.act?.invoke()
        }
    }
    var onTabs by remember { mutableStateOf(true) }
    var besidePlus by remember { mutableStateOf(false) }
    val prefs = state.prefs
    val request = accessRequester(model::refresh)
    prefs?.let { LaunchedEffect(model) { model.places.firstLane(it.firstLane) } }
    ConnectTheme(prefs?.theme ?: "System", prefs?.reducedMotion == true, prefs?.haptics != false, prefs?.wallpaper == true, prefs?.black == true) {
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
                    var arrived by rememberSaveable { mutableStateOf(false) }
                    val texts = state.grants[Access.Sms] == Grant.Ready
                    val finish = { model.change { it.copy(onboarded = true) } }
                    val openMessages = {
                        // A link that started Chirl still waits, and it goes first.
                        if (launch == null) model.places.open(Screen(Page.Messages))
                        model.change { it.copy(onboarded = true, movedIn = true) }
                    }
                    // Texts are allowed, so the next page shows where they went.
                    val next = { if (texts) arrived = true else finish() }
                    if (arrived) {
                        BackHandler { arrived = false }
                        Scaffold { padding ->
                            Box(Modifier.padding(padding)) { MoveIn(state, model::retry, openMessages) }
                        }
                        return@Box
                    }
                    Scaffold { padding ->
                        Box(Modifier.padding(padding)) { Setup(state, request, first = true, finish = next) }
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
                        snapshotFlow { guard.ready }.collect { if (it != null) guard.take()?.let(go) }
                    }
                    var before by rememberSaveable { mutableStateOf<Page?>(null) }
                    LaunchedEffect(active) {
                        val page = active?.toRoute<Screen>()?.page ?: return@LaunchedEffect
                        // Leaving New message without choosing anyone gives up what was shared.
                        if (before == Page.NewMessage && page != Page.NewMessage) model.dropShared()
                        if (page == Page.Restore) model.openRestore()
                        else if (before == Page.Restore) model.leaveRestore()
                        before = page
                    }
                    LaunchedEffect(active) {
                        onTabs = active?.toRoute<Screen>()?.page?.let { it in tabs } ?: true
                        besidePlus = active?.toRoute<Screen>()?.page in plusPages
                    }
                    CompositionLocalProvider(LocalLeaveGuard provides guard) {
                    val shown = active?.toRoute<Screen>()
                    // Room for the list and a page side by side, as on an unfolded phone.
                    val wide = twoPanes()
                    val colors = MaterialTheme.colorScheme
                    val band by
                        androidx.compose.animation.animateColorAsState(
                            when (shown?.page.takeUnless { wide }) {
                                Page.Timeline -> state.directory.person(shown?.id)?.let { hueOf(it).shape } ?: colors.background
                                Page.Unknown -> hueOf(null).shape
                                // The top of a chat has a quiet ground of its own.
                                Page.Chat -> colors.surfaceContainerLow
                                else -> colors.background
                            },
                            if (prefs.reducedMotion) snap() else androidx.compose.animation.core.tween(180),
                            label = "band",
                        )
                    val body: @Composable (Screen, AppState, NavBackStackEntry?, Bars) -> Unit = { route, state, entry, bars ->
                        when (route.page) {
                            Page.Setup ->
                                Setup(state, request) {
                                    nav.popBackStack()
                                    // Turned on later, so the same page follows here.
                                    if (state.grants[Access.Sms] == Grant.Ready && !prefs.movedIn)
                                        go(Screen(Page.MoveIn))
                                }
                            Page.MoveIn ->
                                MoveIn(state, model::retry) {
                                    model.change { it.copy(movedIn = true) }
                                    nav.popBackStack()
                                    go(Screen(Page.Messages))
                                }
                            Page.Calls,
                            Page.Dial ->
                                app.chirl.phone.CallsScreen(
                                    state,
                                    model,
                                    go,
                                    dial,
                                    { dial = null },
                                    { bars.dialling = it },
                                )
                            Page.Messages,
                            Page.NewMessage,
                            Page.Trash,
                            Page.Codes,
                            Page.Archived,
                            Page.Starred,
                            Page.Chat ->
                                app.chirl.chat.MessagingScreen(
                                    route,
                                    state,
                                    go,
                                    model,
                                    back = { nav.popBackStack() },
                                    covering = { bars.covered = it },
                                )
                            Page.Timeline,
                            Page.Unknown,
                            Page.Details ->
                                PersonScreen(route, state, model, go) { back.onBackPressed() }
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
                            Page.Backup -> BackupScreen(model, go)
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
                            Page.Upcoming -> UpcomingScreen(state, go)
                            Page.Finance -> MoneyScreen(state, model, go)
                            Page.Accounts -> AccountsScreen(state, model, go)
                            Page.Transaction -> PaymentScreen(route, state, model, go)
                            Page.Trip -> TripScreen(route.id.orEmpty(), state, model, go)
                            Page.Rules -> app.chirl.chat.RulesScreen(state, model::change)
                            Page.Scheduled ->
                                app.chirl.chat.ScheduledList(state, go, model)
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
                                    if (nav.currentBackStackEntry == entry)
                                        nav.popBackStack()
                                }
                            Page.Notes -> NotesScreen(state, model, go)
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
                                    if (state.people == Content.Loading) Loading()
                                    else CenterMessage("This contact is no longer on your phone.", model::retry)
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
                                ) {
                                    back.onBackPressed()
                                }
                        }
                    }
                    val open: (Screen) -> Unit = { target ->
                        // Beside the list there is one open page, so a new one takes its place.
                        if (wide && target.page !in tabs && target.page != Page.Dial) {
                            if (shown != target && !guard.ask(target)) {
                                nav.popBackStack(Screen(Page.Activity), false)
                                go(target)
                            }
                        } else go(target)
                    }
                    val trail = remember { FaceTrail() }
                    val tabBars = remember { Bars() }
                    val tabPages: @Composable () -> Unit = {
                        Tabs(
                            tab,
                            { tab = it },
                            badges(state),
                            prefs.reducedMotion,
                            bars = !tabBars.covered && !tabBars.dialling,
                            rail = wide,
                            go = open,
                        ) { page ->
                            holder.SaveableStateProvider(page.name) {
                                val route = Screen(page)
                                CompositionLocalProvider(LocalFaceTrail provides trail) { body(route, heldAway(state), null, tabBars) }
                            }
                        }
                    }
                    // A person's page carries its colour up behind the clock.
                    Column(Modifier.background(band).statusBarsPadding()) {
                        app.chirl.phone.OngoingCall()
                        Row(Modifier.weight(1f)) {
                        if (wide) Box(Modifier.width(LIST).fillMaxHeight()) { tabPages() }
                        CompositionLocalProvider(
                            LocalFaceTrail provides trail,
                            LocalPaneRoot provides (wide && nav.previousBackStackEntry?.toRoute<Screen>()?.page in tabs),
                            LocalPanes provides wide,
                        ) {
                        NavHost(
                            navController = nav,
                            startDestination = Screen(Page.Activity),
                            modifier = Modifier.weight(1f).padding(top = if (wide) 20.dp else 0.dp, end = if (wide) 20.dp else 0.dp),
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
                                val bars = remember { Bars() }
                                if (screen.page in tabs) {
                                    if (wide) NobodyYet() else tabPages()
                                }
                                else {
                                    val reveal = rememberReveal(!prefs.reducedMotion)
                                    val head = remember { Head() }
                                    CompositionLocalProvider(LocalHead provides head) {
                                    // Each screen owns its bars, so a whole screen moves as one.
                                    Scaffold(
                                        topBar = {
                                            if (screen.page !in ownHeader && !bars.covered)
                                                Header(screen.page, { back.onBackPressed() }, go, head)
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
                                            body(screen, state, entry, bars)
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
                    .padding(bottom = if (onTabs) 152.dp else if (besidePlus) PlusPlace.Bottom + 2.dp else 72.dp, end = if (besidePlus) PlusPlace.Beside else 0.dp),
            ) {
                NoticeBar(it.visuals.message, it.visuals.actionLabel, it::performAction)
            }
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
    /** The tabs stand at the side, because a page is open beside this list. */
    rail: Boolean,
    go: (Screen) -> Unit,
    page: @Composable (Page) -> Unit,
) {
    val pager = rememberPagerState(tabs.indexOf(tab).coerceAtLeast(0)) { tabs.size }
    // Where the green pill is, in tabs. A tap sends it across on its own spring, also past the tabs between.
    val place = remember { Animatable(pager.currentPage.toFloat()) }
    // The tap that moves the pill now. Null while it follows the pages.
    var trip by remember { mutableStateOf<Any?>(null) }
    // A tab chosen elsewhere, by the tab bar or a link, turns the pager. Only a neighbour slides
    // in. A tab further away appears at once, so no page flashes past on the way.
    LaunchedEffect(tab) {
        val wanted = tabs.indexOf(tab)
        if (wanted < 0 || pager.targetPage == wanted) return@LaunchedEffect
        val mine = Any()
        trip = mine
        try {
            if (reduced) pager.scrollToPage(wanted)
            else coroutineScope {
                val far = kotlin.math.abs(wanted - pager.currentPage) > 1
                // Building a page that was not beside this one takes a moment. The pill starts after
                // it, or that moment would swallow the slide.
                if (far) {
                    pager.scrollToPage(wanted)
                    withFrameNanos {}
                }
                launch { place.animateTo(wanted.toFloat(), Springs.tab()) }
                if (!far) pager.animateScrollToPage(wanted, animationSpec = Springs.tab())
            }
        } finally {
            // A newer tap may have taken over already.
            if (trip === mine) trip = null
        }
    }
    // Under a finger the pill is exactly where the pages are.
    LaunchedEffect(pager) {
        snapshotFlow { if (trip != null) null else pager.currentPage + pager.currentPageOffsetFraction }
            .collect { if (it != null) place.snapTo(it) }
    }
    // A finger on the pages takes the pill along at once, also in the middle of a trip.
    LaunchedEffect(pager) {
        pager.interactionSource.interactions.collect { if (it is DragInteraction.Start) trip = null }
    }
    // Wherever the pages come to rest is the chosen tab, also when a finger stopped a trip and sent
    // it back. The short wait lets a second quick tap start before the first one counts as over.
    LaunchedEffect(pager) {
        // Pages that never moved have nothing to say. A link may be choosing the first tab right now.
        var moved = false
        snapshotFlow { trip != null || pager.isScrollInProgress }.collectLatest { busy ->
            if (busy) moved = true
            else if (moved) {
                withFrameNanos {}
                turn(tabs[pager.currentPage])
            }
        }
    }
    // Back from Calls, Messages or Contacts goes to Activity first, as it did before.
    BackHandler(bars && tab != Page.Activity) { turn(Page.Activity) }
    // At the side there is no travelling pill, so the icon pops instead.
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
    Row {
    if (rail) Rail(tabs[pager.targetPage], badges, { pop.value }, go) { turn(it) }
    Scaffold(
        bottomBar = {
            if (bars && !rail)
                Box {
                    // The list fades out just above the tabs instead of ending at an edge.
                    val page = MaterialTheme.colorScheme.background
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to page.copy(alpha = 0f), .3f to page)))
                    Box(Modifier.padding(top = FADE)) {
                        TabBar(tabs[pager.targetPage], badges, { place.value }, go) { turn(it) }
                    }
                }
        },
    ) { padding ->
        HorizontalPager(
            pager,
            Modifier.padding(
                    top = padding.calculateTopPadding(),
                    bottom = (padding.calculateBottomPadding() - if (bars && !rail) FADE else 0.dp).coerceAtLeast(0.dp),
                )
                .consumeWindowInsets(padding).imePadding().graphicsLayer {
                scaleX = reveal.value
                scaleY = reveal.value
            },
            // Selecting messages or dialling owns the whole screen until it ends.
            userScrollEnabled = bars,
            beyondViewportPageCount = 1,
            key = { tabs[it] },
        ) { i ->
            Column(Modifier.fillMaxSize()) {
                val head = remember { Head() }
                if (bars) Header(tabs[i], null, go, head)
                // A page out of sight lets go of the bars and of Back.
                CompositionLocalProvider(LocalPageActive provides (i == pager.targetPage), LocalHead provides head) {
                    Box(Modifier.weight(1f)) { page(tabs[i]) }
                }
            }
        }
    }
    }
}

/** How far a list runs on under the edge of the tabs. */
private val FADE = 26.dp

/** Pages with the yellow button in the corner. A notice stands beside it and not on it. */
private val plusPages = setOf(Page.Reminders, Page.Notes)

/** Pages that draw their own top, with Back in it. */
private val ownHeader = setOf(Page.Chat, Page.Timeline, Page.Unknown, Page.Search, Page.MoveIn)

@Composable
private fun Header(page: Page, back: (() -> Unit)?, go: (Screen) -> Unit, head: Head? = null) {
    Row(
        Modifier.fillMaxWidth()
            .padding(start = if (page in tabs && page != Page.Activity) 20.dp else 16.dp, end = 16.dp)
            .heightIn(min = if (page == Page.Activity) 64.dp else 56.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (back != null) 12.dp else 0.dp),
    ) {
        if (back != null) BackButton(back)
        if (page == Page.Activity) {
            BrandMark()
            Spacer(Modifier.width(9.dp))
        }
        head?.lead?.invoke()
        Column(Modifier.weight(1f)) {
            Text(
                head?.title ?: page.title,
                Modifier.semantics { heading() },
                maxLines = if (cramped()) 2 else 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                style =
                    MaterialTheme.typography.headlineMedium.let {
                        when {
                            head?.lead != null -> it.copy(fontSize = 20.sp, lineHeight = 24.sp)
                            // Two lines stand closer together.
                            head?.detail != null -> it.copy(fontSize = 24.sp, lineHeight = 29.sp)
                            back != null -> it.copy(fontSize = 24.sp, lineHeight = 32.sp)
                            page == Page.Activity || page == Page.Messages -> it.copy(fontSize = 28.sp, lineHeight = 36.sp)
                            else -> it.copy(fontSize = 32.sp, lineHeight = 40.sp)
                        }
                    },
            )
            head?.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        head?.end?.invoke()
        // Contacts has its own search field under the title.
        if (page in tabs && page != Page.Contacts)
            SpringIconButton({ go(Screen(Page.Search)) }) { Icon(Glyph.Search, "Search") }
        head?.end?.invoke()
        // Messages fills its own end, with these two in its menu.
        if (page == Page.Messages) return@Row
        if (page == Page.Activity)
            SpringIconButton({ go(Screen(Page.Notifications)) }) { Icon(Glyph.Bell, "Notifications") }
        if (page == Page.Calls)
            SpringIconButton({ go(Screen(Page.Calling)) }) { Icon(Glyph.Sliders, "Call settings") }
        else if (page in tabs)
            SpringIconButton({ go(Screen(Page.Settings)) }) { Icon(Glyph.Sliders, "Settings") }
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

/** The same tabs at the side of a wide screen, where the thumbs are. */
@Composable
private fun Rail(page: Page, badges: Map<Page, Int>, pop: () -> Float, go: (Screen) -> Unit, select: (Page) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Capped {
        Column(
            Modifier.width(92.dp).fillMaxHeight().navigationBarsPadding().padding(vertical = 20.dp),
            Arrangement.spacedBy(12.dp),
            androidx.compose.ui.Alignment.CenterHorizontally,
        ) {
            MakeButton(page, 60.dp, go)
            Spacer(Modifier.height(8.dp))
            Column(Modifier.selectableGroup(), Arrangement.spacedBy(12.dp)) {
                tabs.forEachIndexed { i, tab ->
                    val on = tab == page
                    val count = badges[tab] ?: 0
                    Column(
                        Modifier.width(84.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .selectable(on, role = Role.Tab) { select(tab) }
                            .semantics { if (count > 0) stateDescription = "$count new" },
                        Arrangement.spacedBy(5.dp),
                        androidx.compose.ui.Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(60.dp, 44.dp).background(if (on) colors.primary else Color.Transparent, RoundedCornerShape(22.dp)),
                            androidx.compose.ui.Alignment.Center,
                        ) {
                            BadgedBox({ if (count > 0 && !on) Badge(containerColor = colors.primary, contentColor = colors.onPrimary) { Text(if (count > 99) "99+" else "$count") } }) {
                                Icon(
                                    tabIcons[i],
                                    null,
                                    Modifier.graphicsLayer {
                                        val size = if (on) pop() else 1f
                                        scaleX = size
                                        scaleY = size
                                    },
                                    if (on) colors.onPrimary else colors.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            if (i == 0) "Activity" else tab.title,
                            maxLines = 1,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (on) colors.onSurface else colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

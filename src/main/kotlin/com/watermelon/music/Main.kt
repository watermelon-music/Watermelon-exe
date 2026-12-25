package com.watermelon.music

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.watermelon.music.data.AuthRepository
import com.watermelon.music.data.UpdateState
import com.watermelon.music.data.Updater
import com.watermelon.music.data.audio.YtDlp
import com.watermelon.music.data.signedInUser
import com.watermelon.music.data.listening.ListeningTracker
import com.watermelon.music.navigation.NavController
import com.watermelon.music.navigation.Screen
import com.watermelon.music.ui.artist.ArtistScreen
import com.watermelon.music.ui.auth.*
import com.watermelon.music.ui.components.*
import com.watermelon.music.ui.home.HomeScreen
import com.watermelon.music.ui.home.HomeViewModel
import com.watermelon.music.ui.leaderboard.LeaderboardScreen
import com.watermelon.music.ui.library.*
import com.watermelon.music.ui.listening.ListeningStatsScreen
import com.watermelon.music.ui.listening.RecapScreen
import com.watermelon.music.ui.player.BottomPlayer
import com.watermelon.music.ui.player.FullScreenPlayerScreen
import com.watermelon.music.ui.player.PlayerViewModel
import com.watermelon.music.ui.premium.PremiumScreen
import com.watermelon.music.ui.profile.ProfileScreen
import com.watermelon.music.ui.radio.RadioScreen
import com.watermelon.music.ui.search.SearchScreen
import com.watermelon.music.ui.settings.SettingsScreen
import kotlinx.coroutines.launch

@Composable
fun App(
    player: PlayerViewModel, auth: AuthViewModel, home: HomeViewModel, nav: NavController,
    searchQuery: String, onSearchQuery: (String) -> Unit, onQuit: () -> Unit
) {
    var fullScreen by remember { mutableStateOf(false) }
    var queueOpen by remember { mutableStateOf(false) }
    val playing by player.currentSong.collectAsState()
    LaunchedEffect(playing != null) { if (playing != null) queueOpen = true }
    LaunchedEffect(nav.currentScreen) { fullScreen = false }
    LaunchedEffect(Unit) {
        signedInUser().collect { if (it == null && !nav.currentScreen.isAuth) nav.navigate(Screen.Login) }
    }
    LaunchedEffect(nav.currentScreen.isAuth) { if (nav.currentScreen.isAuth) player.stop() }

    MaterialTheme {
        Box(Modifier.fillMaxSize().background(Colors.background)) {
            if (home.maintenance && !nav.currentScreen.isAuth) {
                EmptyNote(Icons.Default.Build, "Watermelon is being updated", "We'll be back soon. Your songs, playlists and downloads are safe.", Modifier.align(Alignment.Center)) {
                    ActionButton("Try again") { home.checkNews() }
                }
            } else Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    if (fullScreen) FullScreenPlayerScreen(player) { fullScreen = false }
                    else {
                        if (!nav.currentScreen.isAuth) Sidebar(nav)
                        Box(Modifier.weight(1f).fillMaxHeight()) { Content(player, auth, home, nav, searchQuery, onSearchQuery, onQuit) }
                        if (queueOpen && playing != null && !nav.currentScreen.isAuth) RightPanel(player) { queueOpen = false }
                    }
                }
                if (!nav.currentScreen.isAuth) BottomPlayer(
                    player, queueOpen && !fullScreen, onQueue = { if (fullScreen) { fullScreen = false; queueOpen = true } else queueOpen = !queueOpen },
                    onFullScreen = { fullScreen = !fullScreen }, onArtist = { nav.navigate(Screen.Artist(it.artist)) }
                )
            }
            if (!home.maintenance || nav.currentScreen.isAuth) AppOverlays(player, nav)
        }
    }
}

@Composable
private fun Content(
    player: PlayerViewModel, auth: AuthViewModel, home: HomeViewModel, nav: NavController,
    searchQuery: String, onSearchQuery: (String) -> Unit, onQuit: () -> Unit
) {
    when (val screen = nav.currentScreen) {
        is Screen.Splash -> Box(Modifier.fillMaxSize(), Alignment.Center) { Image(painterResource("watermelon_icon.png"), "Watermelon", Modifier.size(120.dp)) }
        is Screen.Login -> LoginScreen(
            onNavigateToRegister = { nav.navigate(Screen.Register) }, onNavigateToForgotPassword = { nav.navigate(Screen.ForgotPassword) },
            onAuthSuccess = { nav.navigate(Screen.Home) }, viewModel = auth
        )
        is Screen.Register -> RegisterScreen(
            onNavigateToLogin = { nav.navigate(Screen.Login) }, onAuthSuccess = { nav.navigate(Screen.EmailVerification) }, viewModel = auth
        )
        is Screen.ForgotPassword -> ForgotPasswordScreen(onNavigateToLogin = { nav.navigate(Screen.Login) }, viewModel = auth)
        is Screen.EmailVerification -> EmailVerificationScreen(
            onVerified = { nav.navigate(Screen.Home) }, onBackToLogin = { nav.navigate(Screen.Login) }, viewModel = auth
        )
        is Screen.Home -> HomeScreen(home, player, nav)
        is Screen.Search -> SearchScreen(player, nav, searchQuery, onSearchQuery)
        is Screen.Profile -> ProfileScreen(nav)
        is Screen.Library -> LibraryScreen(player, nav)
        is Screen.LikedSongs -> LikedSongsScreen(player)
        is Screen.Downloads -> DownloadsScreen(player)
        is Screen.Playlist -> PlaylistScreen(screen.id, player, nav)
        is Screen.Artist -> ArtistScreen(screen, player)
        is Screen.Leaderboard -> LeaderboardScreen()
        is Screen.Radio -> RadioScreen(player)
        is Screen.Premium -> PremiumScreen()
        is Screen.Settings -> SettingsScreen(player, nav, onQuit)
        is Screen.Stats -> ListeningStatsScreen(onOpenRecap = { nav.navigate(Screen.Recap) })
        is Screen.Recap -> RecapScreen(onClose = { nav.popBackStack() })
    }
}

/** Space plays and pauses, up and down change the volume, Ctrl with left and right changes song. */
private fun playerKey(event: KeyEvent, player: PlayerViewModel, nav: NavController): Boolean {
    // While someone is typing, these keys belong to the text.
    if (event.type != KeyEventType.KeyDown || AppUi.typing || nav.currentScreen.isAuth) return false
    // The music was moved to another device: the keys act there.
    player.remote.target.value?.let { there ->
        val volume = there.state?.volume ?: 1f
        when (event.key) {
            Key.Spacebar -> player.remote.toggle()
            Key.DirectionUp -> player.remote.volume((volume + 0.1f).coerceAtMost(1f))
            Key.DirectionDown -> player.remote.volume((volume - 0.1f).coerceAtLeast(0f))
            Key.DirectionRight -> if (event.isCtrlPressed) player.remote.next() else return false
            Key.DirectionLeft -> if (event.isCtrlPressed) player.remote.previous() else return false
            else -> return false
        }
        return true
    }
    when (event.key) {
        Key.Spacebar -> player.togglePlayPause()
        Key.DirectionUp -> player.setVolume(player.volume.value + 0.1f)
        Key.DirectionDown -> player.setVolume(player.volume.value - 0.1f)
        Key.DirectionRight -> if (event.isCtrlPressed) player.playNext() else return false
        Key.DirectionLeft -> if (event.isCtrlPressed) player.playPrevious() else return false
        else -> return false
    }
    return true
}

fun main() = application {
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory()) }.build()
    }
    val player = remember { PlayerViewModel() }
    val auth = remember { AuthViewModel() }
    val home = remember { HomeViewModel() }
    val nav = remember { NavController(Screen.Splash) }
    val windowState = rememberWindowState(placement = WindowPlacement.Maximized)

    Window(
        onCloseRequest = ::exitApplication, state = windowState, title = "Watermelon", icon = painterResource("watermelon_icon.png"),
        undecorated = true, onPreviewKeyEvent = { playerKey(it, player, nav) }
    ) {
        var searchQuery by remember { mutableStateOf("") }
        LaunchedEffect(Unit) {
            ListeningTracker.startUploads()
            launch { YtDlp.keepFresh() }
            launch {
                if (!Updater.installed) return@launch
                Updater.check()
                (Updater.state.value as? UpdateState.Available)?.let { AppUi.say("Version ${it.version} is ready. Install it in Settings.") }
            }
            nav.navigate(if (AuthRepository().checkSession()) Screen.Home else Screen.Login)
        }
        Column(Modifier.fillMaxSize()) {
            CustomTitleBar(
                state = windowState, onClose = ::exitApplication, navController = nav, searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it; if (it.isNotEmpty()) nav.navigate(Screen.Search) }
            )
            App(player, auth, home, nav, searchQuery, { searchQuery = it }, ::exitApplication)
        }
    }
}

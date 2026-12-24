package com.watermelon.music.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

sealed class Screen {
    object Splash : Screen()
    object Login : Screen()
    object Register : Screen()
    object ForgotPassword : Screen()
    object EmailVerification : Screen()
    object Home : Screen()
    object Search : Screen()
    object Profile : Screen()
    object Library : Screen()
    object LikedSongs : Screen()
    data class Playlist(val id: String) : Screen()
    /** [url] is the artist's channel when it is known; otherwise the artist is found by name. */
    data class Artist(val name: String, val url: String? = null) : Screen()
    object Downloads : Screen()
    object Leaderboard : Screen()
    object Radio : Screen()
    object Premium : Screen()
    object Stats : Screen()
    object Recap : Screen()
    object Settings : Screen()

    val isAuth get() = this is Splash || this is Login || this is Register || this is ForgotPassword || this is EmailVerification
}

class NavController(initialScreen: Screen) {
    var currentScreen: Screen by mutableStateOf(initialScreen)
        private set

    private val backStack = mutableListOf<Screen>()
    private val forwardStack = mutableListOf<Screen>()

    fun navigate(screen: Screen) {
        if (currentScreen == screen) return
        // Signing in or out starts fresh: "back" must not lead to the other side.
        if (currentScreen.isAuth != screen.isAuth) backStack.clear() else backStack.add(currentScreen)
        forwardStack.clear()
        currentScreen = screen
    }

    fun popBackStack(): Boolean {
        val back = backStack.removeLastOrNull() ?: return false
        forwardStack.add(currentScreen)
        currentScreen = back
        return true
    }

    fun goForward(): Boolean {
        val next = forwardStack.removeLastOrNull() ?: return false
        backStack.add(currentScreen)
        currentScreen = next
        return true
    }
}

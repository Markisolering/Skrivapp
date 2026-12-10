package se.skrivapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import se.skrivapp.background.BackgroundWork
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import se.skrivapp.ui.ArchiveScreen
import se.skrivapp.ui.CharacterEditScreen
import se.skrivapp.ui.CharactersScreen
import se.skrivapp.ui.ChatListScreen
import se.skrivapp.ui.ChatScreen
import se.skrivapp.ui.ScenarioScreen
import se.skrivapp.ui.SettingsScreen
import se.skrivapp.ui.StudioScreen
import se.skrivapp.ui.theme.SkrivTheme

class MainActivity : ComponentActivity() {
    /** Chatt att öppna (t.ex. från en "klart"-notis). */
    private val openChat = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openChat.value = intent?.let(::targetRoute)
        // Notiser behövs för att visa att bilder/video skapas i bakgrunden (Android 13+).
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { SkrivTheme { AppNav(openChat) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        targetRoute(intent)?.let { openChat.value = it }
    }
}

/** Skärmen som en notis vill öppna: en särskild skärm, eller en chatt. */
private fun targetRoute(intent: Intent): String? =
    intent.getStringExtra(BackgroundWork.EXTRA_ROUTE)
        ?: intent.getStringExtra(BackgroundWork.EXTRA_CHAT)?.let { "chat/$it" }

@Composable
private fun AppNav(openChat: MutableState<String?>) {
    val nav = rememberNavController()
    LaunchedEffect(openChat.value) {
        openChat.value?.let { route ->
            openChat.value = null
            nav.navigate(route) { launchSingleTop = true }
        }
    }
    NavHost(navController = nav, startDestination = "chats") {
        composable("chats") {
            ChatListScreen(
                openChat = { nav.navigate("chat/$it") },
                openCharacters = { nav.navigate("characters") },
                openSettings = { nav.navigate("settings") },
                openStudio = { nav.navigate("studio") },
                openArchive = { nav.navigate("archive") },
                openScenario = { nav.navigate("scenario") },
            )
        }
        composable("scenario") {
            ScenarioScreen(
                back = { nav.popBackStack() },
                openChat = { id -> nav.navigate("chat/$id") { popUpTo("chats") } },
            )
        }
        composable("archive") {
            ArchiveScreen(back = { nav.popBackStack() }, openChat = { nav.navigate("chat/$it") })
        }
        composable("studio") {
            StudioScreen(back = { nav.popBackStack() })
        }
        composable("chat/{id}") { entry ->
            ChatScreen(
                chatId = entry.arguments?.getString("id").orEmpty(),
                back = { nav.popBackStack() },
                openSettings = { nav.navigate("settings") },
            )
        }
        composable("characters") {
            CharactersScreen(
                back = { nav.popBackStack() },
                edit = { nav.navigate("character/$it") },
            )
        }
        composable("character/{id}") { entry ->
            CharacterEditScreen(
                characterId = entry.arguments?.getString("id").orEmpty(),
                back = { nav.popBackStack() },
            )
        }
        composable("settings") {
            SettingsScreen(back = { nav.popBackStack() })
        }
    }
}

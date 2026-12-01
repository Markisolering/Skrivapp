package se.skrivapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import se.skrivapp.ui.CharacterEditScreen
import se.skrivapp.ui.CharactersScreen
import se.skrivapp.ui.ChatListScreen
import se.skrivapp.ui.ChatScreen
import se.skrivapp.ui.SettingsScreen
import se.skrivapp.ui.StudioScreen
import se.skrivapp.ui.theme.SkrivTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SkrivTheme { AppNav() } }
    }
}

@Composable
private fun AppNav() {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = "chats") {
        composable("chats") {
            ChatListScreen(
                openChat = { nav.navigate("chat/$it") },
                openCharacters = { nav.navigate("characters") },
                openSettings = { nav.navigate("settings") },
                openStudio = { nav.navigate("studio") },
            )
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

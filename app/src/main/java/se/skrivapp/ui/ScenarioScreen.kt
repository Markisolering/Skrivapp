package se.skrivapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import se.skrivapp.ai.Scenario
import se.skrivapp.ai.ScenarioRequest
import se.skrivapp.ai.ScenarioSlot
import se.skrivapp.data.Gender
import se.skrivapp.ui.theme.Glass
import se.skrivapp.ui.theme.characterColor

/** Slumpa ett scenario: du väljer antal, kön och (delvis) utseende – AI:n skapar resten. */
@Composable
fun ScenarioScreen(back: () -> Unit, openChat: (String) -> Unit) {
    val application = app()
    val g = Glass.colors
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var count by remember { mutableIntStateOf(2) }
    val slots = remember { mutableStateListOf(*Array(6) { ScenarioSlot() }) }
    var theme by remember { mutableStateOf("") }
    var fillAppearance by remember { mutableStateOf(true) }
    var relationships by remember { mutableStateOf(true) }
    var setting by remember { mutableStateOf(true) }
    var goal by remember { mutableStateOf(true) }
    var portraits by remember { mutableStateOf(false) }
    val canPortraits = remember { application.ai.canGenerateImages() }

    var result by remember { mutableStateOf<Scenario?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val loading = job?.isActive == true

    LaunchedEffect(error) { error?.let { snackbar.showSnackbar(it); error = null } }

    fun generate() {
        val req = ScenarioRequest(
            slots = slots.take(count), theme = theme,
            fillAppearance = fillAppearance, relationships = relationships && count > 1, setting = setting, goal = goal,
        )
        job = scope.launch {
            try {
                result = application.ai.generateScenario(req)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Något gick fel"
            } finally {
                job = null
            }
        }
    }

    GlassScaffold(
        title = if (result != null) "Ditt scenario" else "Slumpa scenario",
        onBack = { if (result != null) result = null else back() },
        snackbar = snackbar,
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (result == null) {
                    GlassButton(
                        if (loading) "Skapar…" else "Slumpa scenario", icon = Icons.Default.Casino, prominent = true,
                        enabled = !loading, modifier = Modifier.weight(1f), onClick = { generate() },
                    )
                } else {
                    GlassButton("Slumpa igen", icon = Icons.Default.Casino, enabled = !loading,
                        modifier = Modifier.weight(1f), onClick = { generate() })
                    GlassButton("Skapa chatt", icon = Icons.Default.Check, prominent = true, enabled = !loading,
                        modifier = Modifier.weight(1f), onClick = {
                            val id = application.scenarios.create(result!!, portraits = portraits && canPortraits)
                            openChat(id)
                        })
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = g.accent)
                    Text("AI:n skapar karaktärer och sammanhang…", Modifier.padding(start = 10.dp), color = g.secondaryText)
                }
            }
            val r = result
            if (r != null) ScenarioPreview(r) else {
                // ---------------------------------------------------------- formulär
                GlassSection("Hur många?") {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        (1..6).forEach { n -> GlassPill("$n", count == n, { count = n }) }
                    }
                }
                (0 until count).forEach { i ->
                    val slot = slots[i]
                    GlassSection("Karaktär ${i + 1}", footer = if (i == 0) "Lämna tomt för att låta AI:n välja." else null) {
                        GlassTextField(
                            value = slot.name, onValueChange = { slots[i] = slot.copy(name = it) },
                            label = "Namn", placeholder = "Valfritt",
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Text("Kön", style = MaterialTheme.typography.labelMedium, color = g.secondaryText,
                                modifier = Modifier.padding(start = 4.dp, bottom = 5.dp))
                            GlassSegmented(
                                listOf(Gender.FEMALE to "Kvinna", Gender.MALE to "Man", Gender.UNSPECIFIED to "Slumpa"),
                                slot.gender, { slots[i] = slot.copy(gender = it) },
                            )
                        }
                        GlassTextField(
                            value = slot.appearance, onValueChange = { slots[i] = slot.copy(appearance = it) },
                            label = "Utseende", placeholder = "T.ex. \"rött lockigt hår, glasögon\" – eller tomt",
                            singleLine = false, minLines = 2, maxLines = 4,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
                GlassSection("Tema") {
                    GlassTextField(
                        value = theme, onValueChange = { theme = it },
                        placeholder = "T.ex. \"deckare på 1920-talet\", \"rymdstation\", \"mysig by\" – eller tomt",
                        singleLine = false, minLines = 1, maxLines = 3,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                GlassSection(
                    "Låt AI:n skapa",
                    footer = "Personligheter skapas alltid. Allt hamnar i karaktärskorten och chattens scen, där du kan ändra det efteråt.",
                ) {
                    GlassToggleRow("Fyll i utseende", fillAppearance, { fillAppearance = it },
                        help = "AI:n utvecklar det du skrivit eller hittar på. Av = ditt utseende används som det är.")
                    Hairline()
                    GlassToggleRow("Relationer", relationships && count > 1, { relationships = it },
                        help = if (count > 1) "Hur karaktärerna känner varandra och vad som spänner mellan dem."
                        else "Kräver minst två karaktärer.")
                    Hairline()
                    GlassToggleRow("Sammanhang", setting, { setting = it }, help = "Plats, situation och bakgrund.")
                    Hairline()
                    GlassToggleRow("Mål", goal, { goal = it },
                        help = "Något karaktärerna strävar mot, så att berättelsen får riktning.")
                    Hairline()
                    GlassToggleRow(
                        "Porträtt", portraits && canPortraits, { portraits = it },
                        help = if (canPortraits) "Skapas i bakgrunden med din bild-AI när chatten skapats."
                        else "Kräver en bild-AI under Inställningar.",
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ScenarioPreview(r: Scenario) {
    val g = Glass.colors
    if (r.title.isNotBlank()) {
        Text(r.title, style = MaterialTheme.typography.headlineSmall, color = g.text, modifier = Modifier.padding(start = 6.dp))
    }
    if (r.setting.isNotBlank()) {
        GlassSection("Sammanhang") {
            Text(r.setting, style = MaterialTheme.typography.bodyLarge, color = g.text, modifier = Modifier.padding(vertical = 10.dp))
        }
    }
    if (r.goal.isNotBlank()) {
        GlassSection("Mål") {
            Text(r.goal, style = MaterialTheme.typography.bodyLarge, color = g.text, modifier = Modifier.padding(vertical = 10.dp))
        }
    }
    r.characters.forEachIndexed { i, c ->
        GlassSection(null) {
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(characterColor(i)),
                    contentAlignment = Alignment.Center,
                ) { Text(c.name.take(1).uppercase(), color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold) }
                Column(Modifier.padding(start = 12.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleMedium, color = g.text)
                    Gender.swedish(c.gender).takeIf { it.isNotBlank() }?.let {
                        Text(it.replaceFirstChar { ch -> ch.uppercase() }, style = MaterialTheme.typography.labelMedium, color = g.secondaryText)
                    }
                }
            }
            Text(c.persona, style = MaterialTheme.typography.bodyMedium, color = g.text, modifier = Modifier.padding(top = 10.dp))
            if (c.appearance.isNotBlank()) {
                Text("Utseende: ${c.appearance}", style = MaterialTheme.typography.bodySmall, color = g.secondaryText,
                    modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
            } else Spacer(Modifier.height(12.dp))
        }
    }
    if (r.relationships.isNotEmpty()) {
        GlassSection("Relationer") {
            r.relationships.forEachIndexed { i, rel ->
                if (i > 0) Hairline()
                Column(Modifier.padding(vertical = 10.dp)) {
                    Text("${rel.a} & ${rel.b}", style = MaterialTheme.typography.titleSmall, color = g.text)
                    Text(rel.description, style = MaterialTheme.typography.bodyMedium, color = g.secondaryText)
                }
            }
        }
    }
}

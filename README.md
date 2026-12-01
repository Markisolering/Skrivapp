# Skrivapp

En Android-app för att chatta med en eller flera AI-karaktärer samtidigt, som i en gruppchatt.
Appen kan också generera bilder, videor och röster.

## Funktioner

- **Karaktärer**: skapa egna karaktärer med namn, personlighet, utseende, röst och färg.
  Du kan generera ett porträtt med AI eller välja en egen bild.
- **Gruppchattar**: välj vilka karaktärer som är med. Varje karaktär ser konversationen ur
  sitt eget perspektiv och reagerar på dig och på de andra.
  - Tryck på en deltagare överst för att **låta den svara nu** eller **pausa/aktivera** den.
  - **Fortsätt** låter alla aktiva karaktärer prata vidare utan att du skriver något.
  - Slå av *Svara automatiskt* i menyn om du vill bestämma själv vem som svarar.
  - Du kan ange en scen eller bakgrund för varje chatt.
- **Bilder och video**: under **+** i chatten. Lämna beskrivningen tom så skriver AI:n en
  prompt utifrån scenen. Du kan välja om bilden eller videon skickas av dig eller av en karaktär.
- **Röster**: tryck på högtalaren vid ett svar för att höra det, eller slå på *Läs upp svar automatiskt*.
  Varje karaktär kan ha en egen röst.
- Håll fingret på ett meddelande för att kopiera, redigera, radera eller generera ett nytt svar.

## API:er som stöds

| Funktion | Leverantör |
|---|---|
| Text | **Claude** (Anthropic, officiell SDK) eller **valfritt OpenAI-kompatibelt API** (OpenAI, OpenRouter, Groq, Mistral, LM Studio, Ollama m.fl.) |
| Bild | OpenAI Images API (`/images/generations`), t.ex. `gpt-image-1` |
| Video | OpenAI Videos API (`/videos`), t.ex. `sora-2` |
| Röst | OpenAI (`/audio/speech`) eller ElevenLabs |

Lägg in nycklar och modeller under **Inställningar** (kugghjulet). Nycklarna sparas bara lokalt
på telefonen.

Standardmodellen för Claude är `claude-opus-5-5` med effort `low`, som ger snabba svar i en chatt.
För Opus 5.5, Sonnet 5.5 och Fable 5.x används Anthropics *server-side fallback*: om
säkerhetsfiltret stoppar ett svar provar servern automatiskt med en reservmodell.

## Installera på telefonen

**Enklast:** varje push till GitHub bygger en APK med GitHub Actions.
1. Gå till fliken **Actions** i repot och öppna det senaste bygget av *Bygg APK*.
2. Ladda ner **Skrivapp-apk** under *Artifacts* och packa upp zip-filen.
3. Flytta `app-debug.apk` till telefonen och öppna den. Tillåt installation från okända källor om telefonen frågar.

> Varje bygge i GitHub Actions signeras med en ny debug-nyckel. Om Android vägrar uppdatera
> appen avinstallerar du den gamla versionen först. Då raderas också dina chattar.

**Med Android Studio:** öppna mappen, koppla in telefonen och tryck *Run*.

**Från kommandoraden** (kräver Android SDK och JDK 17+):

```bash
./gradlew assembleDebug
# APK:n hamnar i app/build/outputs/apk/debug/app-debug.apk
```

## Kodstruktur

```
app/src/main/java/se/skrivapp/
├── data/       Modeller (Character, Chat, Message, AppSettings) och lagring som JSON-filer
├── ai/         ChatBackends (Claude + OpenAI-kompatibel), MediaClients (bild/video/röst),
│               AiService och PromptBuilder (hur varje karaktär ser gruppchatten)
└── ui/         Jetpack Compose-skärmar: chattlista, chatt, karaktärer, inställningar
```

Kotlin, Jetpack Compose och Material 3. Kräver Android 8.0 (API 26) eller senare.

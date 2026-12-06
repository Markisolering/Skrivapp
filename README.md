# Skrivapp

En Android-app för att chatta med en eller flera AI-karaktärer samtidigt, som i en gruppchatt.
Appen kan också generera bilder, videor och röster.

## Funktioner

- **Karaktärer**: skapa egna karaktärer med namn, personlighet, utseende, röst och färg.
  Du kan generera ett porträtt med AI eller välja en egen bild.
- **Gruppchattar**: välj vilka karaktärer som är med. Varje karaktär ser konversationen ur
  sitt eget perspektiv och reagerar på dig och på de andra.
  - **Olika AI per karaktär**: välj Text-AI på karaktärens sida eller under Inställningar → Allmänt →
    *Karaktärernas text-AI*. Rubriken i chatten visar vilka AI som deltar.
  - **Reagerar karaktärerna på varandra?** (Inställningar): *Var för sig*, *Reagerar* (standard) eller
    *Pratar med varandra* (1–3 extra rundor sinsemellan efter att de svarat dig).
  - **Systemprompter**: en gemensam under Inställningar → Allmänt (gäller alla chattar) och en per chatt
    (⋯ → Systemprompt…). De läggs till ovanpå varje karaktärs personlighet, för alla AI.
  - **Nämn ett namn** så svarar bara den: "Astrid, vad tycker du?" eller "@Viktor …". Utan namn svarar alla aktiva.
  - Tryck på en deltagare överst för att **låta den svara nu** eller **pausa/aktivera** den.
  - **Fortsätt** låter alla aktiva karaktärer prata vidare utan att du skriver något.
  - Slå av *Svara automatiskt* i menyn om du vill bestämma själv vem som svarar.
  - Du kan ange en scen eller bakgrund för varje chatt.
- **Bilder och video**: under **+** i chatten. Lämna beskrivningen tom så skriver AI:n en
  prompt utifrån scenen. Du kan välja om bilden eller videon skickas av dig eller av en karaktär.
- **Röster**: tryck på högtalaren vid ett svar för att höra det, eller slå på *Läs upp svar automatiskt*.
  Varje karaktär kan ha en egen röst.
- Håll fingret på ett meddelande för att se **vilken AI som skrev texten, gjorde bilden/videon eller läste upp
  den** (leverantör och modell), och för att kopiera, redigera, radera eller generera ett nytt svar.
- **Karaktärerna kan skicka bilder**: be om en bild i chatten ("skicka en bild på…"), så skriver
  karaktären en bildbeskrivning som appen gör om till en riktig bild med din bildtjänst.
- **Hur karaktärerna ser ut på bilder** (Inställningar → Allmänt): *Beskrivningen* (standard) skickar
  utseendet från karaktärskortet, *Senaste bilden* använder senaste bilden av karaktären (eller porträttet)
  som förlaga, och *Chatt-AI:n beskriver* låter chatt-AI:n skriva en uppdaterad beskrivning utifrån chatten.
- **Arbetar i bakgrunden**: svar, bilder och video fortsätter när du lämnar appen (med en notis), och du
  får en notis när de är klara.
- **Arkiv** (bildikonen i chattlistan): alla bilder och videor från chattarna och Studio. Tryck för att
  visa (med vilken AI som gjorde den), håll in för att välja flera. Raderas de här försvinner de överallt. Raderar du en chatt finns
  dess bilder och videor kvar i arkivet ("Från borttagen chatt: …").
- **Slumpa scenario** (🎲 Slumpa i chattlistan): välj antal karaktärer, kön och – helt eller delvis –
  namn och utseende, samt tema. Välj vad AI:n ska skapa: fylla i utseende, relationer, sammanhang, mål och
  porträtt. Personligheter skapas alltid. Förhandsvisa, slumpa igen eller skapa karaktärerna och chatten direkt.
  Välj vilken AI som slumpar (OpenAI, Anthropic, Grok eller Egen AI). Slumpningen körs i bakgrunden – du kan
  lämna appen och får en notis när scenariot är klart; tryck på notisen för att komma till förhandsvisningen.
- **Studio** (stjärnikonen i chattlistan): beskriv bilder och videor fritt, utanför chattarna. Du kan ta med
  karaktärernas utseende. Allt hamnar i ett galleri; håll fingret på en bild för att se vilken AI som skapade
  den, spara den i telefonens galleri eller använda prompten igen. Genereringen fortsätter i bakgrunden.

## API:er som stöds

Under **Inställningar** finns en flik per leverantör: **Allmänt · OpenAI · Anthropic · Grok · Egen AI · Ex-Human**.
Under *Allmänt → Vem gör vad* väljer du vilken leverantör som sköter text, bild, video och röst.

| Flik | Används till |
|---|---|
| **Anthropic** | Text med Claude (officiell SDK). Standard: `claude-opus-5-5`, effort `low`. |
| **OpenAI** | Text, bild (`gpt-image-2.5-flare`), röst (`gpt-4o-mini-tts`) och video (`sora-2`). Tryck **Hämta mina modeller** för att välja bland kontots modeller. Om en modell pensioneras byter appen automatiskt till en tillgänglig och sparar valet. |
| **Grok** (xAI) | Text (`/chat/completions`, OpenAI-kompatibelt), bild (`/images/generations`) och video (`/videos/generations` + `GET /videos/{request_id}`). Bas-URL `https://api.x.ai/v1`. Finns en modell inte längre väljer appen automatiskt en tillgänglig; *Hämta mina modeller* visar kontots modeller. |
| **Egen AI** | "Ospecificerad AI": valfri tjänst med OpenAI-kompatibelt API (OpenRouter, Groq, Mistral, DeepSeek, LM Studio, Ollama …). Egen bas-URL, nyckel och modeller för text, bild, röst och video. |
| **Ex-Human** | Text (`/chatbot/v3/response`, modell `roleplay`/`realistic_chat`), bild (`/image/v1/generate_avatar`, eller `generate_gallery_image` med karaktärens porträtt så att personen känns igen), video (`/animations/v3/jobs` – en bild animeras med ljud) och röst (`/tts/v1/generate_speech`). Be om en bild i chatten så skickar karaktären en. **Spicy-läge (18+)** styr `allow_nsfw`/`nsfw_policy`. |
| ElevenLabs | Röst (väljs under Allmänt). |

För Opus 5.5, Sonnet 5.5 och Fable 5.x används Anthropics *server-side fallback*: om
säkerhetsfiltret stoppar ett svar provar servern automatiskt med en reservmodell.

> Ex-Human-stödet följer den publika dokumentationen på [docs.exh.ai](https://docs.exh.ai/llms.txt).

## Design

Gränssnittet är inspirerat av "liquid glass": genomskinliga, suddade paneler med ljusa kanter
över en mjuk färgad bakgrund, typsnittet Inter och följer telefonens ljusa/mörka läge.
Bakgrundsoskärpan görs med [Haze](https://github.com/chrisbanes/haze).

Skärmbilder kan renderas utan telefon: `SCREENSHOTS=1 ./gradlew testDebugUnitTest --tests '*ScreenshotTest*'`
(bilderna hamnar i `app/build/screens/`).

## Installera på telefonen

**Första gången:** varje push bygger en APK med GitHub Actions.
1. Gå till fliken **Actions** i repot och öppna det senaste bygget av *Bygg APK*.
   (När en PR har slagits ihop finns APK:n också under **Releases**.)
2. Ladda ner **Skrivapp-apk** och packa upp zip-filen.
3. Flytta `Skrivapp.apk` till telefonen och öppna den. Tillåt installation från okända källor om telefonen frågar.

**Från kommandoraden** (kräver Android SDK och JDK 17+): `./gradlew assembleRelease`

## Uppdatera appen

1. Ingen token behövs eftersom repot är publikt. (Görs repot privat igen: skapa en Fine-grained token med
   **Contents: Read-only** och klistra in den under **Inställningar → Uppdateringar**.)
2. Gå till **Inställningar → Allmänt → Uppdateringar** och tryck **Uppdatera appen**. Appen söker
   också själv vid start och visar en röd prick på kugghjulet när en ny version finns.
3. Tryck **Ladda ner** och sedan **Installera**. Första gången ber Android dig tillåta att
   Skrivapp installerar appar. Dina chattar och karaktärer finns kvar efter uppdateringen.

Så skapas nya versioner: när en PR slås ihop till huvudgrenen bygger GitHub Actions appen och
publicerar den som en release (`build-N`). Appen jämför N med sin egen version.

Alla byggen signeras med samma nyckel (`app/skrivapp.keystore`), annars kan Android inte
installera en uppdatering ovanpå den gamla versionen. Nyckeln ligger i repot. Eftersom repot nu är
publikt kan vem som helst signera en APK med den; installera därför bara Skrivapp via appens egen
uppdateringsknapp eller från repots Releases.

## Kodstruktur

```
app/src/main/java/se/skrivapp/
├── data/       Modeller (Character, Chat, Message, AppSettings) och lagring som JSON-filer
├── ai/         ChatBackends (Claude + OpenAI-kompatibel), MediaClients (bild/video/röst),
│               AiService och PromptBuilder (hur varje karaktär ser gruppchatten)
└── ui/         Jetpack Compose-skärmar: chattlista, chatt, karaktärer, inställningar
```

Kotlin, Jetpack Compose och Material 3. Kräver Android 8.0 (API 26) eller senare.

# Skrivapp – arbetsregler

- Användaren skriver på svenska; svara och skriv UI-texter på svenska.
- **Öppna alltid en pull request när ett arbete är klart**, så att användaren kan granska och godkänna den.
- Verifiera med `./gradlew testDebugUnitTest assembleDebug` innan PR (kräver Android SDK; `sdk.dir` i `local.properties`).
- Signeringsnyckeln `app/skrivapp.keystore` får inte bytas ut – då slutar appens uppdateringsfunktion att fungera för installerade appar.

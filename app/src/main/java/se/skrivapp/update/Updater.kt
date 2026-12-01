package se.skrivapp.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import se.skrivapp.BuildConfig
import se.skrivapp.data.Repository
import java.io.File
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val notes: String,
    val assetApiUrl: String,
    val size: Long,
)

class UpdateException(message: String) : Exception(message)

/**
 * Hämtar nya versioner av appen från GitHub Releases. GitHub Actions skapar en
 * release ("build-N") med en APK varje gång kod slås ihop till main.
 */
class Updater(private val context: Context, private val repo: Repository) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    /** Senast hittade nyare version (null = ingen känd). */
    val available = MutableStateFlow<UpdateInfo?>(null)

    val currentVersionName: String get() = BuildConfig.VERSION_NAME
    val currentVersionCode: Int get() = BuildConfig.VERSION_CODE

    private val token get() = repo.settings.value.githubToken.trim()
    val hasToken get() = token.isNotEmpty()

    private fun api(url: String, accept: String = "application/vnd.github+json") = Request.Builder()
        .url(url)
        .header("Accept", accept)
        .header("X-GitHub-Api-Version", "2022-11-28")
        .apply { if (token.isNotEmpty()) header("Authorization", "Bearer $token") }

    /** Returnerar en nyare version, eller null om appen redan är uppdaterad. */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        // Publikt repo: ingen token behövs. En token används bara om den finns (privat repo / högre gräns).
        val url = "https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest"
        val body = http.newCall(api(url).get().build()).execute().use { resp ->
            when {
                resp.code == 404 -> throw UpdateException(
                    if (hasToken) "Ingen version hittades. Antingen har ingen release byggts ännu, eller så saknar token läsrätt till repot."
                    else "Ingen version hittades. Om repot är privat behövs en GitHub-token under Inställningar → Uppdateringar."
                )
                resp.code == 403 && !hasToken -> throw UpdateException(
                    "GitHub begränsar antalet sökningar just nu. Försök igen om en stund, eller lägg in en GitHub-token."
                )
                resp.code == 401 || resp.code == 403 -> throw UpdateException("GitHub nekade åtkomst (${resp.code}). Kontrollera din token.")
                !resp.isSuccessful -> throw UpdateException("GitHub svarade ${resp.code}.")
                else -> resp.body!!.string()
            }
        }
        val release = json.parseToJsonElement(body).jsonObject
        val tag = release["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val code = Regex("(\\d+)$").find(tag)?.groupValues?.get(1)?.toIntOrNull()
            ?: throw UpdateException("Okänt versionsformat: \"$tag\"")
        val asset = release["assets"]?.jsonArray
            ?.map { it.jsonObject }
            ?.firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull.orEmpty().endsWith(".apk") }
            ?: throw UpdateException("Releasen \"$tag\" saknar APK-fil.")

        val info = UpdateInfo(
            versionCode = code,
            versionName = release["name"]?.jsonPrimitive?.contentOrNull ?: tag,
            notes = release["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            assetApiUrl = asset["url"]!!.jsonPrimitive.content,
            size = asset["size"]?.jsonPrimitive?.longOrNull ?: -1L,
        )
        (if (code > currentVersionCode) info else null).also { available.value = it }
    }

    /** Laddar ner APK:n. [onProgress] får värden mellan 0 och 1. */
    suspend fun download(info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "Skrivapp-${info.versionCode}.apk")
        // GitHub omdirigerar till en lagringsserver; OkHttp skickar då inte med token dit.
        http.newCall(api(info.assetApiUrl, accept = "application/octet-stream").get().build()).execute().use { resp ->
            if (!resp.isSuccessful) throw UpdateException("Nedladdningen misslyckades (${resp.code}).")
            val body = resp.body!!
            val total = body.contentLength().takeIf { it > 0 } ?: info.size
            val ctx = currentCoroutineContext()
            body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        ctx.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        }
        file
    }

    /** Android kräver att användaren tillåter att appen installerar appar. */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun permissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Öppnar Androids installationsdialog för den nedladdade APK:n. */
    fun install(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

package de.familienfunk.app

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Schaut bei GitHub, ob es eine neue Version gibt, und installiert sie.
 * Braucht dafür kurz Internet – der Rest der App nicht.
 */
object Aktualisierung {
    data class Neu(val nummer: Int, val adresse: String)

    val neu = MutableStateFlow<Neu?>(null)
    /** null = nichts, sonst Fortschritt 0..100 oder -1 bei Fehler */
    val laden = MutableStateFlow<Int?>(null)
    private var zuletzt = 0L

    private const val QUELLE = "https://api.github.com/repos/schroeterdino-jpg/familienfunk/releases/latest"

    fun meineNummer(c: Context): Int = try {
        val info = c.packageManager.getPackageInfo(c.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
    } catch (e: Exception) { 0 }

    fun pruefe(c: Context) {
        val jetzt = System.currentTimeMillis()
        if (jetzt - zuletzt < 30 * 60_000) return // höchstens alle halbe Stunde
        zuletzt = jetzt
        Thread {
            try {
                val v = URL(QUELLE).openConnection() as HttpURLConnection
                v.connectTimeout = 8000; v.readTimeout = 8000
                v.setRequestProperty("Accept", "application/vnd.github+json")
                val j = JSONObject(v.inputStream.bufferedReader().readText())
                val nummer = j.getString("tag_name").substringAfterLast('.').toInt()
                val assets = j.getJSONArray("assets")
                var adresse = ""
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.getString("name").endsWith(".apk")) adresse = a.getString("browser_download_url")
                }
                if (nummer > meineNummer(c) && adresse.isNotEmpty()) neu.value = Neu(nummer, adresse)
            } catch (_: Exception) {
                // kein Internet – egal, dann eben später
            }
        }.start()
    }

    fun installiere(c: Context) {
        val n = neu.value ?: return
        if (laden.value != null && laden.value != -1) return
        laden.value = 0
        Thread {
            try {
                val ordner = File(c.cacheDir, "update").apply { mkdirs() }
                val datei = File(ordner, "Familienfunk.apk")
                var adresse = n.adresse
                var v: HttpURLConnection
                var umleitungen = 0
                while (true) {
                    v = URL(adresse).openConnection() as HttpURLConnection
                    v.instanceFollowRedirects = false
                    v.connectTimeout = 10_000; v.readTimeout = 20_000
                    val code = v.responseCode
                    if (code in 300..399 && umleitungen++ < 5) { adresse = v.getHeaderField("Location"); continue }
                    break
                }
                val gesamt = v.contentLengthLong
                v.inputStream.use { ein ->
                    datei.outputStream().use { aus ->
                        val puffer = ByteArray(64 * 1024)
                        var gelesen = 0L
                        while (true) {
                            val r = ein.read(puffer)
                            if (r < 0) break
                            aus.write(puffer, 0, r)
                            gelesen += r
                            if (gesamt > 0) laden.value = (gelesen * 100 / gesamt).toInt()
                        }
                    }
                }
                laden.value = 100
                val uri = FileProvider.getUriForFile(c, "de.familienfunk.app.files", datei)
                c.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                laden.value = null
            } catch (e: Exception) {
                laden.value = -1
            }
        }.start()
    }
}

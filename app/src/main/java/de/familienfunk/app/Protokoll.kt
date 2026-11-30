package de.familienfunk.app

import org.json.JSONObject

/** Gemeinsamer Chat für alle */
const val FAMILIE = "familie"

const val PORT_NACHRICHT = 47110
const val PORT_FUNK = 47111
const val PORT_SIGNAL = 47112

/** Ein Familienmitglied im WLAN */
data class Person(
    val id: String,
    val name: String,
    val farbe: Int,
    val ip: String = "",
    val zuletzt: Long = 0L,
) {
    fun daheim(jetzt: Long = System.currentTimeMillis()) = jetzt - zuletzt < 12_000
}

/** Eine Chat-Nachricht. art: text, foto, emoji, stups */
data class Nachricht(
    val id: String,
    val chat: String,
    val von: String,
    val vonName: String,
    val art: String,
    val text: String,
    val zeit: Long,
    val datei: String? = null,
    val meine: Boolean = false,
    val zugestellt: Boolean = false,
)

object Protokoll {

    /** Lebenszeichen, das jedes Handy alle paar Sekunden ins WLAN ruft */
    fun signal(id: String, name: String, farbe: Int): String =
        JSONObject().put("ff", 1).put("id", id).put("name", name).put("farbe", farbe).toString()

    fun leseSignal(text: String, ip: String, jetzt: Long): Person? = try {
        val j = JSONObject(text)
        if (j.optInt("ff") != 1) null
        else Person(j.getString("id"), j.getString("name").take(30), j.optInt("farbe"), ip, jetzt)
    } catch (e: Exception) { null }

    /** Nachricht für die Leitung. Bei Fotos steckt das Bild als Text (Base64) in "daten". */
    fun verpacke(n: Nachricht, gruppe: Boolean, daten: String?): String {
        val j = JSONObject()
            .put("t", "msg").put("id", n.id).put("von", n.von).put("vonName", n.vonName)
            .put("gruppe", gruppe).put("art", n.art).put("text", n.text).put("zeit", n.zeit)
        if (daten != null) j.put("daten", daten)
        return j.toString()
    }

    data class Eingang(val nachricht: Nachricht, val daten: String?)

    /** Liest eine empfangene Nachricht. Gruppe → Chat "familie", sonst der Chat mit dem Absender. */
    fun entpacke(text: String): Eingang? = try {
        val j = JSONObject(text)
        if (j.optString("t") != "msg") null else {
            val von = j.getString("von")
            val chat = if (j.optBoolean("gruppe")) FAMILIE else von
            val art = j.getString("art")
            if (art !in setOf("text", "foto", "emoji", "stups")) null
            else Eingang(
                Nachricht(
                    id = j.getString("id"), chat = chat, von = von,
                    vonName = j.optString("vonName", "?").take(30), art = art,
                    text = j.optString("text").take(4000), zeit = j.optLong("zeit"),
                ),
                if (j.has("daten")) j.getString("daten") else null,
            )
        }
    } catch (e: Exception) { null }

    fun nachrichtZuJson(n: Nachricht): JSONObject = JSONObject()
        .put("id", n.id).put("chat", n.chat).put("von", n.von).put("vonName", n.vonName)
        .put("art", n.art).put("text", n.text).put("zeit", n.zeit)
        .put("datei", n.datei ?: "").put("meine", n.meine).put("zugestellt", n.zugestellt)

    fun nachrichtAusJson(j: JSONObject) = Nachricht(
        id = j.getString("id"), chat = j.getString("chat"), von = j.getString("von"),
        vonName = j.optString("vonName"), art = j.getString("art"), text = j.optString("text"),
        zeit = j.optLong("zeit"), datei = j.optString("datei").ifEmpty { null },
        meine = j.optBoolean("meine"), zugestellt = j.optBoolean("zugestellt"),
    )

    // ---- Funk: kleine Sprachpakete ----
    // Aufbau: 'F','F', Art (0 = Funk, 1 = Durchsage), 8 Zeichen Absender-Kennung, danach der Ton
    const val KOPF = 11

    fun funkPaket(art: Int, absender: String, ton: ByteArray, laenge: Int): ByteArray {
        val p = ByteArray(KOPF + laenge)
        p[0] = 'F'.code.toByte(); p[1] = 'F'.code.toByte(); p[2] = art.toByte()
        val k = absender.padEnd(8, '_').take(8).toByteArray(Charsets.US_ASCII)
        System.arraycopy(k, 0, p, 3, 8)
        System.arraycopy(ton, 0, p, KOPF, laenge)
        return p
    }

    data class FunkKopf(val art: Int, val absender: String)

    fun leseFunkKopf(p: ByteArray, laenge: Int): FunkKopf? {
        if (laenge <= KOPF || p[0] != 'F'.code.toByte() || p[1] != 'F'.code.toByte()) return null
        return FunkKopf(p[2].toInt(), String(p, 3, 8, Charsets.US_ASCII))
    }
}

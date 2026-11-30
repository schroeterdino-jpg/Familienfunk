package de.familienfunk.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Zentrale.init(this)
    }
}

/** Ein besonderer Moment, den die Oberfläche groß zeigt (Riesen-Emoji, Anstupsen, Regen) */
data class Effekt(val vonName: String, val art: String, val text: String)

/** Wer gerade funkt */
data class Funkspruch(val name: String, val durchsage: Boolean)

/**
 * Das Herz der App: kennt mich, die Familie, alle Chats und
 * welche Nachrichten noch auf wen warten.
 */
object Zentrale {
    lateinit var ctx: Context
        private set

    private val speicher = Executors.newSingleThreadExecutor()
    private val sperre = Any()

    var meineId = ""; private set
    val meinName = MutableStateFlow("")
    var meineFarbe = 0; private set
    val laune = MutableStateFlow("")
    val stimme = MutableStateFlow("normal")
    val piep = MutableStateFlow(true)
    /** Stand meines Profilfotos (0 = keins) */
    val meinBild = MutableStateFlow(0L)

    private val _personen = MutableStateFlow<Map<String, Person>>(emptyMap())
    val personen: StateFlow<Map<String, Person>> = _personen

    /** Welchen Stand der Profilfotos anderer wir schon haben */
    val bilder = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val bildGefragt = mutableMapOf<String, Long>()

    private val _chats = MutableStateFlow<Map<String, List<Nachricht>>>(emptyMap())
    val chats: StateFlow<Map<String, List<Nachricht>>> = _chats

    private val _ungelesen = MutableStateFlow<Map<String, Int>>(emptyMap())
    val ungelesen: StateFlow<Map<String, Int>> = _ungelesen

    /** Chat → (Name → tippt bis) */
    val tippt = MutableStateFlow<Map<String, Map<String, Long>>>(emptyMap())
    private var zuletztGetippt = 0L

    val funkt = MutableStateFlow<Funkspruch?>(null)
    val effekte = MutableSharedFlow<Effekt>(extraBufferCapacity = 8)

    /** Welcher Chat gerade offen auf dem Bildschirm ist (dann keine Benachrichtigung) */
    @Volatile var offenerChat: String? = null

    /** Nachricht-ID → Personen, die sie noch nicht bekommen haben */
    private val wartet = mutableMapOf<String, MutableSet<String>>()

    val netz = Netz()
    val funk = Funk()
    @Volatile private var laeuft = false

    private val ordner get() = ctx.filesDir
    val medien get() = File(ordner, "medien").apply { mkdirs() }
    private val bilderOrdner get() = File(ordner, "bilder").apply { mkdirs() }
    private val prefs get() = ctx.getSharedPreferences("profil", Context.MODE_PRIVATE)

    fun init(c: Context) {
        ctx = c.applicationContext
        val p = prefs
        meineId = p.getString("id", null) ?: UUID.randomUUID().toString().replace("-", "").take(12)
            .also { p.edit().putString("id", it).apply() }
        meinName.value = p.getString("name", "") ?: ""
        meineFarbe = p.getInt("farbe", 0)
        laune.value = p.getString("laune", "") ?: ""
        stimme.value = p.getString("stimme", "normal") ?: "normal"
        piep.value = p.getBoolean("piep", true)
        meinBild.value = p.getLong("bild", 0L)
        ladeAlles()
    }

    val eingerichtet get() = meinName.value.isNotBlank()

    fun speichereProfil(name: String, farbe: Int) {
        meineFarbe = farbe
        meinName.value = name.trim().take(30)
        prefs.edit().putString("name", meinName.value).putInt("farbe", farbe).apply()
    }

    fun setzeLaune(l: String) {
        laune.value = l
        prefs.edit().putString("laune", l).apply()
    }

    fun setzeStimme(s: String) {
        stimme.value = s
        prefs.edit().putString("stimme", s).apply()
    }

    fun setzePiep(an: Boolean) {
        piep.value = an
        prefs.edit().putBoolean("piep", an).apply()
    }

    /** Starte Suchen, Empfangen und Funk – nur einmal */
    fun starte() {
        synchronized(sperre) {
            if (laeuft || !eingerichtet) return
            laeuft = true
        }
        netz.starte()
        funk.starte()
    }

    // ---------------- Profilfotos ----------------

    fun bildDatei(id: String) = File(bilderOrdner, "$id.jpg")

    /** Eigenes Foto: mittig quadratisch zuschneiden und klein speichern */
    fun setzeMeinBild(quelle: File) {
        speicher.execute {
            val roh = ladeBitmap(quelle.absolutePath, 600) ?: return@execute
            val seite = minOf(roh.width, roh.height)
            val quadrat = Bitmap.createBitmap(roh, (roh.width - seite) / 2, (roh.height - seite) / 2, seite, seite)
            val klein = Bitmap.createScaledBitmap(quadrat, 256, 256, true)
            bildDatei(meineId).outputStream().use { klein.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            val stand = System.currentTimeMillis()
            prefs.edit().putLong("bild", stand).apply()
            meinBild.value = stand
        }
    }

    private fun profilEmpfangen(p: Protokoll.Profil) {
        if (p.id == meineId) return
        val bytes = try { Base64.decode(p.bild, Base64.DEFAULT) } catch (e: Exception) { return }
        if (bytes.size > 300_000) return
        bildDatei(p.id).writeBytes(bytes)
        bilder.value = bilder.value + (p.id to p.stand)
        speichereBilderStand()
    }

    private fun schickeMeinBildAn(personId: String) {
        val f = bildDatei(meineId)
        if (!f.exists() || meinBild.value == 0L) return
        val p = person(personId) ?: return
        netz.arbeit.execute {
            netz.sende(p.ip, Protokoll.verpackeProfil(meineId, meinBild.value, Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)))
        }
    }

    // ---------------- Familie ----------------

    fun personGesehen(p: Person) {
        if (p.id == meineId) return
        val vorher = _personen.value[p.id]
        val warDaheim = vorher?.daheim() == true
        _personen.value = _personen.value + (p.id to p)
        if (vorher == null || vorher.name != p.name || vorher.farbe != p.farbe) speicherePersonen()
        if (!warDaheim) zustellenAn(p.id)
        // Neues Profilfoto? Dann nachfragen (höchstens alle 30 Sekunden)
        val haben = bilder.value[p.id] ?: 0L
        if (p.bildStand > haben) {
            val jetzt = System.currentTimeMillis()
            if (jetzt - (bildGefragt[p.id] ?: 0L) > 30_000) {
                bildGefragt[p.id] = jetzt
                sendeEreignisAn(p, Ereignis("bildbitte", meineId, meinName.value, false))
            }
        }
    }

    fun person(id: String) = _personen.value[id]

    fun personZurKennung(kennung: String): Person? =
        _personen.value.values.firstOrNull { it.id.take(8) == kennung }

    /** Person samt Chat löschen (z. B. doppelt nach Neuinstallation). Ist sie wieder da, taucht sie neu auf. */
    fun entfernePerson(id: String) {
        synchronized(sperre) {
            _personen.value = _personen.value - id
            _chats.value = _chats.value - id
            wartet.values.forEach { it.remove(id) }
            wartet.entries.removeAll { it.value.isEmpty() }
        }
        _ungelesen.value = _ungelesen.value - id
        bilder.value = bilder.value - id
        speicherePersonen(); speichereWartende(); speichereBilderStand()
        speicher.execute {
            File(File(ordner, "chats"), "$id.json").delete()
            bildDatei(id).delete()
        }
    }

    fun daheim(): List<Person> = _personen.value.values.filter { it.daheim() }

    private fun empfaengerDaheim(chat: String): List<Person> =
        if (chat == FAMILIE) daheim() else listOfNotNull(person(chat)?.takeIf { it.daheim() })

    // ---------------- Senden ----------------

    fun sendeText(chat: String, text: String) {
        if (text.isBlank()) return
        neueEigene(chat, "text", text.trim(), null)
    }

    fun sendeEffekt(chat: String, art: String, text: String) {
        neueEigene(chat, art, text, null)
        if (art == "emoji") effekte.tryEmit(Effekt("Du", art, text))
    }

    fun sendeFoto(chat: String, quelle: File) {
        speicher.execute {
            val id = neueId()
            val ziel = File(medien, "$id.jpg")
            quelle.copyTo(ziel, overwrite = true)
            neueEigene(chat, "foto", "", ziel.absolutePath, id)
        }
    }

    fun sendeSprache(chat: String, ton: ShortArray) {
        if (ton.isEmpty()) return
        speicher.execute {
            val id = neueId()
            val ziel = File(medien, "$id.wav")
            Wav.schreibe(ziel, ton)
            neueEigene(chat, "sprache", stimme.value, ziel.absolutePath, id)
        }
    }

    private fun neueId() = UUID.randomUUID().toString().replace("-", "").take(16)

    private fun neueEigene(chat: String, art: String, text: String, datei: String?, id: String = neueId()) {
        val n = Nachricht(
            id = id, chat = chat, von = meineId, vonName = meinName.value, art = art,
            text = text, zeit = System.currentTimeMillis(), datei = datei, meine = true,
        )
        val empfaenger = if (chat == FAMILIE) _personen.value.keys.toMutableSet() else mutableSetOf(chat)
        synchronized(sperre) {
            if (empfaenger.isNotEmpty()) wartet[n.id] = empfaenger
        }
        fuegeHinzu(n)
        Klang.spiele("wusch")
        speichereWartende()
        empfaenger.forEach { pid -> if (person(pid)?.daheim() == true) zustellenAn(pid) }
    }

    /** Schickt alles, was auf diese Person wartet – im Hintergrund */
    fun zustellenAn(personId: String) {
        netz.arbeit.execute {
            val p = person(personId) ?: return@execute
            if (!p.daheim()) return@execute
            val offen = synchronized(sperre) { wartet.filter { personId in it.value }.keys.toList() }
            for (id in offen) {
                val n = finde(id) ?: run { synchronized(sperre) { wartet.remove(id) }; null } ?: continue
                val daten = n.datei?.let { pfad ->
                    val f = File(pfad)
                    if (f.exists()) Base64.encodeToString(f.readBytes(), Base64.NO_WRAP) else null
                }
                val ok = netz.sende(p.ip, Protokoll.verpacke(n, n.chat == FAMILIE, daten))
                if (!ok) break
                var fertig = false
                synchronized(sperre) {
                    wartet[id]?.remove(personId)
                    if (wartet[id]?.isEmpty() == true) { wartet.remove(id); fertig = true }
                }
                if (fertig) {
                    aendere(n.chat, n.id) { it.copy(zugestellt = true) }
                    if (System.currentTimeMillis() - n.zeit < 60_000) Klang.spiele("pling")
                }
                speichereWartende()
            }
        }
    }

    /** Alle paar Sekunden: was wartet noch auf jemanden, der da ist? */
    fun nachholen() {
        val offenFuer = synchronized(sperre) { wartet.values.flatten().toSet() }
        offenFuer.filter { person(it)?.daheim() == true }.forEach { zustellenAn(it) }
    }

    fun wartetAuf(n: Nachricht): Int = synchronized(sperre) { wartet[n.id]?.size ?: 0 }

    // ---------------- Sofort-Ereignisse ----------------

    private fun sendeEreignisAn(p: Person, e: Ereignis) {
        netz.arbeit.execute { netz.sende(p.ip, Protokoll.verpackeEreignis(e)) }
    }

    /** Schickt ein Ereignis an alle im Chat, die gerade zuhause sind. Gibt zurück, wie viele es bekommen. */
    fun sendeEreignis(chat: String, art: String, text: String = "", bezug: String = ""): Int {
        val e = Ereignis(art, meineId, meinName.value, chat == FAMILIE, text, bezug)
        val ziele = empfaengerDaheim(chat)
        ziele.forEach { sendeEreignisAn(it, e) }
        return ziele.size
    }

    fun reagiere(n: Nachricht, emoji: String) {
        val neu = if (n.reaktionen[meineId] == emoji) "" else emoji
        aendere(n.chat, n.id) { alt ->
            alt.copy(reaktionen = if (neu.isEmpty()) alt.reaktionen - meineId else alt.reaktionen + (meineId to neu))
        }
        sendeEreignis(n.chat, "reaktion", neu, n.id)
    }

    fun tippe(chat: String) {
        val jetzt = System.currentTimeMillis()
        if (jetzt - zuletztGetippt < 3000) return
        zuletztGetippt = jetzt
        sendeEreignis(chat, "tippt")
    }

    fun geraeusch(chat: String, schluessel: String) {
        Klang.spiele(schluessel)
        sendeEreignis(chat, "geraeusch", schluessel)
        val g = Klang.geraeuschName(schluessel)
        info(chat, "Du hast „${g?.name}“ abgespielt ${g?.emoji ?: ""}")
    }

    fun regen(chat: String, sorte: String) {
        effekte.tryEmit(Effekt("Du", "regen", sorte))
        sendeEreignis(chat, "regen", sorte)
    }

    fun klingeln(): Int {
        val n = sendeEreignis(FAMILIE, "klingel", "Komm mal runter!")
        info(FAMILIE, if (n > 0) "Du hast geklingelt: Komm mal runter!" else "Niemand zuhause zum Klingeln")
        return n
    }

    private fun ereignis(e: Ereignis) {
        if (e.von == meineId) return
        val chat = if (e.gruppe) FAMILIE else e.von
        when (e.art) {
            "reaktion" -> {
                val n = finde(e.bezug) ?: return
                aendere(n.chat, n.id) { alt ->
                    alt.copy(reaktionen = if (e.text.isEmpty()) alt.reaktionen - e.von else alt.reaktionen + (e.von to e.text.take(8)))
                }
            }
            "tippt" -> {
                val m = (tippt.value[chat] ?: emptyMap()) + (e.vonName to System.currentTimeMillis() + 4500)
                tippt.value = tippt.value + (chat to m)
            }
            "geraeusch" -> {
                val g = Klang.geraeuschName(e.text) ?: return
                Klang.spiele(g.schluessel)
                info(chat, "${e.vonName} hat „${g.name}“ abgespielt ${g.emoji}")
            }
            "regen" -> {
                effekte.tryEmit(Effekt(e.vonName, "regen", e.text))
                Hinweise.ruetteln(ctx, false)
            }
            "klingel" -> {
                Klang.spiele("klingel", alarm = true)
                Hinweise.ruetteln(ctx, true)
                Hinweise.klingel(ctx, e.vonName)
                info(FAMILIE, "${e.vonName} hat geklingelt: Komm mal runter!")
            }
            "bildbitte" -> schickeMeinBildAn(e.von)
            "anruf" -> Anruf.ereignis(e)
        }
    }

    /** Hinweiszeile im Chat, nur auf diesem Handy */
    fun info(chat: String, text: String) {
        fuegeHinzu(
            Nachricht(neueId(), chat, meineId, "", "info", text, System.currentTimeMillis(), meine = false),
        )
    }

    // ---------------- Empfangen ----------------

    /** Alles, was übers Postfach reinkommt */
    fun post(text: String) {
        when (Protokoll.sorte(text)) {
            "msg" -> Protokoll.entpacke(text)?.let { empfangen(it) }
            "ev" -> Protokoll.entpackeEreignis(text)?.let { ereignis(it) }
            "profil" -> Protokoll.entpackeProfil(text)?.let { profilEmpfangen(it) }
        }
    }

    fun empfangen(e: Protokoll.Eingang) {
        var n = e.nachricht
        if (finde(n.id) != null) return // schon da
        if (n.art == "foto" || n.art == "sprache") {
            val roh = e.daten ?: return
            val f = File(medien, "${n.id}.${Protokoll.endung(n.art)}")
            f.writeBytes(Base64.decode(roh, Base64.DEFAULT))
            n = n.copy(datei = f.absolutePath)
        }
        // Absender, den wir noch nicht kennen, merken
        if (person(n.von) == null) {
            _personen.value = _personen.value + (n.von to Person(n.von, n.vonName, 0))
            speicherePersonen()
        }
        // tippt nicht mehr
        tippt.value[n.chat]?.let { m -> tippt.value = tippt.value + (n.chat to (m - n.vonName)) }
        fuegeHinzu(n)
        if (n.art == "emoji" || n.art == "stups") {
            effekte.tryEmit(Effekt(n.vonName, n.art, n.text))
            Hinweise.ruetteln(ctx, n.art == "stups")
        }
        if (offenerChat != n.chat) {
            _ungelesen.value = _ungelesen.value + (n.chat to ((_ungelesen.value[n.chat] ?: 0) + 1))
            Hinweise.nachricht(ctx, n)
        }
    }

    fun gelesen(chat: String) {
        _ungelesen.value = _ungelesen.value - chat
        Hinweise.loescheNachricht(ctx, chat)
    }

    // ---------------- Funk ----------------

    fun funkBeginnt(name: String, durchsage: Boolean) {
        funkt.value = Funkspruch(name, durchsage)
        Hinweise.funk(ctx, name, durchsage)
    }

    fun funkEndet() {
        funkt.value = null
    }

    // ---------------- Speicher ----------------

    private fun finde(id: String): Nachricht? =
        _chats.value.values.firstNotNullOfOrNull { l -> l.firstOrNull { it.id == id } }

    private fun fuegeHinzu(n: Nachricht) {
        synchronized(sperre) {
            val liste = ((_chats.value[n.chat] ?: emptyList()) + n).sortedBy { it.zeit }.takeLast(500)
            _chats.value = _chats.value + (n.chat to liste)
        }
        speichereChat(n.chat)
    }

    private fun aendere(chat: String, id: String, was: (Nachricht) -> Nachricht) {
        synchronized(sperre) {
            val liste = _chats.value[chat] ?: return
            _chats.value = _chats.value + (chat to liste.map { if (it.id == id) was(it) else it })
        }
        speichereChat(chat)
    }

    private fun speichereChat(chat: String) {
        val liste = _chats.value[chat] ?: return
        speicher.execute {
            val a = JSONArray()
            liste.forEach { a.put(Protokoll.nachrichtZuJson(it)) }
            File(ordner, "chats").mkdirs()
            File(File(ordner, "chats"), "$chat.json").writeText(a.toString())
        }
    }

    private fun speicherePersonen() {
        val alle = _personen.value.values.toList()
        speicher.execute {
            val a = JSONArray()
            alle.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("farbe", it.farbe)) }
            File(ordner, "personen.json").writeText(a.toString())
        }
    }

    private fun speichereBilderStand() {
        val kopie = bilder.value
        speicher.execute {
            val j = JSONObject()
            kopie.forEach { (k, v) -> j.put(k, v) }
            File(ordner, "bilder.json").writeText(j.toString())
        }
    }

    private fun speichereWartende() {
        val kopie = synchronized(sperre) { wartet.mapValues { it.value.toList() } }
        speicher.execute {
            val j = JSONObject()
            kopie.forEach { (id, l) -> j.put(id, JSONArray(l)) }
            File(ordner, "wartet.json").writeText(j.toString())
        }
    }

    private fun ladeAlles() {
        try {
            val f = File(ordner, "personen.json")
            if (f.exists()) {
                val a = JSONArray(f.readText())
                val m = mutableMapOf<String, Person>()
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    m[o.getString("id")] = Person(o.getString("id"), o.getString("name"), o.optInt("farbe"))
                }
                _personen.value = m
            }
        } catch (_: Exception) {}
        try {
            val m = mutableMapOf<String, List<Nachricht>>()
            File(ordner, "chats").listFiles()?.forEach { f ->
                val a = JSONArray(f.readText())
                m[f.nameWithoutExtension] = (0 until a.length()).map { Protokoll.nachrichtAusJson(a.getJSONObject(it)) }
            }
            _chats.value = m
        } catch (_: Exception) {}
        try {
            val f = File(ordner, "wartet.json")
            if (f.exists()) {
                val j = JSONObject(f.readText())
                j.keys().forEach { id ->
                    val a = j.getJSONArray(id)
                    wartet[id] = (0 until a.length()).map { a.getString(it) }.toMutableSet()
                }
            }
        } catch (_: Exception) {}
        try {
            val f = File(ordner, "bilder.json")
            if (f.exists()) {
                val j = JSONObject(f.readText())
                bilder.value = j.keys().asSequence().associateWith { j.getLong(it) }
            }
        } catch (_: Exception) {}
    }
}

/** Lädt ein Foto verkleinert und richtig gedreht */
fun ladeBitmap(pfad: String, max: Int): Bitmap? = try {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(pfad, o)
    var stufe = 1
    while (o.outWidth / (stufe * 2) >= max || o.outHeight / (stufe * 2) >= max) stufe *= 2
    val roh = BitmapFactory.decodeFile(pfad, BitmapFactory.Options().apply { inSampleSize = stufe })
    val drehung = when (
        androidx.exifinterface.media.ExifInterface(pfad)
            .getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1)
    ) {
        androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    if (drehung == 0f) roh
    else Bitmap.createBitmap(roh, 0, 0, roh.width, roh.height, android.graphics.Matrix().apply { postRotate(drehung) }, true)
} catch (e: Exception) { null }

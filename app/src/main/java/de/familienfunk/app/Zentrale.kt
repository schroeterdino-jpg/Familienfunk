package de.familienfunk.app

import android.app.Application
import android.content.Context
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

/** Ein besonderer Moment, den die Oberfläche groß zeigt (Riesen-Emoji, Anstupsen) */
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

    private val _personen = MutableStateFlow<Map<String, Person>>(emptyMap())
    val personen: StateFlow<Map<String, Person>> = _personen

    private val _chats = MutableStateFlow<Map<String, List<Nachricht>>>(emptyMap())
    val chats: StateFlow<Map<String, List<Nachricht>>> = _chats

    private val _ungelesen = MutableStateFlow<Map<String, Int>>(emptyMap())
    val ungelesen: StateFlow<Map<String, Int>> = _ungelesen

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

    fun init(c: Context) {
        ctx = c.applicationContext
        val p = ctx.getSharedPreferences("profil", Context.MODE_PRIVATE)
        meineId = p.getString("id", null) ?: UUID.randomUUID().toString().replace("-", "").take(12)
            .also { p.edit().putString("id", it).apply() }
        meinName.value = p.getString("name", "") ?: ""
        meineFarbe = p.getInt("farbe", 0)
        ladeAlles()
    }

    val eingerichtet get() = meinName.value.isNotBlank()

    fun speichereProfil(name: String, farbe: Int) {
        meineFarbe = farbe
        meinName.value = name.trim().take(30)
        ctx.getSharedPreferences("profil", Context.MODE_PRIVATE).edit()
            .putString("name", meinName.value).putInt("farbe", farbe).apply()
    }

    /** Startet Suchen, Empfangen und Funk – nur einmal */
    fun starte() {
        synchronized(sperre) {
            if (laeuft || !eingerichtet) return
            laeuft = true
        }
        netz.starte()
        funk.starte()
    }

    // ---------------- Familie ----------------

    fun personGesehen(p: Person) {
        if (p.id == meineId) return
        val vorher = _personen.value[p.id]
        val warDaheim = vorher?.daheim() == true
        _personen.value = _personen.value + (p.id to p)
        if (vorher == null || vorher.name != p.name || vorher.farbe != p.farbe) speicherePersonen()
        if (!warDaheim) zustellenAn(p.id)
    }

    fun person(id: String) = _personen.value[id]

    fun personZurKennung(kennung: String): Person? =
        _personen.value.values.firstOrNull { it.id.take(8) == kennung }

    fun daheim(): List<Person> = _personen.value.values.filter { it.daheim() }

    // ---------------- Senden ----------------

    fun sendeText(chat: String, text: String) {
        if (text.isBlank()) return
        neueEigene(chat, "text", text.trim(), null)
    }

    fun sendeEffekt(chat: String, art: String, text: String) = neueEigene(chat, art, text, null)

    fun sendeFoto(chat: String, quelle: File) {
        speicher.execute {
            val id = neueId()
            val ziel = File(medien, "$id.jpg")
            quelle.copyTo(ziel, overwrite = true)
            neueEigene(chat, "foto", "", ziel.absolutePath, id)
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
                if (fertig) markiereZugestellt(n)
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

    // ---------------- Empfangen ----------------

    fun empfangen(e: Protokoll.Eingang) {
        var n = e.nachricht
        if (finde(n.id) != null) return // schon da
        if (n.art == "foto") {
            val roh = e.daten ?: return
            val f = File(medien, "${n.id}.jpg")
            f.writeBytes(Base64.decode(roh, Base64.DEFAULT))
            n = n.copy(datei = f.absolutePath)
        }
        // Absender, den wir noch nicht kennen, merken
        if (person(n.von) == null) {
            _personen.value = _personen.value + (n.von to Person(n.von, n.vonName, 0))
            speicherePersonen()
        }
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
        Hinweise.funkVorbei(ctx)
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

    private fun markiereZugestellt(n: Nachricht) {
        synchronized(sperre) {
            val liste = _chats.value[n.chat] ?: return
            _chats.value = _chats.value + (n.chat to liste.map { if (it.id == n.id) it.copy(zugestellt = true) else it })
        }
        speichereChat(n.chat)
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
    }
}

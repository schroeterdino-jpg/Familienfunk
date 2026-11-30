package de.familienfunk.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Benachrichtigungen und Vibration */
object Hinweise {
    private const val KANAL_BEREIT = "bereit"
    private const val KANAL_NACHRICHT = "nachrichten"
    private const val KANAL_FUNK = "funk"
    private const val KANAL_ANRUF = "anruf"
    private const val ID_ANRUF = 4
    const val ID_BEREIT = 1
    private const val ID_FUNK = 2

    fun kanaeleAnlegen(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(KANAL_BEREIT, "Familienfunk bereit", NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) },
        )
        nm.createNotificationChannel(
            NotificationChannel(KANAL_NACHRICHT, "Nachrichten", NotificationManager.IMPORTANCE_HIGH),
        )
        nm.createNotificationChannel(
            NotificationChannel(KANAL_FUNK, "Funk", NotificationManager.IMPORTANCE_HIGH)
                .apply { setSound(null, null) }, // der Funk selbst ist der Ton
        )
        nm.createNotificationChannel(
            NotificationChannel(KANAL_ANRUF, "Videoanrufe", NotificationManager.IMPORTANCE_HIGH)
                .apply { setSound(null, null) }, // die App klingelt selbst
        )
    }

    private fun oeffneApp(c: Context, chat: String?): PendingIntent {
        val i = Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (chat != null) i.putExtra("chat", chat)
        return PendingIntent.getActivity(
            c, chat?.hashCode() ?: 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** Öffnet den Funk-Bildschirm – auch auf dem Sperrbildschirm */
    fun oeffneFunk(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 99,
        Intent(c, FunkActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun bereit(c: Context): Notification =
        NotificationCompat.Builder(c, KANAL_BEREIT)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Familienfunk ist bereit")
            .setContentText("Du bekommst Nachrichten und Funk, solange du im WLAN bist")
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(oeffneApp(c, null))
            .addAction(0, "Funken", oeffneFunk(c))
            .build()

    private fun darf(c: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @android.annotation.SuppressLint("MissingPermission")
    fun nachricht(c: Context, n: Nachricht) {
        if (!darf(c)) return
        val text = when (n.art) {
            "foto" -> "hat ein Foto geschickt"
            "emoji" -> "hat dir ein Riesen-Emoji geschickt ${n.text.substringBefore("|")}"
            "stups" -> "stupst dich an!"
            "sprache" -> "Sprachnachricht (${stimmeName(n.text)})"
            else -> n.text
        }
        val titel = if (n.chat == FAMILIE) "${n.vonName} in Familie" else n.vonName
        val b = NotificationCompat.Builder(c, KANAL_NACHRICHT)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(titel)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(oeffneApp(c, n.chat))
        NotificationManagerCompat.from(c).notify(1000 + n.chat.hashCode() % 100000, b.build())
    }

    fun loescheNachricht(c: Context, chat: String) {
        NotificationManagerCompat.from(c).cancel(1000 + chat.hashCode() % 100000)
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun funk(c: Context, name: String, durchsage: Boolean) {
        if (!darf(c)) return
        val b = NotificationCompat.Builder(c, KANAL_FUNK)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(if (durchsage) "Durchsage von $name" else "$name funkt …")
            .setContentText("Tippe auf Antworten, um zurückzufunken")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setTimeoutAfter(60_000)
            .setContentIntent(oeffneFunk(c))
            .addAction(0, "Antworten", oeffneFunk(c))
        NotificationManagerCompat.from(c).notify(ID_FUNK, b.build())
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun klingel(c: Context, name: String) {
        if (!darf(c)) return
        val b = NotificationCompat.Builder(c, KANAL_NACHRICHT)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("$name klingelt")
            .setContentText("Komm mal runter!")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(oeffneApp(c, FAMILIE))
        NotificationManagerCompat.from(c).notify(3, b.build())
    }

    /** Eingehender Videoanruf – erscheint auch auf dem Sperrbildschirm */
    @android.annotation.SuppressLint("MissingPermission")
    fun anruf(c: Context, name: String) {
        if (!darf(c)) return
        val oeffnen = PendingIntent.getActivity(
            c, 77, Intent(c, AnrufActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val ablehnen = PendingIntent.getBroadcast(
            c, 78, Intent(c, AnrufAblehnen::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(c, KANAL_ANRUF)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("$name ruft an")
            .setContentText("Videoanruf über Familienfunk")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setTimeoutAfter(35_000)
            .setContentIntent(oeffnen)
            .setFullScreenIntent(oeffnen, true)
            .addAction(0, "Ablehnen", ablehnen)
            .addAction(0, "Annehmen", oeffnen)
        NotificationManagerCompat.from(c).notify(ID_ANRUF, b.build())
    }

    fun anrufWeg(c: Context) {
        NotificationManagerCompat.from(c).cancel(ID_ANRUF)
    }

    fun ruetteln(c: Context, stark: Boolean) {
        try {
            val v = if (Build.VERSION.SDK_INT >= 31)
                c.getSystemService(VibratorManager::class.java).defaultVibrator
            else @Suppress("DEPRECATION") c.getSystemService(Vibrator::class.java)
            val muster = if (stark) longArrayOf(0, 120, 80, 120, 80, 300) else longArrayOf(0, 60, 60, 60)
            v.vibrate(VibrationEffect.createWaveform(muster, -1))
        } catch (_: Exception) {}
    }
}

/** „Ablehnen“-Knopf in der Anruf-Benachrichtigung */
class AnrufAblehnen : android.content.BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Anruf.auflegen()
    }
}

package com.ares.anaekran

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Ares'in sesi ve internet gerektirmeyen Türkçe komut anlama kuralları. */
class AresVoice(private val context: Context, private val open: (Intent) -> Boolean) {
    private val tr = Locale("tr", "TR")
    private var ready = false
    private var waiting: String? = null
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            val ok = status == TextToSpeech.SUCCESS &&
                (tts?.setLanguage(tr) ?: -2) >= TextToSpeech.LANG_AVAILABLE
            ready = ok
            if (ok) waiting?.let { speak(it) }
            else Toast.makeText(context, "Türkçe ses yok: telefonda Metin okuma ayarından yükleyin",
                Toast.LENGTH_LONG).show()
            waiting = null
        }
    }

    fun say(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        if (ready) speak(text) else waiting = text
    }

    private fun speak(text: String) { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ares") }
    fun quiet() { tts?.stop() }
    fun close() { tts?.shutdown() }

    private fun go(intent: Intent, text: String) {
        if (open(intent)) say(text)
    }

    private fun view(url: String, text: String) = go(Intent(Intent.ACTION_VIEW, Uri.parse(url)), text)

    private fun torch(on: Boolean) {
        try {
            val m = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = m.cameraIdList.first {
                m.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            m.setTorchMode(id, on)
            say(if (on) "Fener açıldı" else "Fener kapatıldı")
        } catch (e: Exception) {
            say("Feneri kullanamadım")
        }
    }

    /** Komutu tanırsa uygular ve true döner. */
    fun handle(said: String): Boolean {
        val t = said.lowercase(tr).replace("’", "'").trim().removePrefix("ares").trim(' ', ',')
        fun has(vararg words: String) = words.any { t.contains(it) }
        val number = Regex("\\d+").find(t)?.value?.toIntOrNull()
        when {
            t.isEmpty() -> say("Efendim, sizi dinliyorum")
            has("merhaba", "selam") -> say("Merhaba, size nasıl yardımcı olabilirim?")
            has("nasılsın") -> say("İyiyim, teşekkür ederim. Siz nasılsınız?")
            has("teşekkür", "sağ ol", "sağol") -> say("Rica ederim")
            has("adın ne", "kimsin") -> say("Ben Ares, sesli yardımcınızım")
            has("neler yapabilirsin", "yardım") ->
                say("Saati, tarihi ve pili söylerim. Uygulama açarım, alarm kurarım, feneri yakarım, internette ararım.")
            has("saat kaç") -> say("Saat " + SimpleDateFormat("HH:mm", tr).format(Date()))
            has("bugün günlerden", "tarih ne", "bugünün tarihi", "ayın kaçı") ->
                say("Bugün " + SimpleDateFormat("d MMMM yyyy, EEEE", tr).format(Date()))
            has("pil", "şarj") && has("kaç", "durum", "ne kadar") -> {
                val b = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                say("Pil yüzde " + b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
            }
            has("fener") -> torch(!has("kapat", "söndür"))
            has("sesi aç", "sesi yükselt", "sesi artır", "sesi kıs", "sesi azalt") -> {
                val a = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                a.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    if (has("kıs", "azalt")) AudioManager.ADJUST_LOWER else AudioManager.ADJUST_RAISE,
                    AudioManager.FLAG_SHOW_UI)
                say("Tamam")
            }
            has("alarm kur") -> {
                val m = Regex("(\\d{1,2})(?:[:. ](\\d{2}))?").find(t)
                val h = m?.groupValues?.get(1)?.toInt()
                val min = m?.groupValues?.get(2)?.toIntOrNull() ?: 0
                if (h == null || h > 23 || min > 59) say("Saati söyleyin. Örneğin: saat 7 30 alarm kur")
                else go(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h)
                    .putExtra(AlarmClock.EXTRA_MINUTES, min), "Alarm ekranını açıyorum")
            }
            has("zamanlayıcı", "geri sayım") -> {
                if (number == null || number !in 1..1440) say("Kaç dakika olduğunu söyleyin")
                else go(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, number * 60),
                    "$number dakikalık zamanlayıcı")
            }
            has("wifi", "wi-fi", "kablosuz") -> go(Intent(Settings.ACTION_WIFI_SETTINGS), "Kablosuz ayarları")
            has("bluetooth") -> go(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "Bluetooth ayarları")
            has("youtube") && has(" ara") -> {
                val q = t.replace(Regex("youtube('?d[ae])?"), "").removeSuffix(" ara").trim()
                view("https://www.youtube.com/results?search_query=" + Uri.encode(q), "YouTube'da arıyorum")
            }
            t.startsWith("internette ") || t.startsWith("google'da ") -> {
                val q = t.substringAfter(' ').removeSuffix(" ara").trim()
                view("https://www.google.com/search?q=" + Uri.encode(q), "Arıyorum: $q")
            }
            has("yol tarifi") -> {
                val q = t.replace("yol tarifi", "").replace(" ver", "").replace(" al", "").trim()
                view("https://www.google.com/maps/dir/?api=1&destination=" + Uri.encode(q), "Yol tarifi açılıyor")
            }
            t.endsWith(" ara") && t.count { it.isDigit() } >= 7 ->
                go(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + t.filter { it.isDigit() || it == '+' })),
                    "Numarayı hazırladım")
            else -> return false
        }
        return true
    }
}

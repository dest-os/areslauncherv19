@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.ares.anaekran

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.speech.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.ColorFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*

private val Neon = Color(0xFF35E0FF)
private val Panel = Color(0xF2041420)
private val TR = Locale("tr", "TR")
private val LEFT = listOf("Sosyal", "Eğlence", "Multimedya", "Araçlar", "İş", "Kişisel")
private val RIGHT = listOf("Oyunlar", "Finans", "Eğitim", "Sağlık", "Alışveriş", "Diğer")

data class AppInfo(val label: String, val pkg: String, val cls: String)
class Box4(val x: Int, val y: Int, val w: Int, val h: Int)

class MainActivity : ComponentActivity() {
    private var category by mutableStateOf<String?>(null)
    private var listening by mutableStateOf(false)
    private var recognizer: SpeechRecognizer? = null
    private var place by mutableStateOf<Location?>(null)

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) findLocation() else toast("Konum izni verilmedi")
    }

    private fun hasLocation() = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

    private fun updatePlace(l: Location) {
        val old = place
        if (old == null || old.distanceTo(l) > 3000) place = l
    }

    @Suppress("DEPRECATION", "MissingPermission")
    private fun findLocation() {
        if (!hasLocation()) return
        val lm = getSystemService(LocationManager::class.java)
        lm.getProviders(true)
            .mapNotNull { try { lm.getLastKnownLocation(it) } catch (e: Exception) { null } }
            .maxByOrNull { it.time }?.let { updatePlace(it) }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) = updatePlace(location)
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        lm.getProviders(true).filter { it == "network" || it == "fused" }.forEach {
            try { lm.requestSingleUpdate(it, listener, mainLooper) } catch (e: Exception) {}
        }
    }

    override fun onResume() {
        super.onResume()
        findLocation()
    }

    private val voice by lazy { AresVoice(this) { open(it) } }

    override fun onDestroy() {
        voice.close()
        super.onDestroy()
    }

    private val askAres = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val parts = (it.data?.getStringExtra("ares_answer") ?: "Cevap alamadım").split('\u0001', limit = 2)
        voice.say(parts[0])
        val detail = parts.getOrNull(1)
        android.app.AlertDialog.Builder(this)
            .setTitle("Ares")
            .setMessage(if (detail == null) parts[0] else parts[0] + "\n\n" + detail)
            .setPositiveButton("Kapat") { _, _ -> voice.quiet() }
            .setNeutralButton("Kopyala") { _, _ ->
                val board = getSystemService(android.content.ClipboardManager::class.java)
                board.setPrimaryClip(android.content.ClipData.newPlainText("Ares", detail ?: parts[0]))
            }
            .show()
    }

    private fun askLocal(question: String) {
        try {
            askAres.launch(Intent("com.destos.ares.ofis.ASK")
                .setPackage("com.destos.ares.ofis").putExtra("ares_question", question))
        } catch (e: Exception) {
            voice.say("Önce ofis uygulamasının yeni sürümünü kurun")
        }
    }

    private var contactCommand = ""

    private val askContacts = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) contacts(contactCommand) else voice.say("Rehber izni yok. Ayarlar, Uygulamalar, Ares, İzinler bölümünden Kişiler iznini açın")
    }

    private fun contacts(said: String) {
        contactCommand = said
        val permission = android.Manifest.permission.READ_CONTACTS
        if (checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            askContacts.launch(permission)
        else AresContacts.run(this, said, { open(it) }, { voice.say(it) })
    }

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) listen() else toast("Mikrofon izni verilmedi")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        voice.quiet() // ses motorunu erken başlat
        setContent { Home() }
        if (!hasLocation()) askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) WindowCompat.getInsetsController(window, window.decorView)
            .hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        category = null
    }

    override fun onStop() {
        super.onStop()
        stopListening()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun open(i: Intent): Boolean = try {
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (e: Exception) {
        toast("Bu uygulama açılamadı"); false
    }

    private fun main(cat: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, cat)

    private fun system(name: String) {
        when (name) {
            "Telefon" -> open(Intent(Intent.ACTION_DIAL))
            "Mesajlar" -> open(main(Intent.CATEGORY_APP_MESSAGING))
            "Kamera" -> open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            "Chrome" -> open(packageManager.getLaunchIntentForPackage("com.android.chrome")
                ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")))
            "Galeri" -> open(main(Intent.CATEGORY_APP_GALLERY))
            "Ayarlar" -> open(Intent(Settings.ACTION_SETTINGS))
            "Takvim" -> open(main(Intent.CATEGORY_APP_CALENDAR))
            "Saat" -> open(Intent(AlarmClock.ACTION_SHOW_ALARMS))
        }
    }

    private fun apps(): List<AppInfo> = packageManager
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { AppInfo(it.loadLabel(packageManager).toString(), it.activityInfo.packageName, it.activityInfo.name) }
        .filter { it.pkg != packageName }
        .sortedBy { it.label.lowercase(TR) }

    private fun launchApp(a: AppInfo) {
        open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(a.pkg, a.cls))
    }

    private fun openAres() {
        val ofis = packageManager.getLaunchIntentForPackage("com.destos.ares.ofis")
        if (ofis != null) open(ofis) else toast("Önce ARES ofis uygulamasını kurun")
    }

    private fun simple(s: String) = s.lowercase(TR)
        .replace('ı', 'i').replace('ş', 's').replace('ğ', 'g')
        .replace('ü', 'u').replace('ö', 'o').replace('ç', 'c')
        .filter { it.isLetterOrDigit() }

    private fun command(said: String) {
        if (voice.handle(said)) return
        if (AresContacts.matches(said)) { contacts(said); return }
        if (said.lowercase(TR).contains("rehber")) {
            voice.say("Rehber için şöyle söyleyin: İbrahim'i ara, veya İbrahim'e mesaj yaz")
            return
        }
        var text = said.lowercase(TR).trim().removePrefix("ares ").trim()
        listOf(" uygulamasını aç", " uygulamasını", " klasörünü aç", " kategorisini aç", " aç").forEach {
            text = text.removeSuffix(it)
        }
        val q = simple(text)
        if (q.isEmpty()) return
        if (q == "ofis" || q == "ofisi") { openAres(); return }
        (LEFT + RIGHT).firstOrNull { simple(it) == q }?.let { category = it; voice.say("$it klasörü"); return }
        listOf("Telefon", "Mesajlar", "Kamera", "Chrome", "Galeri", "Ayarlar", "Takvim", "Saat")
            .firstOrNull { simple(it) == q }?.let { voice.say("$it açılıyor"); system(it); return }
        val all = apps()
        val found = all.firstOrNull { simple(it.label) == q }
            ?: if (q.length >= 3) all.firstOrNull { simple(it.label).contains(q) } else null
        if (found != null) { voice.say("${found.label} açılıyor"); launchApp(found) }
        else askLocal(said)
    }

    private fun startVoice() {
        voice.quiet()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen()
        else askMic.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun stopListening() {
        recognizer?.destroy()
        recognizer = null
        listening = false
    }

    private fun listen() {
        stopListening()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("Ses tanıma yok. Google uygulamasını yükleyin veya açın."); return
        }
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val said = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                stopListening()
                if (said != null) command(said)
            }
            override fun onError(error: Int) { stopListening(); voice.say("Sizi duyamadım, tekrar deneyin") }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        recognizer = r
        listening = true
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR"))
    }

    @Composable
    private fun T(s: String, size: Dp, color: Color = Neon, bold: Boolean = false, modifier: Modifier = Modifier) {
        val sp = with(LocalDensity.current) { size.toSp() }
        Text(s, modifier, color = color, fontSize = sp, lineHeight = sp * 1.15f, maxLines = 1,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    }

    @Composable
    private fun Home() {
        BackHandler { category = null; stopListening() }
        var now by remember { mutableStateOf(Date()) }
        LaunchedEffect(Unit) { while (true) { now = Date(); delay(1000) } }

        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
            val wide = maxWidth > maxHeight
            val sx = maxWidth / (if (wide) 1536 else 1024)
            val sy = maxHeight / (if (wide) 1024 else 1536)
            fun at(b: Box4) = Modifier.offset(sx * b.x, sy * b.y).size(sx * b.w, sy * b.h)

            Image(painterResource(if (wide) R.drawable.arkaplan_yatay else R.drawable.arkaplan_dikey),
                null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)

            val clock = if (wide) Box4(55, 77, 400, 116) else Box4(45, 95, 270, 185)
            val cal = if (wide) Box4(520, 74, 495, 122) else Box4(362, 95, 300, 185)
            val stat = if (wide) Box4(1075, 77, 410, 116) else Box4(710, 95, 268, 185)

            val timeSize = minOf(sy * clock.h * 0.45f, sx * clock.w * 0.3f)
            Column(at(clock).clickable { system("Saat") },
                Arrangement.Center, Alignment.CenterHorizontally) {
                T(SimpleDateFormat("HH:mm", TR).format(now), timeSize, bold = true)
                T(SimpleDateFormat("d MMMM yyyy", TR).format(now), timeSize * 0.34f)
                T(SimpleDateFormat("EEEE", TR).format(now), timeSize * 0.34f, Color.White)
            }
            MonthGrid(at(cal).clickable { system("Takvim") }, now,
                minOf(sy * cal.h / 10, sx * cal.w / 18))
            Status(at(stat), now, minOf(sy * stat.h / 6, sx * stat.w / 11))

            val tops = if (wide) listOf(243, 356, 466, 569, 662, 757) else listOf(380, 520, 658, 800, 936, 1075)
            listOf(LEFT, RIGHT).forEachIndexed { side, names ->
                names.forEachIndexed { i, name ->
                    val x = if (wide) (if (side == 0) 52 else 1357) else (if (side == 0) 40 else 892)
                    val w = if (wide) 128 else 92
                    val h = if (wide) 86 else 92
                    Box(at(Box4(x, tops[i], w, h)).clickable { category = name })
                    if (!wide) Box(at(Box4(x + 7, tops[i] + 57, w - 14, 27)).background(Color(0xFF04121C)),
                        Alignment.Center) {
                        T(name, minOf(sy * 19, sx * 16), Color.White)
                    }
                }
            }

            val dockY = if (wide) 898 else 1345
            val dockX = if (wide) listOf(125, 318, 510, 922, 1112, 1300) else listOf(70, 196, 326, 610, 740, 868)
            listOf("Telefon", "Mesajlar", "Kamera", "Chrome", "Galeri", "Ayarlar").forEachIndexed { i, n ->
                Box(at(Box4(dockX[i], dockY, if (wide) 110 else 90, if (wide) 86 else 112)).clickable { system(n) })
            }
            val mic = if (wide) Box4(708, 896, 122, 90) else Box4(460, 1335, 104, 115)
            Box(at(mic).clickable { startVoice() })

            Box(Modifier.align(Alignment.TopCenter).padding(top = 2.dp)
                .background(Panel).border(1.dp, Neon).clickable { openAres() }
                .padding(horizontal = 18.dp, vertical = 4.dp)) { T("ARES AI", 16.dp, bold = true) }

            category?.let { CategoryWindow(it) }
            if (listening) Listening()
        }
    }

    @Composable
    private fun MonthGrid(modifier: Modifier, now: Date, size: Dp) {
        val c = Calendar.getInstance(TR).apply { time = now }
        val today = c.get(Calendar.DAY_OF_MONTH)
        val days = c.getActualMaximum(Calendar.DAY_OF_MONTH)
        c.set(Calendar.DAY_OF_MONTH, 1)
        val empty = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val cells = List(empty) { "" } + (1..days).map { it.toString() }
        Column(modifier.padding(horizontal = 4.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            T(SimpleDateFormat("LLLL yyyy", TR).format(now).uppercase(TR), size * 1.2f, bold = true)
            val head = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")
            (listOf(head) + cells.chunked(7)).forEach { week ->
                Row(Modifier.fillMaxWidth()) {
                    for (i in 0..6) {
                        val d = week.getOrElse(i) { "" }
                        Box(Modifier.weight(1f), Alignment.Center) {
                            T(d, size, Color.White, d == today.toString(),
                                if (d == today.toString()) Modifier.background(Color(0x8800AFFF))
                                    .border(1.dp, Neon).padding(horizontal = 3.dp) else Modifier)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Status(modifier: Modifier, now: Date, size: Dp) {
        var temp by remember { mutableStateOf("--°C") }
        var code by remember { mutableStateOf(-1) }
        var city by remember { mutableStateOf("Konum yok") }
        val here = place
        LaunchedEffect(here) {
            while (here != null) {
                val lat = String.format(Locale.US, "%.2f", here.latitude)
                val lon = String.format(Locale.US, "%.2f", here.longitude)
                withContext(Dispatchers.IO) {
                    try {
                        @Suppress("DEPRECATION")
                        Geocoder(this@MainActivity, TR).getFromLocation(here.latitude, here.longitude, 1)
                            ?.firstOrNull()?.let { it.adminArea ?: it.locality }
                    } catch (e: Exception) { null }
                }.let { city = it ?: "Konumum" }
                val result = withContext(Dispatchers.IO) {
                    try {
                        val c = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code")
                            .openConnection()
                        c.connectTimeout = 8000
                        c.readTimeout = 8000
                        val j = JSONObject(c.getInputStream().bufferedReader().use { it.readText() })
                            .getJSONObject("current")
                        Math.round(j.getDouble("temperature_2m")) to j.getInt("weather_code")
                    } catch (e: Exception) { null }
                }
                if (result != null) { temp = "${result.first}°C"; code = result.second }
                delay(if (result != null) 30 * 60_000L else 60_000L)
                findLocation()
            }
        }
        val (sign, sky) = when (code) {
            0 -> "☀" to "Açık"
            1, 2 -> "⛅" to "Parçalı bulutlu"
            3 -> "☁" to "Bulutlu"
            45, 48 -> "≡" to "Sisli"
            in 51..67, in 80..82 -> "☂" to "Yağmurlu"
            in 71..77, 85, 86 -> "❄" to "Karlı"
            in 95..99 -> "⚡" to "Fırtınalı"
            else -> "…" to "Bekleniyor"
        }
        val battery = remember(now) {
            getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        }
        val wifi = remember(now) { applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled }
        val bt = remember(now) { Settings.Global.getInt(contentResolver, "bluetooth_on", 0) == 1 }

        Row(modifier.clip(CutCornerShape(10.dp))) {
            Box(Modifier.weight(0.74f).fillMaxHeight().clickable {
                when {
                    !hasLocation() -> askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    place == null -> { findLocation(); open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                    else -> open(Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/search?q=" + Uri.encode("$city hava durumu"))))
                }
            }) {
                Image(painterResource(R.drawable.sehir), null,
                    Modifier.fillMaxHeight().fillMaxWidth(0.65f).align(Alignment.CenterEnd),
                    contentScale = ContentScale.Crop)
                Column(Modifier.align(Alignment.CenterStart).padding(start = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    T("$sign\uFE0E", size * 1.3f)
                    T(temp, size * 1.4f, bold = true)
                    T(city, size * 0.8f)
                    T(sky, size * 0.7f, Color.White)
                }
            }
            Column(Modifier.weight(0.26f).fillMaxHeight()) {
                Item(R.drawable.ic_pil, "%$battery", true, size, Intent.ACTION_POWER_USAGE_SUMMARY)
                Item(R.drawable.ic_wifi, "Wi-Fi", wifi, size, Settings.ACTION_WIFI_SETTINGS)
                Item(R.drawable.ic_bt, "Bluetooth", bt, size, Settings.ACTION_BLUETOOTH_SETTINGS)
            }
        }
    }

    @Composable
    private fun ColumnScope.Item(icon: Int, label: String, on: Boolean, size: Dp, action: String) {
        val color = if (on) Neon else Color.Gray
        Column(Modifier.weight(1f).fillMaxWidth().clickable { open(Intent(action)) },
            Arrangement.Center, Alignment.CenterHorizontally) {
            Image(painterResource(icon), label, Modifier.weight(1f).aspectRatio(1f),
                colorFilter = ColorFilter.tint(color))
            T(label, size * 0.6f, color)
        }
    }

    @Composable
    private fun CategoryWindow(name: String) {
        val prefs = remember { getSharedPreferences("kategoriler", MODE_PRIVATE) }
        var saved by remember(name) { mutableStateOf(prefs.getStringSet(name, emptySet())!!.toSet()) }
        var adding by remember(name) { mutableStateOf(false) }
        val all = remember(name) { apps() }
        fun save(s: Set<String>) { saved = s; prefs.edit().putStringSet(name, s).apply() }

        Dialog(onDismissRequest = { category = null }) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(0.8f).clip(CutCornerShape(24.dp))
                .background(Panel).border(2.dp, Neon, CutCornerShape(24.dp)).padding(20.dp)) {
                T(if (adding) "$name: Uygulama Seç" else name.uppercase(TR), 22.dp, bold = true)
                T(if (adding) "Seçmek için dokunun" else "Silmek için basılı tutun", 12.dp, Color.Gray)
                val list = if (adding) all else all.filter { "${it.pkg}/${it.cls}" in saved }
                LazyColumn(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    items(list) { a ->
                        val key = "${a.pkg}/${a.cls}"
                        val icon = remember(key) {
                            try { packageManager.getActivityIcon(ComponentName(a.pkg, a.cls)).toBitmap(96, 96).asImageBitmap() }
                            catch (e: Exception) { null }
                        }
                        Row(Modifier.fillMaxWidth().combinedClickable(
                            onClick = {
                                if (!adding) launchApp(a)
                                else save(if (key in saved) saved - key else saved + key)
                            },
                            onLongClick = { if (!adding) { save(saved - key); toast("${a.label} listeden silindi") } }
                        ).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (icon != null) Image(icon, null, Modifier.size(40.dp))
                            T(a.label, 17.dp, Color.White, modifier = Modifier.padding(start = 14.dp).weight(1f))
                            if (adding && key in saved) T("✓", 22.dp, bold = true)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Button(if (adding) "TAMAM" else "+ Uygulama Ekle") { adding = !adding }
                    Button("KAPAT") { category = null }
                }
            }
        }
    }

    @Composable
    private fun Button(label: String, onClick: () -> Unit) {
        Box(Modifier.border(1.dp, Neon, CutCornerShape(10.dp)).clickable(onClick = onClick).padding(14.dp, 10.dp)) {
            T(label, 15.dp, bold = true)
        }
    }

    @Composable
    private fun Listening() {
        val pulse by rememberInfiniteTransition(label = "a").animateFloat(
            0.7f, 1.2f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "b")
        Column(Modifier.fillMaxSize().background(Color(0xCC000A14)).clickable { stopListening() },
            Arrangement.Center, Alignment.CenterHorizontally) {
            Box(Modifier.size(150.dp).scale(pulse).border(4.dp, Neon, CircleShape).padding(25.dp)
                .background(Color(0x6635E0FF), CircleShape))
            Spacer(Modifier.height(40.dp))
            T("Ares Dinliyor...", 28.dp, bold = true)
        }
    }
}

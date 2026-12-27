package me.bmax.apatch.theme

import android.content.Context
import android.os.Bundle
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.bmax.apatch.BuildConfig
import me.bmax.apatch.ui.theme.apatch.APatchColors
import me.bmax.apatch.ui.theme.apatch.APatchTheme
import me.bmax.apatch.ui.theme.apatch.LocalAPatchColors
import org.json.JSONArray
import top.yukonga.miuix.kmp.theme.Colors
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

private const val MAX = 1500000

class FTheme private constructor(val json: JSONObject, private val colors: Map<String, Color>) {
    val id: String = json.getString("id")
    val name: String = json.getString("name")
    val author: String = json.optString("author", "-")
    val version: Int = json.optInt("version", 1)
    val description: String = json.optString("description")
    val dark: Boolean = json.getBoolean("dark")

    val image: ImageBitmap? by lazy {
        val s = json.optString("image")
        if (s.isEmpty()) null else {
            val b = Base64.decode(s, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap()
        }
    }

    fun applyTo(c: APatchColors): APatchColors {
        val art = json.has("image")
        fun g(k: String, d: Color) = colors[k] ?: d
        return c.copy(
            isDark = dark,
            background = if (art) Color.Transparent else g("background", c.background),
            backgroundElevated = g("backgroundElevated", c.backgroundElevated),
            surface = g("surface", c.surface).copy(alpha = if (art) 0.72f else 1f),
            surfaceVariant = g("surfaceVariant", c.surfaceVariant).copy(alpha = if (art) 0.72f else 1f),
            surfacePressed = g("surfacePressed", c.surfacePressed),
            surfaceDock = g("surfaceDock", c.surfaceDock).copy(alpha = if (art) 0.85f else 1f),
            border = g("border", c.border),
            borderStrong = g("borderStrong", c.borderStrong),
            divider = g("divider", c.divider),
            textPrimary = g("textPrimary", c.textPrimary),
            textSecondary = g("textSecondary", c.textSecondary),
            textTertiary = g("textTertiary", c.textTertiary),
            accent = g("accent", c.accent),
            onAccent = g("onAccent", c.onAccent),
            accentSubtle = g("accentSubtle", g("accent", c.accent).copy(alpha = 0.18f)),
            accentBorder = g("accentBorder", g("accent", c.accent).copy(alpha = 0.45f)),
            success = g("success", c.success),
            warning = g("warning", c.warning),
            danger = g("danger", c.danger),
        )
    }

    fun applyMiuix(c: Colors): Colors {
        val art = json.has("image")
        fun g(k: String, d: Color) = colors[k] ?: d
        val card = g("surface", c.surfaceContainer).copy(alpha = if (art) 0.85f else 1f)
        val bg = g("background", c.background)
        val text = g("textPrimary", c.onSurface)
        return c.copy(
            primary = g("accent", c.primary),
            onPrimary = g("onAccent", c.onPrimary),
            background = bg,
            surface = bg.copy(alpha = if (art) 0.4f else 1f),
            onBackground = text,
            onSurface = text,
            surfaceVariant = card,
            surfaceContainer = card,
            surfaceContainerHigh = card,
            onSurfaceContainer = text,
        )
    }

    companion object {
        fun parse(text: String): FTheme {
            val j = JSONObject(text)
            require(j.getInt("format") == 1) { "Versi format tidak didukung" }
            require(j.getString("id").matches(Regex("[a-z0-9_-]{1,40}"))) { "ID tema tidak valid" }
            require(j.getString("name").isNotBlank()) { "Nama tema kosong" }
            j.getBoolean("dark")
            if (j.has("image")) {
                val b = Base64.decode(j.getString("image"), Base64.DEFAULT)
                val o2 = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(b, 0, b.size, o2)
                require(o2.outWidth in 1..4096 && o2.outHeight in 1..4096) { "Gambar rusak atau terlalu besar" }
            }
            val o = j.getJSONObject("colors")
            val map = o.keys().asSequence().associateWith {
                val v = o.getString(it)
                require(v.matches(Regex("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})"))) { "Warna tidak valid: $it" }
                Color(android.graphics.Color.parseColor(v))
            }
            require("background" in map && "textPrimary" in map && "accent" in map) { "Warna wajib belum lengkap" }
            return FTheme(j, map)
        }
    }
}

object ThemeEngine {
    private var current by mutableStateOf<FTheme?>(null)
    private var loaded = false
    private fun prefs(c: Context) = c.getSharedPreferences("fishsu_theme", Context.MODE_PRIVATE)
    private fun file(c: Context, id: String) =
        File(File(c.filesDir, "themes").apply { mkdirs() }, "$id.fishsu-theme")

    fun installed(c: Context): List<FTheme> = File(c.filesDir, "themes").listFiles().orEmpty()
        .mapNotNull { runCatching { FTheme.parse(it.readText()) }.getOrNull() }

    fun active(c: Context): FTheme? {
        if (!loaded) {
            loaded = true
            val id = prefs(c).getString("id", null)
            current = installed(c).firstOrNull { it.id == id }
        }
        return current
    }

    fun apply(c: Context, t: FTheme?) {
        prefs(c).edit().putString("id", t?.id).apply()
        loaded = true
        current = t
    }

    fun install(c: Context, t: FTheme) {
        file(c, t.id).writeText(t.json.toString())
        if (active(c)?.id == t.id) current = t
    }

    fun delete(c: Context, t: FTheme) {
        if (active(c)?.id == t.id) apply(c, null)
        file(c, t.id).delete()
    }
}

@Composable
private fun BoxScope.Wallpaper(t: FTheme) {
    val img = t.image ?: return
    Image(img, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    Box(Modifier.matchParentSize().background(if (t.dark) Color(0x73000000) else Color(0x8CFFFFFF)))
}

@Composable
fun Backdrop(content: @Composable () -> Unit) {
    val t = ThemeEngine.active(LocalContext.current)
    Box(Modifier.fillMaxSize()) {
        t?.let { Wallpaper(it) }
        content()
    }
}

private fun InputStream.readLimited(max: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (true) {
        val n = read(buf)
        if (n < 0) return out.toByteArray()
        out.write(buf, 0, n)
        require(out.size() <= max) { "File terlalu besar" }
    }
}

private fun get(url: String, max: Int): ByteArray {
    require(url.startsWith("https://")) { "Harus HTTPS" }
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 15000
    c.readTimeout = 15000
    try {
        check(c.responseCode == 200) { "GitHub menjawab HTTP ${c.responseCode}" }
        return c.inputStream.use { it.readLimited(max) }
    } finally {
        c.disconnect()
    }
}

private suspend fun fetchStore(): List<Pair<FTheme, Int>> = withContext(Dispatchers.IO) {
    val repo = BuildConfig.GITHUB_REPO
    val list = JSONArray(String(get("https://api.github.com/repos/$repo/contents/themes", 500000)))
    (0 until list.length()).map { list.getJSONObject(it) }
        .filter { it.getString("name").endsWith(".fishsu-theme") && it.getInt("size") <= MAX }
        .mapNotNull { item ->
            runCatching {
                val url = item.getString("download_url")
                require(url.startsWith("https://raw.githubusercontent.com/"))
                val data = get(url, MAX)
                val sha = MessageDigest.getInstance("SHA-1")
                    .apply { update("blob ${data.size}\u0000".toByteArray()) }
                    .digest(data).joinToString("") { "%02x".format(it) }
                require(sha == item.getString("sha")) { "File rusak" }
                FTheme.parse(String(data)) to data.size
            }.getOrNull()
        }
}

class ThemeStoreActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { APatchTheme { Backdrop { Store() } } }
    }
}

@Composable
private fun Preview(t: FTheme, info: String, onClick: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    val c = t.applyTo(LocalAPatchColors.current)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))) {
    Wallpaper(t)
    Column(
        Modifier.fillMaxWidth().background(c.background, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (t.image != null) Spacer(Modifier.height(180.dp))
        Text(t.name, color = c.textPrimary, style = MaterialTheme.typography.titleLarge)
        Text("${t.author} · v${t.version}$info", color = c.textSecondary)
        Column(Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(14.dp)).padding(12.dp)) {
            Text(t.description.ifBlank { "Contoh kartu" }, color = c.textPrimary)
            Text("Teks sekunder", color = c.textSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompositionLocalProvider(LocalAPatchColors provides c) { actions() }
        }
    }
    }
}

@Composable
private fun Action(label: String, onClick: () -> Unit) {
    val c = LocalAPatchColors.current
    Button(onClick, colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)) {
        Text(label)
    }
}

@Composable
private fun Store() {
    val ctx = LocalContext.current
    val c = LocalAPatchColors.current
    var store by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf<Boolean?>(null) }
    var remote by remember { mutableStateOf<List<Pair<FTheme, Int>>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var installed by remember { mutableStateOf(ThemeEngine.installed(ctx)) }
    var pending by remember { mutableStateOf<FTheme?>(null) }
    val active = ThemeEngine.active(ctx)

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()
    fun save(t: FTheme) {
        runCatching { ThemeEngine.install(ctx, t) }
            .onSuccess { toast("${t.name} terpasang") }
            .onFailure { toast("Gagal: ${it.message}") }
        installed = ThemeEngine.installed(ctx)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            FTheme.parse(String(ctx.contentResolver.openInputStream(uri)!!.use { it.readLimited(MAX) }))
        }.onSuccess { pending = it }.onFailure { toast("File ditolak: ${it.message}") }
    }
    LaunchedEffect(reload) {
        loading = true
        error = null
        runCatching { fetchStore() }.onSuccess { remote = it }.onFailure { error = it.message }
        loading = false
    }

    MaterialTheme(
        colorScheme = (if (c.isDark) darkColorScheme() else lightColorScheme()).copy(
            primary = c.accent, background = c.background, surface = c.surface,
            onBackground = c.textPrimary, onSurface = c.textPrimary, onSurfaceVariant = c.textSecondary,
            surfaceContainerHigh = c.backgroundElevated,
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = c.background) {
            Column(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Toko Tema", style = MaterialTheme.typography.headlineMedium)
                Row {
                    TextButton({ store = true }) { Text(if (store) "● Toko" else "Toko") }
                    TextButton({ store = false }) { Text(if (!store) "● Terpasang" else "Terpasang") }
                    TextButton({ picker.launch(arrayOf("*/*")) }) { Text("Impor") }
                    TextButton({ reload++ }) { Text("Sinkron") }
                }
                Row {
                    listOf(null to "Semua", true to "Gelap", false to "Terang").forEach { (m, label) ->
                        TextButton({ mode = m }) { Text(if (mode == m) "● $label" else label) }
                    }
                    TextButton({ ThemeEngine.apply(ctx, null) }) { Text("Reset") }
                }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Cari tema") }, singleLine = true)
                val shown = (if (store) remote else installed.map { it to it.json.optString("image").length * 3 / 4 })
                    .filter { (t, _) -> t.name.contains(query, true) && (mode == null || t.dark == mode) }
                if (store && loading) CircularProgressIndicator()
                if (store && error != null) Text("Gagal memuat: $error. Tekan Sinkron untuk mencoba lagi.")
                if (shown.isEmpty() && !(store && (loading || error != null))) Text("Belum ada tema.")
                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(shown) { (t, size) ->
                        val local = installed.firstOrNull { it.id == t.id }
                        Preview(t, " · ${size / 1024} KB", { pending = t }) {
                            when {
                                local == null -> Action("Unduh") { save(t) }
                                store && t.version > local.version -> Action("Update") { save(t) }
                                active?.id == t.id -> Action("Dipakai") {}
                                else -> Action("Terapkan") { ThemeEngine.apply(ctx, local) }
                            }
                            if (!store) Action("Hapus") {
                                ThemeEngine.delete(ctx, t)
                                installed = ThemeEngine.installed(ctx)
                            }
                        }
                    }
                }
            }
        }
        pending?.let { t ->
            AlertDialog(
                onDismissRequest = { pending = null },
                title = { Text("Pratinjau") },
                text = { Preview(t, "", {}) {} },
                confirmButton = {
                    TextButton({ save(t); ThemeEngine.apply(ctx, t); pending = null }) { Text("Pasang dan terapkan") }
                },
                dismissButton = { TextButton({ pending = null }) { Text("Batal") } },
            )
        }
    }
}

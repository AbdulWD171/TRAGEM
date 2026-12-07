@file:OptIn(ExperimentalMaterial3Api::class)

package com.tragem.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val Blue = Color(0xFF1A73E8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var dark by remember { mutableStateOf(Prefs.dark(this@MainActivity)) }
            val scheme = if (dark) darkColorScheme(primary = Color(0xFF8AB4F8))
            else lightColorScheme(
                primary = Blue,
                background = Color(0xFFF8F9FB),
                surface = Color.White
            )
            MaterialTheme(colorScheme = scheme) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        App(dark) {
                            dark = it
                            Prefs.setDark(this@MainActivity, it)
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ أدوات مشتركة

private fun a11yEnabled(ctx: Context): Boolean {
    val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        ?: return false
    return s.contains("${ctx.packageName}/") && s.contains("TragemAccessibilityService")
}

@Composable
private fun rememberTts(): (String) -> Unit {
    val ctx = LocalContext.current
    var ready by remember { mutableStateOf(false) }
    val tts = remember { TextToSpeech(ctx) { ready = it == TextToSpeech.SUCCESS } }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }
    return { text ->
        if (ready) {
            val ar = text.any { it in '\u0600'..'\u06FF' }
            tts.setLanguage(if (ar) Locale("ar") else Locale.ENGLISH)
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "tragem")
        }
    }
}

@Composable
private fun SoftText(text: String, size: Int = 13) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = size.sp)
}

@Composable
private fun StepCard(title: String, desc: String, done: Boolean, action: String, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(1.dp),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                if (done) Text("✓ مفعّل", color = Color(0xFF188038), fontWeight = FontWeight.Medium)
            }
            SoftText(desc)
            if (!done) OutlinedButton(onClick = onClick) { Text(action) }
        }
    }
}

// ------------------------------------------------------------------ الهيكل

@Composable
private fun App(dark: Boolean, onDark: (Boolean) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val labels = listOf("الرئيسية", "المترجم", "السجل", "الإعدادات")
    val icons = listOf("⌂", "文A", "★", "⚙")
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar {
                labels.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Text(icons[i]) },
                        label = { Text(t) }
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> HomeTab()
                1 -> TranslateTab()
                2 -> HistoryTab()
                else -> SettingsTab(dark, onDark)
            }
        }
    }
}

// ------------------------------------------------------------------ الرئيسية

@Composable
private fun HomeTab() {
    val ctx = LocalContext.current
    var overlayOk by remember { mutableStateOf(Settings.canDrawOverlays(ctx)) }
    var a11yOk by remember { mutableStateOf(a11yEnabled(ctx)) }
    var notifOk by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var running by remember { mutableStateOf(OverlayService.running) }
    var capOk by remember { mutableStateOf(OverlayService.captureActive) }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifOk = it }
    val capLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == Activity.RESULT_OK && data != null) {
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, OverlayService::class.java)
                    .setAction(OverlayService.ACTION_CAPTURE)
                    .putExtra(OverlayService.EXTRA_CODE, r.resultCode)
                    .putExtra(OverlayService.EXTRA_DATA, data)
            )
            running = true
            capOk = true
        }
    }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                overlayOk = Settings.canDrawOverlays(ctx)
                a11yOk = a11yEnabled(ctx)
                running = OverlayService.running
                capOk = OverlayService.captureActive
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(16.dp))
        Text("تراجم", fontSize = 36.sp, fontWeight = FontWeight.Bold)
        SoftText("TRAGEM · ترجمة عربي ⇄ إنجليزي فوق أي تطبيق", 14)

        StepCard("١. الظهور فوق التطبيقات", "لعرض الفقاعة العائمة والترجمة فوق الشاشة.", overlayOk, "منح الإذن") {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
        }
        StepCard(
            "٢. خدمة إمكانية الوصول",
            "لقراءة النص الظاهر عند ضغط الفقاعة فقط. المعالجة على جهازك ولا يُرسل شيء للخارج.\n" +
                    "أندرويد 13+: إذا كان الخيار رمادياً، افتح معلومات التطبيق ← ⋮ ← «السماح بالإعدادات المقيّدة» ثم ارجع.",
            a11yOk, "فتح الإعدادات"
        ) { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        if (Build.VERSION.SDK_INT >= 33) {
            StepCard("٣. الإشعارات", "مطلوبة لتشغيل الفقاعة في الخلفية.", notifOk, "منح الإذن") {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val ready = overlayOk && a11yOk && notifOk
        Button(
            onClick = {
                if (running) {
                    ctx.startService(Intent(ctx, OverlayService::class.java).setAction(OverlayService.ACTION_STOP))
                    running = false
                    capOk = false
                } else {
                    ContextCompat.startForegroundService(ctx, Intent(ctx, OverlayService::class.java))
                    running = true
                }
            },
            enabled = ready || running,
            modifier = Modifier.fillMaxWidth().height(54.dp)
        ) { Text(if (running) "إيقاف الفقاعة" else "تشغيل الفقاعة", fontSize = 17.sp) }

        StepCard(
            "٤. ترجمة النص داخل الصور (اختياري)",
            "يلتقط الشاشة عند الترجمة فقط ويقرأ الصور بـ OCR على جهازك. اختر «الشاشة بالكامل» في نافذة الموافقة. " +
                    "يظهر مؤشر مشاركة الشاشة أثناء التفعيل. شغّل الفقاعة أولاً.",
            capOk, "تفعيل ترجمة الصور"
        ) {
            if (!running) {
                Toast.makeText(ctx, "شغّل الفقاعة أولاً", Toast.LENGTH_SHORT).show()
            } else {
                val mpm = ctx.getSystemService(MediaProjectionManager::class.java)
                capLauncher.launch(mpm.createScreenCaptureIntent())
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("طريقة الاستخدام", fontWeight = FontWeight.SemiBold)
                SoftText("• ضغطة على الفقاعة: ترجمة الشاشة كاملة (النص والصور). ضغطة ثانية لإخفاء الترجمة.")
                SoftText("• ضغطة مطولة على الفقاعة: حدّد منطقة بإصبعك لترجمتها وحفظها في السجل.")
                SoftText("• اسحب الفقاعة لتحريكها. يمكنك أيضاً التشغيل من لوحة الإعدادات السريعة (أضف بلاطة «تراجم»).")
                SoftText("• أول ترجمة تحتاج إنترنت لتنزيل نموذج اللغة مرة واحدة، وبعدها تعمل بدون إنترنت.")
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ------------------------------------------------------------------ المترجم والمحادثة

@Composable
private fun TranslateTab() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val speak = rememberTts()
    val clipboard = LocalClipboardManager.current
    val db = remember { HistoryDb.get(ctx) }

    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var entryId by remember { mutableStateOf<Long?>(null) }
    var fav by remember { mutableStateOf(false) }

    val convo = remember { mutableStateListOf<Pair<String, String>>() }
    var pendingLang by remember { mutableStateOf("ar") }

    val stt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == Activity.RESULT_OK && said != null) {
            scope.launch {
                val tr = runCatching { TranslatorEngine.translate(said, pendingLang) }.getOrNull()
                if (tr != null) {
                    convo.add(0, said to tr)
                    speak(tr)
                } else {
                    Toast.makeText(ctx, "تعذّرت الترجمة (تحقق من الإنترنت أول مرة)", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun listen(lang: String) {
        pendingLang = lang
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (lang == "ar") "ar-EG" else "en-US")
        try { stt.launch(i) } catch (e: Exception) {
            Toast.makeText(ctx, "التعرف على الصوت غير متاح على هذا الجهاز", Toast.LENGTH_LONG).show()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("المترجم", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            placeholder = { Text("اكتب أو الصق نصاً عربياً أو إنجليزياً") },
            textStyle = TextStyle(textDirection = TextDirection.Content, fontSize = 17.sp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = input.isNotBlank() && !busy,
                onClick = {
                    busy = true; err = null; fav = false
                    scope.launch {
                        try {
                            val tr = TranslatorEngine.translate(input)
                            if (tr == null) err = "اللغة غير مدعومة أو النص قصير جداً (عربي/إنجليزي فقط)"
                            else {
                                output = tr
                                entryId = withContext(Dispatchers.IO) { db.add(input.trim(), tr) }
                            }
                        } catch (e: Exception) {
                            err = "تعذّرت الترجمة: تحقق من الإنترنت لتنزيل النموذج أول مرة"
                        } finally { busy = false }
                    }
                }
            ) { Text(if (busy) "جارٍ الترجمة…" else "ترجم") }
            OutlinedButton(onClick = { input = ""; output = ""; err = null }) { Text("مسح") }
        }
        err?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        if (output.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(output, style = TextStyle(textDirection = TextDirection.Content, fontSize = 18.sp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { speak(output) }) { Text("🔊 نطق") }
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(output))
                            Toast.makeText(ctx, "تم النسخ", Toast.LENGTH_SHORT).show()
                        }) { Text("نسخ") }
                        TextButton(onClick = {
                            val id = entryId
                            if (id != null) {
                                fav = !fav
                                scope.launch(Dispatchers.IO) { db.setFav(id, fav) }
                            }
                        }) { Text(if (fav) "★ في المفضلة" else "☆ مفضلة") }
                    }
                }
            }
        }

        HorizontalDivider()
        Text("وضع المحادثة", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        SoftText("تحدّث بالعربية أو الإنجليزية فتُترجم جملتك وتُنطق للطرف الآخر.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { listen("ar") }, modifier = Modifier.weight(1f)) { Text("🎤 عربي") }
            Button(onClick = { listen("en") }, modifier = Modifier.weight(1f)) { Text("🎤 English") }
        }
        convo.forEach { (said, tr) ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().clickable { speak(tr) }
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SoftText(said, 14)
                    Text(tr, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                        style = TextStyle(textDirection = TextDirection.Content))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ------------------------------------------------------------------ السجل والمفضلة

@Composable
private fun HistoryTab() {
    val ctx = LocalContext.current
    val db = remember { HistoryDb.get(ctx) }
    val speak = rememberTts()
    var favOnly by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    val entries = remember(favOnly, version) { db.list(favOnly) }
    val revealed = remember { mutableStateListOf<Long>() }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("السجل والمفضلة", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { favOnly = false }) {
                Text("الكل", fontWeight = if (!favOnly) FontWeight.Bold else FontWeight.Normal)
            }
            TextButton(onClick = { favOnly = true }) {
                Text("المفضلة", fontWeight = if (favOnly) FontWeight.Bold else FontWeight.Normal)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {
                val txt = entries.joinToString("\n\n") { "${it.src}\n→ ${it.dst}" }
                ctx.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, txt), null
                    )
                )
            }) { Text("تصدير") }
            TextButton(onClick = { db.clear(); version++ }) { Text("مسح الكل") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = review, onCheckedChange = { review = it; revealed.clear() })
            Spacer(Modifier.width(8.dp))
            Text("وضع المراجعة (بطاقات: اضغط لإظهار الترجمة)", fontSize = 14.sp)
        }
        Spacer(Modifier.height(8.dp))
        if (entries.isEmpty()) {
            SoftText("لا توجد عناصر بعد. ترجماتك من تبويب المترجم ومن تحديد المناطق ستظهر هنا.", 14)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(entries, key = { it.id }) { e ->
                val hidden = review && e.id !in revealed
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().clickable {
                        if (review) { if (e.id in revealed) revealed.remove(e.id) else revealed.add(e.id) }
                    }
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(e.src, fontSize = 15.sp, style = TextStyle(textDirection = TextDirection.Content))
                        if (hidden) SoftText("اضغط لإظهار الترجمة", 13)
                        else Text(
                            e.dst, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Blue,
                            style = TextStyle(textDirection = TextDirection.Content)
                        )
                        Row {
                            TextButton(onClick = { db.setFav(e.id, !e.fav); version++ }) {
                                Text(if (e.fav) "★" else "☆", fontSize = 18.sp)
                            }
                            TextButton(onClick = { speak(e.dst) }) { Text("🔊") }
                            TextButton(onClick = { db.delete(e.id); version++ }) { Text("حذف") }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ الإعدادات

@Composable
private fun SettingsTab(dark: Boolean, onDark: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    var excl by remember { mutableStateOf(Prefs.excludeSensitive(ctx)) }
    var ocr by remember { mutableStateOf(Prefs.ocrOnTap(ctx)) }

    @Composable
    fun Setting(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium)
                SoftText(desc)
            }
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text("الإعدادات", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Setting("الوضع الداكن", "الواجهة فاتحة افتراضياً.", dark, onDark)
        Setting(
            "استثناء التطبيقات الحساسة",
            "لا تُترجم تطبيقات البنوك والمحافظ ومديري كلمات المرور. حقول كلمات المرور مستثناة دائماً.",
            excl
        ) { excl = it; Prefs.setExcludeSensitive(ctx, it) }
        Setting(
            "قراءة الصور مع كل ضغطة",
            "عند التفعيل (وبعد تفعيل ترجمة الصور) تُقرأ الصور مع النص. أطفئه لترجمة أسرع تعتمد على النص فقط؛ وتحديد المنطقة يقرأ الصور دائماً.",
            ocr
        ) { ocr = it; Prefs.setOcrOnTap(ctx, it) }
        HorizontalDivider()
        SoftText("تراجم v1 · المعالجة على جهازك بالكامل. الإنترنت يُستخدم فقط لتنزيل نماذج اللغة مرة واحدة.")
    }
}

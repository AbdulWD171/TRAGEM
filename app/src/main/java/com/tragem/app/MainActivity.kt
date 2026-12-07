package com.tragem.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

private val Blue = Color(0xFF1A73E8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Blue,
                    background = Color(0xFFF8F9FB),
                    surface = Color.White
                )
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        HomeScreen()
                    }
                }
            }
        }
    }
}

private fun a11yEnabled(ctx: Context): Boolean {
    val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        ?: return false
    return s.contains("${ctx.packageName}/") && s.contains("TragemAccessibilityService")
}

@Composable
private fun HomeScreen() {
    val ctx = LocalContext.current
    var overlayOk by remember { mutableStateOf(Settings.canDrawOverlays(ctx)) }
    var a11yOk by remember { mutableStateOf(a11yEnabled(ctx)) }
    var notifOk by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    var running by remember { mutableStateOf(OverlayService.running) }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifOk = it }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                overlayOk = Settings.canDrawOverlays(ctx)
                a11yOk = a11yEnabled(ctx)
                running = OverlayService.running
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(24.dp))
        Text("تراجم", fontSize = 36.sp, fontWeight = FontWeight.Bold)
        Text("TRAGEM · ترجمة عربي ⇄ إنجليزي فوق أي تطبيق", color = Color(0xFF5F6368))
        Spacer(Modifier.height(4.dp))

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
                } else {
                    ContextCompat.startForegroundService(ctx, Intent(ctx, OverlayService::class.java))
                    running = true
                }
            },
            enabled = ready || running,
            modifier = Modifier.fillMaxWidth().height(54.dp)
        ) { Text(if (running) "إيقاف الفقاعة" else "تشغيل الفقاعة", fontSize = 17.sp) }

        Text(
            "طريقة الاستخدام: شغّل الفقاعة، افتح أي تطبيق أو موقع، ثم اضغط الفقاعة لترجمة الشاشة، واضغطها مرة أخرى لإخفاء الترجمة.\n" +
                    "أول ترجمة تحتاج إنترنت لتنزيل نموذج اللغة (مرة واحدة)، وبعدها تعمل بدون إنترنت.",
            color = Color(0xFF5F6368), fontSize = 13.sp
        )
    }
}

@Composable
private fun StepCard(title: String, desc: String, done: Boolean, action: String, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(1.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                if (done) Text("✓ مفعّل", color = Color(0xFF188038), fontWeight = FontWeight.Medium)
            }
            Text(desc, color = Color(0xFF5F6368), fontSize = 13.sp)
            if (!done) OutlinedButton(onClick = onClick) { Text(action) }
        }
    }
}

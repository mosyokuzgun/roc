package com.roc.ui

import android.os.Build
import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.roc.data.Prefs
import com.roc.data.TrackingState
import com.roc.service.TrackingService

class MainActivity : FragmentActivity() {
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        routeIntent(intent)
    }

    private fun routeIntent(i: Intent?) {
        val p = i?.getIntExtra(com.roc.data.NavBus.EXTRA_PAGE, -1) ?: -1
        if (p >= 0) { com.roc.data.NavBus.openAnalysis.value = p; i?.removeExtra(com.roc.data.NavBus.EXTRA_PAGE) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) routeIntent(intent)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyRecentsPrivacy()
        setContent {
            RocTheme {
                // Bekleyen hata raporu varsa önce yalnızca onu göster (ana ekran çöküyorsa bile görünsün)
                var crash by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(com.roc.CrashLog.read(this)) }
                val c = crash
                // Mevcut kullanıcılar (kayıt zaten açık) ilk açılışı görmesin
                var onboarded by androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf(Prefs.onboarded(this) || Prefs.tracking(this).also { if (it) Prefs.setOnboarded(this, true) })
                }
                if (c != null) {
                    androidx.compose.material3.Surface(Modifier.fillMaxSize()) {}
                    CrashReportDialog(c) { com.roc.CrashLog.clear(this); crash = null }
                } else if (AppLock.locked) LockScreen()
                else if (!onboarded) OnboardingScreen { onboarded = true }
                else AppRoot()
            }
        }
    }

    /** Kilit açıkken son uygulamalar ekranında içerik gizlenir (Android 13+). */
    fun applyRecentsPrivacy() {
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!Prefs.lockEnabled(this))
    }

    override fun onStart() {
        super.onStart()
        AppLock.onStart(this)
    }

    override fun onStop() {
        super.onStop()
        AppLock.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Kayıt açık olmalıyken sistem servisi kapattıysa yeniden başlat
        if (Prefs.tracking(this) && !TrackingState.running.value && TrackingService.hasLocationPermission(this)) {
            TrackingService.start(this)
        }
    }
}

private data class Tab(val title: String, val on: ImageVector, val off: ImageVector)

private val tabs = listOf(
    Tab(L("Günlük"), Icons.Filled.Map, Icons.Outlined.Map),
    Tab(L("Analiz"), Icons.Filled.Insights, Icons.Outlined.Insights),
    Tab(L("Ayarlar"), Icons.Filled.Settings, Icons.Outlined.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val navDay by com.roc.data.NavBus.openDay.collectAsState()
    androidx.compose.runtime.LaunchedEffect(navDay) { if (navDay != null) tab = 0 }
    val navPage by com.roc.data.NavBus.openAnalysis.collectAsState()
    androidx.compose.runtime.LaunchedEffect(navPage) { if (navPage != null) tab = 1 }
    Scaffold(
        bottomBar = {
            CompactBar(tabs.map { Triple(it.title, it.on, it.off) }, tab) { tab = it }
        }
    ) { pad ->
        Box(Modifier.padding(pad)) {
            when (tab) {
                0 -> DayScreen()
                1 -> AnalysisScreen()
                else -> SettingsScreen()
            }
        }
    }
}

/** Roc renkleri (tasarım dosyasındaki palet). Dinamik renk Ayarlar'da isteğe bağlı. */
private val RocDark = darkColorScheme(
    primary = Color(0xFFA8B4FF), onPrimary = Color(0xFF151A3D),
    primaryContainer = Color(0xFF252A3A), onPrimaryContainer = Color(0xFFDDE1FF),
    secondary = Color(0xFF6EE7B7), tertiary = Color(0xFFF0A6CA),
    background = Color(0xFF0E1014), onBackground = Color(0xFFE6E8EE),
    surface = Color(0xFF0E1014), onSurface = Color(0xFFE6E8EE),
    surfaceVariant = Color(0xFF22262E), onSurfaceVariant = Color(0xFF9AA0AC),
    surfaceContainerLowest = Color(0xFF0B0D10), surfaceContainerLow = Color(0xFF15181D),
    surfaceContainer = Color(0xFF1A1D24), surfaceContainerHigh = Color(0xFF22262E), surfaceContainerHighest = Color(0xFF2A2F38),
    outline = Color(0xFF3A404C), outlineVariant = Color(0xFF2A2F38),
)
private val RocLight = lightColorScheme(
    primary = Color(0xFF4F5BD5), onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE1FF), onPrimaryContainer = Color(0xFF151A3D),
    secondary = Color(0xFF059669), tertiary = Color(0xFFDB2777),
    background = Color(0xFFF7F8FB), surface = Color(0xFFF7F8FB),
    surfaceContainer = Color(0xFFEEF0F5), surfaceContainerHigh = Color(0xFFE6E9F0), surfaceContainerHighest = Color(0xFFDDE1EA),
)

@Composable
fun RocTheme(content: @Composable () -> Unit) {
    val dark = rocDark()
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) androidx.compose.runtime.SideEffect {
        (view.context as? android.app.Activity)?.window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val ctx = LocalContext.current
    val dynamic = com.roc.data.Prefs.dynamicColor(ctx)
    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> RocDark
        else -> RocLight
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
private fun CrashReportDialog(t: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = {},
        title = { Text(L("Bir sorun oluştu")) },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(L("Uygulama son açılışta hata verdi. Bu raporu geliştiriciye gönderirsen sorun düzeltilebilir."))
                androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp))
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(
                        t, Modifier.padding(top = 8.dp).heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    )
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(android.content.Intent.EXTRA_TEXT, t)
                }
                ctx.startActivity(android.content.Intent.createChooser(send, L("Hata raporunu paylaş")))
            }) { Text(L("Paylaş")) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onClose) { Text(L("Kapat ve devam et")) }
        }
    )
}



/** Kompakt alt menü: seçili sekme ikon + yazıyla renkli hap, diğerleri sadece ikon. */
@Composable
private fun CompactBar(items: List<Triple<String, ImageVector, ImageVector>>, selected: Int, onSelect: (Int) -> Unit) {
    val cs = androidx.compose.material3.MaterialTheme.colorScheme
    androidx.compose.material3.Surface(color = cs.surfaceContainer, tonalElevation = 0.dp) {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().navigationBarsPadding().height(56.dp).padding(horizontal = 12.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            items.forEachIndexed { i, (title, on, off) ->
                val sel = i == selected
                val bg by androidx.compose.animation.animateColorAsState(if (sel) cs.primary else Color.Transparent, label = "bg")
                val fg by androidx.compose.animation.animateColorAsState(if (sel) cs.onPrimary else cs.onSurfaceVariant, label = "fg")
                androidx.compose.foundation.layout.Row(
                    Modifier.height(40.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                        .background(bg)
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) { onSelect(i) }
                        .animateContentSize()
                        .padding(horizontal = if (sel) 16.dp else 20.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Icon(if (sel) on else off, title, Modifier.size(22.dp), tint = fg)
                    if (sel) Text("  " + title, color = fg, style = androidx.compose.material3.MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

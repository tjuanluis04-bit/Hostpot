package com.hotspotvivo

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.delay

private val Night = Color(0xFF0E1726)
private val Panel = Color(0xFF1A2842)
private val Amber = Color(0xFFFFB648)
private val Muted = Color(0xFF93A3BF)
private val Ink = Color(0xFFEEF2F8)

class MainActivity : ComponentActivity() {
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private var exempt by mutableStateOf(false)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent {
            MaterialTheme(darkColorScheme(
                primary = Amber, onPrimary = Night, background = Night, onBackground = Ink,
                surface = Night, onSurface = Ink,
                secondaryContainer = Amber, onSecondaryContainer = Night
            )) { App() }
        }
    }

    override fun onResume() {
        super.onResume()
        exempt = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
    }

    @Composable
    private fun App() {
        val prefs = remember { getSharedPreferences("cfg", MODE_PRIVATE) }
        var every by remember { mutableStateOf(prefs.getInt("every", 30)) }
        var pulse by remember { mutableStateOf(prefs.getInt("pulse", 0)) }
        var black by remember { mutableStateOf(false) }
        var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
        LaunchedEffect(Unit) { while (true) { now = SystemClock.elapsedRealtime(); delay(1000) } }

        if (black) { BlackScreen { black = false }; return }

        val on = KeepAliveService.since > 0
        val s = ((now - KeepAliveService.since) / 1000).coerceAtLeast(0)

        Surface(Modifier.fillMaxSize(), color = Night) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Hotspot Vivo", fontSize = 28.sp, fontWeight = FontWeight.Black)
                Beacon(on) {
                    val service = Intent(this@MainActivity, KeepAliveService::class.java)
                    if (on) stopService(service) else startForegroundService(service)
                }
                Text(
                    if (on) "Despierto hace %d h %02d min %02d s".format(s / 3600, s / 60 % 60, s % 60)
                    else "Enciende tu zona wifi y toca Activar",
                    fontWeight = FontWeight.SemiBold
                )
                if (on) Text(
                    when (KeepAliveService.lastOk) {
                        true -> "Internet responde"
                        false -> "Sin respuesta de internet, reintentando"
                        null -> "Comprobando internet…"
                    }, color = Muted
                )

                if (!exempt) Button(onClick = {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                }, modifier = Modifier.fillMaxWidth()) { Text("Permitir funcionar con ahorro de energía") }
                else Text("✓ Permiso de batería concedido", color = Muted)

                Card(colors = CardDefaults.cardColors(containerColor = Panel, contentColor = Ink)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Choice("Señal de actividad", "Cada cuánto usa los datos para que no se duerman",
                            listOf(15 to "15 s", 30 to "30 s", 60 to "60 s"), every) {
                            every = it; prefs.edit().putInt("every", it).apply()
                        }
                        Choice("Pulso de pantalla", "Si aún se corta, enciende la pantalla un instante",
                            listOf(0 to "No", 2 to "2 min", 5 to "5 min", 10 to "10 min"), pulse) {
                            pulse = it; prefs.edit().putInt("pulse", it).apply()
                        }
                    }
                }
                OutlinedButton(onClick = { black = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Modo pantalla negra (último recurso)")
                }
                TextButton(onClick = { openHotspot() }) { Text("Abrir ajustes de zona wifi") }
            }
        }
    }

    @Composable
    private fun Beacon(on: Boolean, toggle: () -> Unit) {
        val wave by rememberInfiniteTransition(label = "wave").animateFloat(
            0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "radius")
        Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
            if (on) Canvas(Modifier.fillMaxSize()) {
                repeat(3) { i ->
                    val p = (wave + i / 3f) % 1f
                    drawCircle(Amber.copy(alpha = (1 - p) * .7f),
                        radius = size.minDimension / 2 * (.62f + .38f * p), style = Stroke(3.dp.toPx()))
                }
            }
            Surface(onClick = toggle, shape = CircleShape, color = if (on) Amber else Panel,
                modifier = Modifier.size(150.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Text(if (on) "Detener" else "Activar", fontSize = 24.sp,
                        fontWeight = FontWeight.Bold, color = if (on) Night else Amber)
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Choice(title: String, help: String, options: List<Pair<Int, String>>, selected: Int, pick: (Int) -> Unit) {
        Column {
            Text(title, fontWeight = FontWeight.Bold)
            Text(help, color = Muted, fontSize = 13.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { (value, label) ->
                    FilterChip(selected = value == selected, onClick = { pick(value) }, label = { Text(label) })
                }
            }
        }
    }

    @Composable
    private fun BlackScreen(exit: () -> Unit) {
        DisposableEffect(Unit) {
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            window.attributes = window.attributes.apply { screenBrightness = 0.01f }
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            bars.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                window.attributes = window.attributes.apply { screenBrightness = -1f }
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                bars.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        BackHandler(onBack = exit)
        Box(Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { exit() }) },
            contentAlignment = Alignment.Center) {
            Text("Toca dos veces para salir", color = Color(0xFF333333))
        }
    }

    private fun openHotspot() {
        try {
            startActivity(Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        }
    }
}

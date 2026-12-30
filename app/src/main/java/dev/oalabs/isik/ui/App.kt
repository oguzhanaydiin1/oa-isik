package dev.oalabs.isik.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.oalabs.isik.Effect
import dev.oalabs.isik.LightState
import dev.oalabs.isik.LightViewModel
import dev.oalabs.isik.SearchStatus
import dev.oalabs.isik.govee.GoveeLan
import dev.oalabs.isik.govee.LanLog
import kotlin.math.roundToInt

private val CardShape = RoundedCornerShape(20.dp)
private val Pill = RoundedCornerShape(999.dp)

@Composable
fun App() {
    val vm: LightViewModel = viewModel()
    val s by vm.state.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf("home") }

    BackHandler(enabled = screen != "home") { screen = "home" }

    Box(
        Modifier
            .fillMaxSize()
            .background(Oa.Bg)
            .systemBarsPadding(),
    ) {
        when (screen) {
            "detail" -> DetailScreen(s, vm, onBack = { screen = "home" }, onTest = { screen = "test" })
            "test" -> TestScreen(s, vm, onBack = { screen = "home" })
            else -> HomeScreen(s, vm, onOpen = { screen = "detail" }, onTest = { screen = "test" })
        }
    }
}

/* ---------------- Ana ekran ---------------- */

@Composable
private fun HomeScreen(s: LightState, vm: LightViewModel, onOpen: () -> Unit, onTest: () -> Unit) {
    var askIp by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column {
            Text(subtitle(s), color = Oa.Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Odam",
                color = Oa.Text,
                fontSize = 34.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.6).sp,
            )
        }

        if (s.warning != null) WarningCard(s.warning, onTest)

        when (s.status) {
            SearchStatus.Ready -> NeonCard(s, vm, onOpen)
            SearchStatus.Searching -> Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        color = Oa.Amber,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("Neon İp aranıyor", color = Oa.Text, fontWeight = FontWeight.SemiBold)
                        Text("Ev Wi-Fi'ında Govee ışıkları taranıyor.", color = Oa.Muted, fontSize = 13.sp)
                    }
                }
            }
            SearchStatus.NotFound -> Card {
                Text("Neon İp bulunamadı", color = Oa.Text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Telefon ev Wi-Fi'ına bağlı mı, Govee Home'da bu ışığın \"LAN Control\" ayarı açık mı? " +
                        "Olmazsa ışığın IP adresini elle girebilirsin.",
                    color = Oa.Text2,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Tekrar ara", Modifier.weight(1f)) { vm.scan() }
                    SecondaryButton("IP ile ekle", Modifier.weight(1f)) { askIp = true }
                }
            }
        }

        SoonCard("Govee Şerit", "Bluetooth")
        SoonCard("Tuya Şerit", "Wi-Fi · yerel")

        if (s.status == SearchStatus.Ready) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Yeniden ara", Modifier.weight(1f)) { vm.scan() }
                SecondaryButton("IP değiştir", Modifier.weight(1f)) { askIp = true }
            }
        }
        SecondaryButton("Bağlantı testi", Modifier.fillMaxWidth(), onTest)
    }

    if (askIp) {
        IpDialog(
            initial = s.device?.ip ?: "192.168.1.",
            onDismiss = { askIp = false },
            onSave = {
                askIp = false
                vm.useManualIp(it)
            },
        )
    }
}

private fun subtitle(s: LightState): String = when {
    s.status != SearchStatus.Ready -> "Işıklar"
    s.on -> "1 ışık bağlı · açık"
    else -> "1 ışık bağlı · kapalı"
}

@Composable
private fun NeonCard(s: LightState, vm: LightViewModel, onOpen: () -> Unit) {
    val c = Color(s.color)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(Oa.Surface)
            .border(1.dp, Oa.Border, CardShape)
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Swatch(if (s.on) c else Oa.Border2, glow = s.on, size = 46)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Neon İp", color = Oa.Text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Spacer(Modifier.width(8.dp))
                Chip("Wi-Fi · yerel")
            }
            val detail = if (s.on) {
                if (s.effect != Effect.None) "Açık · ${s.effect.label}" else "Açık · %${s.brightness}"
            } else {
                "Kapalı"
            }
            Text(detail, color = Oa.Muted, fontSize = 13.sp)
            Text("${s.device?.sku ?: ""} · ${s.device?.ip ?: ""}", color = Oa.Faint, fontSize = 12.sp)
        }
        OaSwitch(s.on, "Neon İp'i aç veya kapat") { vm.setOn(it) }
    }
}

@Composable
private fun SoonCard(name: String, conn: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(Oa.Bg2)
            .border(1.dp, Oa.Border, CardShape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Swatch(Oa.Surface2, glow = false, size = 46)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = Oa.Text2, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text("$conn · sonraki sürümde", color = Oa.Faint, fontSize = 13.sp)
        }
        Text(
            "YAKINDA",
            color = Oa.SoonInk,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
            modifier = Modifier
                .border(1.dp, Oa.SoonBorder, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun IpDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Oa.Surface,
        title = { Text("Işığın IP adresi", color = Oa.Text) },
        text = {
            Column {
                Text(
                    "Modemin arayüzünde ya da Govee Home'da cihaz bilgisinde görünür.",
                    color = Oa.Text2,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }) { Text("Kaydet", color = Oa.Amber) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Vazgeç", color = Oa.Muted) }
        },
    )
}

/* ---------------- Işık detayı ---------------- */

private val Presets = listOf(
    "Kırmızı" to 0xFFFF4D4D,
    "Amber" to 0xFFFFB020,
    "Sıcak beyaz" to 0xFFFFE2B8,
    "Yeşil" to 0xFF3DDC84,
    "Turkuaz" to 0xFF2DD4BF,
    "Mavi" to 0xFF4D8BFF,
    "Mor" to 0xFF8B5CF6,
    "Pembe" to 0xFFEC4899,
)

@Composable
private fun DetailScreen(s: LightState, vm: LightViewModel, onBack: () -> Unit, onTest: () -> Unit) {
    val c = Color(s.color)
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Neon İp", color = Oa.Text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                Text(
                    "Govee ${s.device?.sku ?: ""} · Wi-Fi · yerel",
                    color = Oa.Muted,
                    fontSize = 13.sp,
                )
            }
            OaSwitch(s.on, "Neon İp'i aç veya kapat") { vm.setOn(it) }
        }

        if (s.warning != null) WarningCard(s.warning, onTest)

        // Önizleme
        Box(
            Modifier
                .fillMaxWidth()
                .clip(CardShape)
                .background(Oa.Surface)
                .border(1.dp, Oa.Border, CardShape)
                .padding(vertical = 28.dp, horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .shadow(
                        elevation = if (s.on) 22.dp else 0.dp,
                        shape = Pill,
                        ambientColor = c,
                        spotColor = c,
                    )
                    .clip(Pill)
                    .background(if (s.on) c.copy(alpha = 0.35f + 0.65f * s.brightness / 100f) else Oa.Border2),
            )
        }

        Section("Parlaklık", "%${s.brightness}") {
            Slider(
                value = s.brightness.toFloat(),
                onValueChange = { vm.setBrightness(it.roundToInt()) },
                valueRange = 1f..100f,
                colors = SliderDefaults.colors(
                    thumbColor = Oa.Amber,
                    activeTrackColor = Oa.Amber,
                    inactiveTrackColor = Oa.Surface2,
                ),
            )
        }

        Section("Renk", null) {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(s.color, hsv)
            HueBar(hue = hsv[0]) { vm.setHue(it) }
            Spacer(Modifier.height(14.dp))
            Presets.chunked(4).forEach { row ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    row.forEach { (name, argb) ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(argb))
                                .border(1.dp, Oa.Border, RoundedCornerShape(14.dp))
                                .semantics { contentDescription = name }
                                .clickable { vm.setColor(argb.toInt()) },
                        )
                    }
                }
            }
        }

        Section("Efekt", null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Effect.entries.forEach { e ->
                    val sel = e == s.effect
                    Text(
                        e.label,
                        color = if (sel) Oa.AmberInk else Oa.Text,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .clip(Pill)
                            .background(if (sel) Oa.Amber else Oa.Surface2)
                            .border(1.dp, if (sel) Oa.Amber else Oa.Border, Pill)
                            .clickable { vm.setEffect(e) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Efektleri telefon çalıştırır; uygulama açıkken devam eder. Daha fazlası sonraki sürümde.",
                color = Oa.Faint,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
    }
}

@Composable
private fun Section(title: String, value: String?, content: @Composable () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Text(title, color = Oa.Text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
            if (value != null) Text(value, color = Oa.Muted, fontSize = 14.sp)
        }
        content()
    }
}

@Composable
private fun HueBar(hue: Float, onHue: (Float) -> Unit) {
    val callback by rememberUpdatedState(onHue)
    var width by remember { mutableFloatStateOf(1f) }
    val rainbow = remember {
        Brush.horizontalGradient(
            (0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) },
        )
    }
    fun pick(x: Float) = callback((x / width).coerceIn(0f, 1f) * 359f)

    Box(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(Pill)
            .background(rainbow)
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) { detectTapGestures { pick(it.x) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> pick(change.position.x) } }
            .semantics { contentDescription = "Renk tonu seçici" },
    ) {
        Box(
            Modifier
                .offset {
                    val knob = 32.dp.roundToPx()
                    val x = (hue / 360f * width - knob / 2f).roundToInt().coerceIn(0, (width - knob).roundToInt().coerceAtLeast(0))
                    IntOffset(x, 4.dp.roundToPx())
                }
                .size(32.dp)
                .clip(Pill)
                .background(Color.hsv(hue.coerceIn(0f, 359f), 1f, 1f))
                .border(3.dp, Oa.Text, Pill),
        )
    }
}

/* ---------------- Bağlantı testi ---------------- */

@Composable
private fun TestScreen(s: LightState, vm: LightViewModel, onBack: () -> Unit) {
    val lines by LanLog.lines.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Spacer(Modifier.width(12.dp))
            Text("Bağlantı testi", color = Oa.Text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        }

        Card {
            Text("Işık: ${s.device?.sku ?: "yok"} · ${s.device?.ip ?: "-"}", color = Oa.Text, fontSize = 14.sp)
            Text(GoveeLan.networkInfo(), color = Oa.Muted, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "Butonlara sırayla bas, ışıkta bir şey değişti mi bak. Sonra kaydı kopyalayıp bana gönder.",
                color = Oa.Text2,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton("Durumu sor", Modifier.weight(1f)) { vm.testStatus() }
            SecondaryButton("Yeniden tara", Modifier.weight(1f)) { vm.scan() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton("Kapat", Modifier.weight(1f)) { vm.testTurn(false) }
            SecondaryButton("Aç", Modifier.weight(1f)) { vm.testTurn(true) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton("Kırmızı (A)", Modifier.weight(1f)) { vm.testColor(255, 0, 0, withKelvin = true) }
            SecondaryButton("Mavi (B)", Modifier.weight(1f)) { vm.testColor(0, 0, 255, withKelvin = false) }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Kayıt", color = Oa.Text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { LanLog.clear() }) { Text("Temizle", color = Oa.Muted) }
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(LanLog.all()))
                copied = true
            }) { Text(if (copied) "Kopyalandı" else "Kopyala", color = Oa.Amber) }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Oa.Bg2)
                .border(1.dp, Oa.Border, RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (lines.isEmpty()) Text("Henüz kayıt yok.", color = Oa.Faint, fontSize = 12.sp)
            lines.forEach {
                Text(it, color = Oa.Text2, fontSize = 12.sp, fontFamily = FontFamily.Monospace, lineHeight = 16.sp)
            }
        }
    }
}

@Composable
private fun WarningCard(text: String, onTest: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(Oa.Surface)
            .border(1.dp, Oa.Danger, CardShape)
            .clickable(onClick = onTest)
            .padding(16.dp),
    ) {
        Text(text, color = Oa.Danger, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text("Bağlantı testini aç", color = Oa.Text2, fontSize = 13.sp)
    }
}

/* ---------------- Ortak parçalar ---------------- */

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(Oa.Surface)
            .border(1.dp, Oa.Border, CardShape)
            .padding(16.dp),
    ) { content() }
}

@Composable
private fun Swatch(color: Color, glow: Boolean, size: Int) {
    val shape: Shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .size(size.dp)
            .shadow(if (glow) 16.dp else 0.dp, shape, ambientColor = color, spotColor = color)
            .clip(shape)
            .background(color),
    )
}

@Composable
private fun Chip(text: String) {
    Text(
        text,
        color = Oa.Text2,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(Pill)
            .background(Oa.Surface2)
            .border(1.dp, Oa.Border, Pill)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

@Composable
private fun OaSwitch(checked: Boolean, label: String, onChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        modifier = Modifier.semantics { contentDescription = label },
        colors = SwitchDefaults.colors(
            checkedThumbColor = Oa.AmberInk,
            checkedTrackColor = Oa.Amber,
            checkedBorderColor = Oa.Amber,
            uncheckedThumbColor = Oa.Muted,
            uncheckedTrackColor = Oa.Surface2,
            uncheckedBorderColor = Oa.Border2,
        ),
    )
}

@Composable
private fun PrimaryButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(48.dp)
            .clip(Pill)
            .background(Oa.Amber)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Oa.AmberInk, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
}

@Composable
private fun SecondaryButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(48.dp)
            .clip(Pill)
            .border(1.dp, Oa.Border2, Pill)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Oa.Text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
}

@Composable
private fun BackButton(onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(Pill)
            .background(Oa.Surface)
            .border(1.dp, Oa.Border, Pill)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Geri" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(18.dp)) {
            val w = size.width
            val h = size.height
            val stroke = 2.dp.toPx()
            drawLine(Oa.Text, Offset(w * 0.65f, h * 0.15f), Offset(w * 0.3f, h * 0.5f), stroke, StrokeCap.Round)
            drawLine(Oa.Text, Offset(w * 0.3f, h * 0.5f), Offset(w * 0.65f, h * 0.85f), stroke, StrokeCap.Round)
        }
    }
}

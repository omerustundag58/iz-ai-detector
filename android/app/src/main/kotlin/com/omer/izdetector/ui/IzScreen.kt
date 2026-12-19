package com.omer.izdetector.ui

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omer.izdetector.data.AnalyzeResponse
import com.omer.izdetector.data.ApiException
import com.omer.izdetector.data.DetectorApi
import com.omer.izdetector.data.Sentence
import com.omer.izdetector.ui.theme.Amber
import com.omer.izdetector.ui.theme.Coral
import com.omer.izdetector.ui.theme.Faint
import com.omer.izdetector.ui.theme.Ink
import com.omer.izdetector.ui.theme.InkDeep
import com.omer.izdetector.ui.theme.Lime
import com.omer.izdetector.ui.theme.Line
import com.omer.izdetector.ui.theme.Muted
import com.omer.izdetector.ui.theme.Panel
import com.omer.izdetector.ui.theme.PanelRaised
import com.omer.izdetector.ui.theme.Paper
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class Sample(val label: String, val file: String)

private val Samples = listOf(
    Sample("İnsan metni", "insan-tr.txt"),
    Sample("AI metni", "ai-tr.txt"),
    Sample("Karışık metin", "karisik-tr.txt"),
    Sample("Akademik metin", "akademik-tr.txt"),
    Sample("Human (EN)", "human-en.txt"),
    Sample("AI (EN)", "ai-en.txt"),
)

private val Whitespace = Regex("\\s+")

@Composable
fun IzScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("iz", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val scroll = rememberScrollState()
    val resultBringIntoView = remember { BringIntoViewRequester() }

    var apiBase by remember {
        mutableStateOf(prefs.getString("api_base", "http://10.0.2.2:3000") ?: "http://10.0.2.2:3000")
    }
    var text by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<AnalyzeResponse?>(null) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedSample by remember { mutableStateOf<String?>(null) }
    var showApiDialog by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    val words = remember(text) { countWords(text) }
    val stale = result != null && resultText != null && text.trim() != resultText

    fun analyze() {
        if (loading) return
        if (words < 40) {
            error = "Metin çok kısa: en az 40 kelime gerekli (şu an $words kelime)."
            return
        }
        if (words > 1500) {
            error = "Metin çok uzun: en fazla 1.500 kelime (şu an $words kelime)."
            return
        }

        val snapshot = text.trim()
        error = null
        result = null
        resultText = null
        copied = false
        loading = true
        scope.launch {
            try {
                val response = DetectorApi.analyze(apiBase, snapshot)
                result = response
                resultText = snapshot
            } catch (e: ApiException) {
                error = e.message ?: "Analiz başarısız."
            } catch (e: Exception) {
                error = "Beklenmeyen hata: ${e.message ?: "bilinmeyen"}"
            } finally {
                loading = false
            }
        }
    }

    fun clear() {
        if (loading) return
        text = ""
        result = null
        resultText = null
        error = null
        copied = false
        selectedSample = null
    }

    fun loadSample(sample: Sample) {
        if (loading) return
        val sampleText = readAsset(context, "samples/${sample.file}")
        if (sampleText == null) {
            error = "Örnek metin yüklenemedi."
            return
        }
        text = sampleText
        selectedSample = sample.file
        result = null
        resultText = null
        error = null
        copied = false
    }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }

    LaunchedEffect(result) {
        if (result != null) {
            delay(140)
            resultBringIntoView.bringIntoView()
        }
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 24.dp),
        ) {
            Header(
                model = result?.model,
                language = result?.language,
                onApiClick = { showApiDialog = true },
            )
            Spacer(Modifier.height(20.dp))

            SampleRow(
                selected = selectedSample,
                enabled = !loading,
                onSelect = { loadSample(it) },
            )
            Spacer(Modifier.height(14.dp))

            InputCard(
                text = text,
                words = words,
                loading = loading,
                onTextChange = {
                    text = it
                    selectedSample = null
                    if (error != null) error = null
                },
                onClear = { clear() },
                onAnalyze = { analyze() },
            )

            if (error != null) {
                Spacer(Modifier.height(10.dp))
                ErrorCard(error!!)
            }

            Spacer(Modifier.height(14.dp))

            when {
                loading -> LoadingCard()
                result != null -> {
                    ResultCard(
                        result = result!!,
                        stale = stale,
                        copied = copied,
                        onReanalyze = { analyze() },
                        onCopy = {
                            clipboard.setText(AnnotatedString(copyText(result!!)))
                            copied = true
                        },
                        modifier = Modifier.bringIntoViewRequester(resultBringIntoView),
                    )
                }
                error == null -> EmptyCard()
            }

            Spacer(Modifier.height(18.dp))
            Footer(apiBase)
        }
    }

    if (showApiDialog) {
        ApiDialog(
            initial = apiBase,
            onDismiss = { showApiDialog = false },
            onSave = { value ->
                val normalized = normalizeBaseUrl(value)
                apiBase = normalized
                prefs.edit().putString("api_base", normalized).apply()
                showApiDialog = false
            },
        )
    }
}

@Composable
private fun Header(model: String?, language: String?, onApiClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = "İz",
                color = Paper,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 34.sp,
                letterSpacing = (-1).sp,
                lineHeight = 38.sp,
            )
            Box(
                Modifier
                    .padding(top = 7.dp, start = 4.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Lime),
            )
        }
        Spacer(Modifier.weight(1f))
        Row(
            Modifier
                .clip(CircleShape)
                .border(1.dp, Line, CircleShape)
                .clickable(onClick = onApiClick)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(Lime))
            Text("API", color = Muted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
        }
    }
    Spacer(Modifier.height(3.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "AI METİN TRİYAJI",
            color = Faint,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            letterSpacing = 1.6.sp,
        )
        Spacer(Modifier.width(9.dp))
        Box(Modifier.size(3.dp).clip(CircleShape).background(Faint))
        Spacer(Modifier.width(9.dp))
        Text(
            badgeText(model, language),
            color = Muted,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            letterSpacing = 0.6.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SampleRow(selected: String?, enabled: Boolean, onSelect: (Sample) -> Unit) {
    Text(
        "ÖRNEKLER",
        color = Faint,
        fontFamily = FontFamily.Monospace,
        fontSize = 9.sp,
        letterSpacing = 1.4.sp,
    )
    Spacer(Modifier.height(8.dp))
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Samples.forEach { sample ->
            val active = selected == sample.file
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(if (active) Lime.copy(alpha = 0.10f) else Color.Transparent)
                    .border(1.dp, if (active) Lime.copy(alpha = 0.65f) else Line, CircleShape)
                    .clickable(enabled = enabled) { onSelect(sample) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(
                    sample.label,
                    color = if (active) Lime else Muted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                )
            }
        }
    }
}

@Composable
private fun InputCard(
    text: String,
    words: Int,
    loading: Boolean,
    onTextChange: (String) -> Unit,
    onClear: () -> Unit,
    onAnalyze: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val countColor = when {
        words > 1500 -> Coral
        words in 1..39 -> Amber
        else -> Faint
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Panel)
            .border(1.dp, Line, shape)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Metin",
                color = Paper,
                fontFamily = FontFamily.Serif,
                fontSize = 21.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                "$words kelime",
                color = countColor,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
            )
        }
        Spacer(Modifier.height(10.dp))

        val fieldShape = RoundedCornerShape(9.dp)
        BasicTextField(
            value = text,
            onValueChange = onTextChange,
            readOnly = loading,
            textStyle = TextStyle(color = Paper, fontSize = 15.sp, lineHeight = 23.sp),
            cursorBrush = SolidColor(Lime),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Default,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 185.dp, max = 290.dp)
                .onFocusChanged { focused = it.isFocused }
                .clip(fieldShape)
                .background(InkDeep)
                .border(1.dp, if (focused) Lime.copy(alpha = 0.55f) else Line, fieldShape)
                .padding(12.dp),
            decorationBox = { inner ->
                Box {
                    if (text.isEmpty()) {
                        Text(
                            "Metni buraya yapıştır…\n\n40–1.500 kelime",
                            color = Faint.copy(alpha = 0.9f),
                            fontSize = 15.sp,
                            lineHeight = 23.sp,
                        )
                    }
                    inner()
                }
            },
        )

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "40–1.500 kelime",
                color = Faint,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
            )
            Spacer(Modifier.weight(1f))
            GhostButton("Temizle", enabled = text.isNotEmpty() && !loading, onClick = onClear)
            Spacer(Modifier.width(8.dp))
            PrimaryButton(
                label = if (loading) "İnceleniyor…" else "Analiz Et",
                loading = loading,
                enabled = text.isNotBlank() && !loading,
                onClick = onAnalyze,
            )
        }
    }
}

@Composable
private fun GhostButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .clip(shape)
            .border(1.dp, if (enabled) Line else Line.copy(alpha = 0.45f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Text(
            label,
            color = if (enabled) Muted else Faint.copy(alpha = 0.5f),
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
        )
    }
}

@Composable
private fun PrimaryButton(label: String, loading: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val background = if (enabled) Lime else Lime.copy(alpha = 0.35f)
    Row(
        Modifier
            .clip(shape)
            .background(background)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                color = Ink,
                strokeWidth = 2.dp,
            )
        }
        Text(
            label,
            color = if (enabled) Ink else Ink.copy(alpha = 0.45f),
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun ErrorCard(message: String) {
    val shape = RoundedCornerShape(9.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Coral.copy(alpha = 0.08f))
            .border(1.dp, Coral.copy(alpha = 0.45f), shape)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Text(
            "!",
            color = Coral,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
        )
        Text(
            message,
            color = Paper,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun EmptyCard() {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Panel)
            .border(1.dp, Line, shape)
            .padding(18.dp),
    ) {
        Text("Hazır.", color = Paper, fontFamily = FontFamily.Serif, fontSize = 23.sp)
        Spacer(Modifier.height(4.dp))
        Text(
            "Metni yapıştır, bir örnek seç ya da kendi metnini dene. Cümle bazlı ısı haritası burada görünecek.",
            color = Muted,
            fontSize = 12.sp,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(86.dp).height(7.dp).clip(CircleShape).background(Lime.copy(alpha = 0.55f)))
            Spacer(Modifier.width(6.dp))
            Box(Modifier.width(40.dp).height(7.dp).clip(CircleShape).background(Amber.copy(alpha = 0.55f)))
            Spacer(Modifier.width(6.dp))
            Box(Modifier.width(62.dp).height(7.dp).clip(CircleShape).background(Coral.copy(alpha = 0.55f)))
        }
    }
}

@Composable
private fun LoadingCard() {
    val shape = RoundedCornerShape(12.dp)
    val transition = rememberInfiniteTransition(label = "scan")
    val pulse by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "pulse",
    )

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Panel)
            .border(1.dp, Lime.copy(alpha = 0.35f), shape),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(Lime.copy(alpha = pulse)),
        )
        Column(Modifier.padding(18.dp)) {
            Text(
                "Metin inceleniyor…",
                color = Paper,
                fontFamily = FontFamily.Serif,
                fontSize = 23.sp,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                "Paragraflar ayrılıyor · model puanlıyor",
                color = Muted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                letterSpacing = 0.4.sp,
            )
            Spacer(Modifier.height(18.dp))
            SkeletonLine(0.94f, pulse)
            Spacer(Modifier.height(9.dp))
            SkeletonLine(0.72f, pulse * 0.8f)
            Spacer(Modifier.height(9.dp))
            SkeletonLine(0.48f, pulse * 0.6f)
        }
    }
}

@Composable
private fun SkeletonLine(fraction: Float, alpha: Float) {
    Box(
        Modifier
            .fillMaxWidth(fraction)
            .height(8.dp)
            .clip(CircleShape)
            .background(Line.copy(alpha = 0.55f + alpha * 0.25f)),
    )
}

@Composable
private fun ResultCard(
    result: AnalyzeResponse,
    stale: Boolean,
    copied: Boolean,
    onReanalyze: () -> Unit,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bandColor = bandColor(result.band)
    val shape = RoundedCornerShape(12.dp)
    val animatedScore = remember(result) { Animatable(0f) }

    LaunchedEffect(result) {
        animatedScore.animateTo(
            targetValue = result.score.toFloat().coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 780),
        )
    }

    AnimatedVisibility(
        visible = true,
        enter = fadeIn(tween(280)) + slideInVertically(tween(280)) { it / 14 },
    ) {
        Column(
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Panel)
                .border(1.dp, bandColor.copy(alpha = 0.45f), shape)
                .padding(16.dp),
        ) {
            if (stale) {
                StaleNote(onReanalyze)
                Spacer(Modifier.height(13.dp))
            }

            Column(Modifier.alpha(if (stale) 0.55f else 1f)) {
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        BandPill(result.band, bandColor)
                        Spacer(Modifier.height(9.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                String.format(Locale.US, "%.2f", animatedScore.value),
                                color = bandColor,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 42.sp,
                                letterSpacing = (-1.5).sp,
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                "AI OLASILIĞI",
                                color = Faint,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 8.sp,
                                letterSpacing = 0.7.sp,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            summary(result.band),
                            color = Muted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Gauge(score = animatedScore.value, color = bandColor)
                }

                Spacer(Modifier.height(18.dp))
                SectionHeader("Cümle cümlesi", legend = true)
                Spacer(Modifier.height(10.dp))
                SentenceHeatmap(result.sentences)
            }

            Spacer(Modifier.height(20.dp))
            SectionHeader("Sinyaller")
            Spacer(Modifier.height(12.dp))
            Column(Modifier.alpha(if (stale) 0.55f else 1f)) {
                SignalRow(
                    label = "Cümle çeşitliliği",
                    tag = "burstiness",
                    value = result.signals.burstiness,
                    description = "Yüksek = insan gibi: cümle uzunlukları arasında kırık değişim.",
                    color = signalColor(result.signals.burstiness, humanDirection = true),
                )
                Spacer(Modifier.height(12.dp))
                SignalRow(
                    label = "Kalıp bitişleri",
                    tag = "suffix_monotony",
                    value = result.signals.suffixMonotony,
                    description = "Yüksek = AI gibi: -dır / -dir benzeri kalıplı bitişler.",
                    color = signalColor(result.signals.suffixMonotony, humanDirection = false),
                )
                Spacer(Modifier.height(12.dp))
                SignalRow(
                    label = "Geçiş kalıpları",
                    tag = "transition_density",
                    value = result.signals.transitionDensity,
                    description = "Yüksek = AI gibi: “ancak”, “bu nedenle” tekrarları.",
                    color = signalColor(result.signals.transitionDensity, humanDirection = false),
                )
            }

            Spacer(Modifier.height(18.dp))
            MetaRow(result, copied, onCopy)
            Spacer(Modifier.height(14.dp))
            Disclaimer(result.disclaimer)
        }
    }
}

@Composable
private fun BandPill(band: String, color: Color) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.55f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            bandLabel(band),
            color = color,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            letterSpacing = 1.2.sp,
        )
    }
}

@Composable
private fun Gauge(score: Float, color: Color) {
    Box(Modifier.size(106.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 7.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = Line,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawArc(
                color = color,
                startAngle = 135f,
                sweepAngle = 270f * score.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "${(score.coerceIn(0f, 1f) * 100).roundToInt()}",
                    color = Paper,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "%",
                    color = Muted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
            Text(
                "AI",
                color = Faint,
                fontFamily = FontFamily.Monospace,
                fontSize = 8.sp,
                letterSpacing = 1.sp,
            )
        }
    }
}

@Composable
private fun StaleNote(onReanalyze: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Amber.copy(alpha = 0.08f))
            .border(1.dp, Amber.copy(alpha = 0.32f), shape)
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Metin değişti · sonuç eski metne ait.",
            color = Amber,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onReanalyze) {
            Text(
                "Yeniden analiz et",
                color = Lime,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String, legend: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Paper, fontFamily = FontFamily.Serif, fontSize = 18.sp)
        if (legend) {
            Spacer(Modifier.weight(1f))
            LegendDot(Lime, "İNSAN")
            Spacer(Modifier.width(8.dp))
            LegendDot(Amber, "BELİRSİZ")
            Spacer(Modifier.width(8.dp))
            LegendDot(Coral, "AI")
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(color))
        Text(
            label,
            color = Faint,
            fontFamily = FontFamily.Monospace,
            fontSize = 7.5.sp,
        )
    }
}

@Composable
private fun SentenceHeatmap(sentences: List<Sentence>) {
    val annotated = remember(sentences) {
        buildAnnotatedString {
            var previousParagraph = -1
            sentences.forEachIndexed { index, sentence ->
                if (sentence.text.isBlank()) return@forEachIndexed
                if (previousParagraph >= 0) {
                    if (sentence.paragraph > previousParagraph) append("\n\n") else append(" ")
                }
                withStyle(
                    SpanStyle(
                        background = sentenceColor(sentence.score).copy(alpha = 0.23f),
                        color = Paper,
                    ),
                ) {
                    append(sentence.text.trim())
                }
                previousParagraph = sentence.paragraph
            }
        }
    }

    Text(
        annotated,
        fontSize = 13.5.sp,
        lineHeight = 24.sp,
        color = Paper,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SignalRow(
    label: String,
    tag: String,
    value: Double,
    description: String,
    color: Color,
) {
    val animated by animateFloatAsState(
        targetValue = value.toFloat().coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 650),
        label = "signal-$tag",
    )
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Paper, fontSize = 12.sp)
            Text(
                "  $tag",
                color = Faint,
                fontFamily = FontFamily.Monospace,
                fontSize = 8.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                String.format(Locale.US, "%.2f", animated),
                color = color,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(CircleShape)
                .background(Line.copy(alpha = 0.8f)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(animated)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(color),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(description, color = Faint, fontSize = 9.5.sp, lineHeight = 14.sp)
    }
}

@Composable
private fun MetaRow(result: AnalyzeResponse, copied: Boolean, onCopy: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MetaChip(modelShort(result.model))
            MetaChip(result.language.uppercase(Locale.US))
            MetaChip("${result.wordCount} kelime")
            MetaChip("${result.elapsedMs} ms")
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .clip(CircleShape)
                .border(1.dp, if (copied) Lime.copy(alpha = 0.55f) else Line, CircleShape)
                .clickable(onClick = onCopy)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                if (copied) "Kopyalandı" else "Kopyala",
                color = if (copied) Lime else Muted,
                fontFamily = FontFamily.Monospace,
                fontSize = 8.5.sp,
            )
        }
    }
}

@Composable
private fun MetaChip(text: String) {
    Box(
        Modifier
            .clip(CircleShape)
            .border(1.dp, Line, CircleShape)
            .padding(horizontal = 8.dp, vertical = 5.dp),
    ) {
        Text(text, color = Muted, fontFamily = FontFamily.Monospace, fontSize = 8.sp)
    }
}

@Composable
private fun Disclaimer(text: String) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Amber.copy(alpha = 0.06f))
            .border(1.dp, Amber.copy(alpha = 0.26f), shape)
            .padding(11.dp),
    ) {
        Text(
            text.ifBlank {
                "Bu sonuç kanıt değil, triyajdır. Kısa metinlerde, akademik yazıda ve yeniden yazılmış metinlerde yanılabilir; nihai kararı bir insan vermelidir."
            },
            color = Muted,
            fontSize = 10.sp,
            lineHeight = 15.sp,
        )
    }
}

@Composable
private fun Footer(apiBase: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "İz · yerel demo",
            color = Faint,
            fontFamily = FontFamily.Monospace,
            fontSize = 8.sp,
        )
        Spacer(Modifier.weight(1f))
        Text(
            apiBase.removePrefix("http://").removePrefix("https://"),
            color = Faint,
            fontFamily = FontFamily.Monospace,
            fontSize = 8.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Spacer(Modifier.height(4.dp))
    Text(
        "Sonuçlar triyaj niteliğindedir; nihai kararı insan verir.",
        color = Faint,
        fontFamily = FontFamily.Monospace,
        fontSize = 8.sp,
    )
}

@Composable
private fun ApiDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var draft by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PanelRaised,
        shape = RoundedCornerShape(14.dp),
        title = {
            Text(
                "ML servisi",
                color = Paper,
                fontFamily = FontFamily.Serif,
                fontSize = 22.sp,
            )
        },
        text = {
            Column {
                Text(
                    "Uygulama, analizi yerel Rust/Python servisine gönderir. Emülatörde varsayılan adres 10.0.2.2'dir.",
                    color = Muted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    label = { Text("API adresi") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Paper,
                        unfocusedTextColor = Paper,
                        cursorColor = Lime,
                        focusedBorderColor = Lime,
                        unfocusedBorderColor = Line,
                        focusedLabelColor = Lime,
                        unfocusedLabelColor = Muted,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(7.dp))
                Text(
                    "Fiziksel cihazda bilgisayarın LAN IP'sini kullanın.",
                    color = Faint,
                    fontSize = 10.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft) }) {
                Text("Kaydet", color = Lime, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Vazgeç", color = Muted, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        },
    )
}

private fun bandColor(band: String): Color = when (band) {
    "likely_human" -> Lime
    "likely_ai" -> Coral
    else -> Amber
}

private fun bandLabel(band: String): String = when (band) {
    "likely_human" -> "İNSAN OLASI"
    "likely_ai" -> "AI OLASI"
    else -> "BELİRSİZ"
}

private fun summary(band: String): String = when (band) {
    "likely_human" -> "Bu metin büyük olasılıkla insan tarafından yazılmış."
    "likely_ai" -> "Bu metin büyük olasılıkla AI tarafından üretilmiş."
    else -> "Sinyaller karışık. Metin insan veya AI tarafından yazılmış olabilir."
}

private fun sentenceColor(score: Double): Color = when {
    score < 0.40 -> Lime
    score <= 0.65 -> Amber
    else -> Coral
}

private fun signalColor(value: Double, humanDirection: Boolean): Color {
    val v = value.coerceIn(0.0, 1.0)
    return if (humanDirection) {
        when {
            v >= 0.65 -> Lime
            v >= 0.40 -> Amber
            else -> Coral
        }
    } else {
        when {
            v >= 0.65 -> Coral
            v >= 0.40 -> Amber
            else -> Lime
        }
    }
}

private fun badgeText(model: String?, language: String?): String {
    if (model.isNullOrBlank()) return "YEREL MODEL · BERTURK"
    val short = modelShort(model)
    return if (language.equals("en", ignoreCase = true)) "$short · EN" else short.uppercase(Locale.US)
}

private fun modelShort(model: String): String = when {
    model.contains("roberta", ignoreCase = true) -> "RoBERTa"
    model.contains("berturk", ignoreCase = true) -> "BERTurk v11"
    else -> model
}

private fun countWords(text: String): Int =
    if (text.isBlank()) 0 else text.trim().split(Whitespace).size

private fun copyText(result: AnalyzeResponse): String {
    val label = when (result.band) {
        "likely_human" -> "İnsan olası"
        "likely_ai" -> "AI olası"
        else -> "Belirsiz"
    }
    return buildString {
        appendLine("İz — AI metin analizi")
        appendLine("Skor: ${String.format(Locale.US, "%.2f", result.score)} ($label)")
        appendLine("Model: ${result.model} · ${result.language.uppercase(Locale.US)}")
        appendLine("Kelime: ${result.wordCount} · ${result.elapsedMs} ms")
        appendLine()
        appendLine(result.disclaimer)
    }.trim()
}

private fun readAsset(context: Context, path: String): String? = runCatching {
    context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
}.getOrNull()

private fun normalizeBaseUrl(value: String): String {
    val trimmed = value.trim().trimEnd('/')
    if (trimmed.isEmpty()) return "http://10.0.2.2:3000"
    return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed
    else "http://$trimmed"
}

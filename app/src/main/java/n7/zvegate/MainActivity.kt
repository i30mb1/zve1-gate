package n7.zvegate

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.viewModels
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Graphite and amber: a camera tool, used in the dark more often than not.
private object P {
    val bg = Color(0xFF0C0D0F)
    val surface = Color(0xFF15171A)
    val raised = Color(0xFF1D2024)
    val line = Color(0xFF2A2E34)
    val text = Color(0xFFEDEEF0)
    val muted = Color(0xFF8D939B)
    val faint = Color(0xFF5A6068)
    val amber = Color(0xFFFFB443)
    val onAmber = Color(0xFF1B1204)
    val green = Color(0xFF4CD38A)
    val red = Color(0xFFFF6A5C)
}

private val scheme = darkColorScheme(
    primary = P.amber, onPrimary = P.onAmber, background = P.bg, onBackground = P.text,
    surface = P.surface, onSurface = P.text, surfaceVariant = P.raised, onSurfaceVariant = P.muted,
    outline = P.line, error = P.red, surfaceContainerLow = P.surface, surfaceContainer = P.surface,
    surfaceContainerHigh = P.raised, surfaceContainerHighest = P.raised,
)

class MainActivity : ComponentActivity() {
    private val vm: GateViewModel by viewModels()

    // the attach broadcast can be missed (the system's "open with" dialog, the app in the background): look again on return
    override fun onResume() {
        super.onResume()
        vm.refreshDevices()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        vm.refreshDevices()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = scheme) {
                Surface(Modifier.fillMaxSize(), color = P.bg) { GateScreen(vm) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GateScreen(vm: GateViewModel) {
    val view = LocalView.current
    LaunchedEffect(vm.running) { view.keepScreenOn = vm.running != null }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var showLog by rememberSaveable { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (maxWidth >= 840.dp) {
            Row(Modifier.fillMaxSize().padding(28.dp), horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally)) {
                Column(Modifier.width(420.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Header(vm) { showLog = true }
                    CameraCard(vm.camera)
                    Spacer(Modifier.weight(1f))
                    Actions(vm) { confirm = true }
                }
                // fill = false: otherwise the weight fixes the width and widthIn has no say
                Panel(vm, Modifier.weight(1f, fill = false).widthIn(max = 640.dp).fillMaxHeight())
            }
        } else {
            Column(
                Modifier.align(Alignment.TopCenter).widthIn(max = 600.dp).fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp),  // widthIn before fill: the other way the cap is ignored
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Header(vm) { showLog = true }
                CameraCard(vm.camera)
                Panel(vm, Modifier.weight(1f).fillMaxWidth())
                Actions(vm) { confirm = true }
            }
        }
    }

    if (confirm) ConfirmDialog(vm.withSi, onDismiss = { confirm = false }, onGo = { confirm = false; vm.run(Task.Apply) })
    if (showLog) ModalBottomSheet(onDismissRequest = { showLog = false }, containerColor = P.surface) { LogSheet(vm) }
}

@Composable
private fun Header(vm: GateViewModel, onLog: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Open gate", fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = P.text)
            Text("ZV-E1 · прошивка 2.02 · 3840×2560", fontSize = 13.sp, color = P.muted)
        }
        TextButton(onClick = onLog, enabled = vm.log.isNotEmpty()) {
            Text("Журнал", color = if (vm.log.isNotEmpty()) P.muted else P.faint)
        }
    }
}

@Composable
private fun CameraCard(state: CameraState) {
    val (title, sub, color) = when (state) {
        CameraState.Drive -> Triple("Камера подключена", "Mass Storage — можно начинать", P.green)
        CameraState.Service -> Triple("Камера в сервисном режиме", "идёт сеанс или прошлый не закрылся", P.amber)
        CameraState.Mtp -> Triple("Камера в режиме MTP", "нужен MSC: отключи кабель, подключи и выбери MSC", P.amber)
        CameraState.AfterSession -> Triple("Сеанс закончен", "отключи кабель", P.green)
        CameraState.Other -> Triple("Камера Sony не в MSC", "отключи кабель, подключи и выбери на камере MSC", P.amber)
        CameraState.None -> Triple("Камера не подключена", "кабель USB-C, на камере выбрать MSC", P.faint)
    }
    val dot by animateColorAsState(color, tween(300), label = "dot")
    Row(
        Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(18.dp)).background(P.surface).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, color = P.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = P.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private enum class Phase { Idle, Running, Success, Failure }

private enum class Body { Plan, Connect, After }

@Composable
private fun Panel(vm: GateViewModel, modifier: Modifier) {
    val plan = vm.plan
    val phase = when {
        vm.running != null -> Phase.Running
        vm.ok == true -> Phase.Success
        vm.ok == false -> Phase.Failure
        else -> Phase.Idle
    }
    val task = vm.running ?: vm.lastTask
    val active = plan.indexOfFirst { vm.states[it.key] == StepState.Active }
    // nothing to start until the camera is on USB as a drive: the panel says how to get it there
    val connect = phase == Phase.Idle && !vm.cameraReady
    val title = when (phase) {
        Phase.Idle -> if (connect) "Как подключить камеру" else "Что сделаем"
        Phase.Running -> if (task == Task.Check) "Проверяю камеру…" else "Ставлю · шаг ${(if (active >= 0) active else vm.doneCount) + 1} из ${plan.size}"
        Phase.Success -> if (task == Task.Check) "Камера чистая — можно ставить" else "Open gate стоит"
        Phase.Failure -> "Не получилось"
    }
    val accent = when (phase) {
        Phase.Success -> P.green
        Phase.Failure -> P.red
        else -> P.amber
    }
    val progress by animateFloatAsState(
        when (phase) {
            Phase.Idle -> 0f
            Phase.Success -> 1f
            else -> vm.doneCount.toFloat() / plan.size
        },
        tween(400), label = "progress",
    )
    val accentAnim by animateColorAsState(accent, tween(300), label = "accent")

    Column(modifier.clip(RoundedCornerShape(22.dp)).background(P.surface)) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp)) {
            AnimatedContent(title, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) }, label = "title") {
                Text(it, color = P.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(P.raised)) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().clip(CircleShape).background(accentAnim))
            }
        }
        val body = when {
            phase == Phase.Success && task == Task.Apply -> Body.After
            connect -> Body.Connect
            else -> Body.Plan
        }
        Crossfade(body, Modifier.weight(1f), tween(250), label = "body") { b ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp)) {
                when (b) {
                    Body.After -> NumberedSteps(afterSteps(vm.withSi))
                    Body.Connect -> NumberedSteps(connectSteps)
                    Body.Plan -> plan.forEachIndexed { i, s -> StepRow(i + 1, s, vm.states[s.key] ?: StepState.Pending) }
                }
            }
        }
        // the reason line keeps its place: empty, it still holds the height, so nothing above moves
        val reason = if (phase == Phase.Failure) vm.reason else null
        Box(
            Modifier.fillMaxWidth().height(64.dp).padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Crossfade(reason, animationSpec = tween(250), label = "reason") { r ->
                if (r != null) {
                    Box(
                        Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(P.red.copy(alpha = 0.12f))
                            .border(BorderStroke(1.dp, P.red.copy(alpha = 0.35f)), RoundedCornerShape(14.dp)).padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) { Text(r, color = P.text, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                } else {
                    Text(
                        when (phase) {
                            Phase.Running -> "Не отключай кабель и не выключай камеру."
                            Phase.Success -> if (task == Task.Check) "Отключи и подключи кабель, потом ставь." else ""
                            else -> if (connect) "Пока камера не в MSC, кнопки ждут."
                            else "Первым шагом — проверка только на чтение: камера не чистая — ничего не пишется."
                        },
                        color = P.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StepRow(n: Int, step: Step, state: StepState) {
    val titleColor by animateColorAsState(if (state == StepState.Pending) P.muted else P.text, tween(250), label = "t")
    Row(Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        StepMark(n, state)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(step.title, color = titleColor, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(step.detail, color = P.faint, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun StepMark(n: Int, state: StepState) {
    val fill by animateColorAsState(
        when (state) {
            StepState.Done -> P.green
            StepState.Failed -> P.red
            else -> Color.Transparent
        }, tween(250), label = "fill",
    )
    val spin = rememberInfiniteTransition(label = "spin")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "a")
    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(28.dp)) {
            val w = 2.dp.toPx()
            when (state) {
                StepState.Pending -> drawCircle(P.line, style = Stroke(w))
                StepState.Active -> {
                    drawCircle(P.amber.copy(alpha = 0.18f), style = Stroke(w))
                    drawArc(P.amber, angle, 90f, false, style = Stroke(w, cap = StrokeCap.Round))
                }
                StepState.Done -> {
                    drawCircle(fill)
                    val s = size.minDimension
                    drawLine(P.bg, Offset(s * 0.30f, s * 0.52f), Offset(s * 0.44f, s * 0.66f), w * 1.2f, StrokeCap.Round)
                    drawLine(P.bg, Offset(s * 0.44f, s * 0.66f), Offset(s * 0.71f, s * 0.37f), w * 1.2f, StrokeCap.Round)
                }
                StepState.Failed -> {
                    drawCircle(fill)
                    val s = size.minDimension
                    drawLine(P.bg, Offset(s * 0.35f, s * 0.35f), Offset(s * 0.65f, s * 0.65f), w * 1.2f, StrokeCap.Round)
                    drawLine(P.bg, Offset(s * 0.65f, s * 0.35f), Offset(s * 0.35f, s * 0.65f), w * 1.2f, StrokeCap.Round)
                }
            }
        }
        if (state == StepState.Pending || state == StepState.Active) {
            Text("$n", color = if (state == StepState.Active) P.amber else P.faint, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

private val connectSteps = listOf(
    "Питание по USB — Выкл." to "меню → USB; иначе тянет заряд телефона",
    "Камера включена, в режиме фото" to "в видео не заходить",
    "Подключи кабель USB-C" to "к телефону напрямую или через OTG",
    "На экране камеры выбери MSC" to "Mass Storage — не MTP и не съёмку с ДУ",
    "Камера ничего не спросила?" to "меню → USB → Режим USB-соединения: MSC",
)

private fun afterSteps(si: Boolean) = listOf(
        "Переключи камеру в видео" to "не отключая кабель, потом отключи",
        (if (si) "XAVC S-I 4K или HS/S 4K" else "XAVC HS 4K или S 4K") to "только 23.98p — 50/60p роняют камеру",
        "Фиолетовая картинка?" to "короткая запись и стоп — проходит",
        "Между дублями — сон" to "фото → сон → видео; выключатель ломает мод",
        "Снять мод" to "аккумулятор на 10 с",
    )

@Composable
private fun NumberedSteps(items: List<Pair<String, String>>) {
    items.forEachIndexed { i, (t, d) ->
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(P.amber.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Text("${i + 1}", color = P.amber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(t, color = P.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(d, color = P.faint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Actions(vm: GateViewModel, onApply: () -> Unit) {
    val idle = vm.running == null
    // after a check the camera stays in service mode: the kit needs it fresh, as a drive again
    val replug = vm.camera == CameraState.AfterSession || (vm.camera == CameraState.Service && vm.lastTask == Task.Check && vm.ok == true)
    val canStart = idle && vm.cameraReady && !replug
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(16.dp)).background(P.surface)
                .toggleable(vm.withSi, enabled = idle, role = Role.Switch) { vm.setSi(it) }.padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("XAVC S-I 4K тоже в 3:2", color = P.text, fontSize = 15.sp)
                Text("проверено на ZV-E1 NTSC 24p", color = P.faint, fontSize = 12.sp)
            }
            Switch(
                checked = vm.withSi, onCheckedChange = null, enabled = idle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = P.onAmber, checkedTrackColor = P.amber,
                    uncheckedThumbColor = P.muted, uncheckedTrackColor = P.raised, uncheckedBorderColor = P.line,
                ),
            )
        }
        val label = when {
            vm.running == Task.Apply -> "Ставлю…"
            vm.running == Task.Check -> "Проверяю…"
            vm.camera == CameraState.None -> "Подключи камеру"
            replug -> "Отключи и подключи кабель"
            !vm.cameraReady -> "Выбери на камере MSC"
            vm.lastTask == Task.Apply && vm.ok == true -> "Поставить ещё раз"
            vm.lastTask == Task.Apply && vm.ok == false -> "Повторить"
            else -> "Поставить open gate"
        }
        Button(
            onClick = onApply, enabled = canStart, shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = P.amber, contentColor = P.onAmber,
                // running: amber, it is busy; waiting for the camera: grey, nothing to press yet
                disabledContainerColor = if (idle) P.raised else P.amber.copy(alpha = 0.22f),
                disabledContentColor = if (idle) P.muted else P.amber,
            ),
            modifier = Modifier.fillMaxWidth().height(60.dp),
        ) { Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
        TextButton(onClick = { vm.run(Task.Check) }, enabled = canStart, modifier = Modifier.fillMaxWidth().height(44.dp)) {
            Text("Только проверить камеру", color = if (canStart) P.muted else P.faint, fontSize = 14.sp)
        }
    }
}

@Composable
private fun LogSheet(vm: GateViewModel) {
    val context = LocalContext.current
    val state = rememberLazyListState()
    LaunchedEffect(vm.log.size) { if (vm.log.isNotEmpty()) state.scrollToItem(vm.log.size - 1) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Журнал", color = P.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("zv-e1 gate log", vm.log.joinToString("\n")))
            }) { Text("Скопировать", color = P.amber) }
        }
        SelectionContainer(Modifier.fillMaxWidth().height(480.dp).clip(RoundedCornerShape(14.dp)).background(P.bg).padding(10.dp)) {
            LazyColumn(state = state) {
                items(vm.log) { Text(it, color = P.muted, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp) }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(withSi: Boolean, onDismiss: () -> Unit, onGo: () -> Unit) {
    val items = listOf(
        "Прошивка 2.02",
        "Аккумулятор вынимали на 10 с",
        "Камера в фото, в видео не заходила",
        "На камере выбрано MSC, батарея заряжена",
    )
    var checked by rememberSaveable { mutableStateOf(List(items.size) { false }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = P.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Перед записью", color = P.text, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text(
                    "Мод пишется в оперативную память камеры" + (if (withSi) ", вместе с S-I" else "") + ". Прошивку и настройки не трогает.",
                    color = P.muted, fontSize = 13.sp, lineHeight = 18.sp,
                )
                Spacer(Modifier.height(10.dp))
                items.forEachIndexed { i, s ->
                    Row(
                        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
                            .toggleable(checked[i], role = Role.Checkbox) { v -> checked = checked.toMutableList().also { it[i] = v } },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked[i], onCheckedChange = null,
                            colors = CheckboxDefaults.colors(checkedColor = P.amber, checkmarkColor = P.onAmber, uncheckedColor = P.faint),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(s, color = P.text, fontSize = 15.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onGo, enabled = checked.all { it }, shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = P.amber, contentColor = P.onAmber,
                    disabledContainerColor = P.raised, disabledContentColor = P.faint),
            ) { Text("Поставить", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = P.muted) } },
    )
}

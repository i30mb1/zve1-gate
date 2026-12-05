package n7.zvegate

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { GateScreen() }
            }
        }
    }
}

@Composable
fun GateScreen(vm: GateViewModel = viewModel()) {
    val view = LocalView.current
    LaunchedEffect(vm.running) { view.keepScreenOn = vm.running != null }
    var confirm by rememberSaveable { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val wide = maxWidth >= 840.dp
        if (wide) {
            Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.widthIn(max = 520.dp).weight(1f)) { Controls(vm) { confirm = true } }
                LogPane(vm, Modifier.weight(1f).fillMaxSize())
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(16.dp).widthIn(max = 640.dp).align(Alignment.TopCenter),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Controls(vm) { confirm = true }
                LogPane(vm, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }

    if (confirm) ConfirmDialog(
        withSi = vm.withSi,
        onDismiss = { confirm = false },
        onGo = { confirm = false; vm.run(Task.Apply) },
    )
}

@Composable
private fun Controls(vm: GateViewModel, onApply: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("ZV-E1 open gate", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(
            "Прошивка 2.02 · 3840×2560 в 24p · набор ${Kit.version(context)}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Камера", style = MaterialTheme.typography.labelLarge)
                if (vm.devices.isEmpty()) Text("Не подключена. Подключи по USB-C, режим USB — Mass Storage.")
                else vm.devices.forEach { Text(it) }
            }
        }

        Row(
            Modifier.fillMaxWidth().toggleable(vm.withSi, enabled = vm.running == null, role = Role.Switch) { vm.setSi(it) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("XAVC S-I 4K тоже в 3:2")
                Text("шаг I19, проверен на ZV-E1 NTSC 24p", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = vm.withSi, onCheckedChange = null, enabled = vm.running == null)
        }

        Button(onClick = onApply, enabled = vm.running == null, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            if (vm.running == Task.Apply) Busy() else Text(if (vm.withSi) "Поставить open gate (S-I)" else "Поставить open gate", fontSize = 17.sp)
        }
        OutlinedButton(onClick = { vm.run(Task.Check) }, enabled = vm.running == null, modifier = Modifier.fillMaxWidth()) {
            if (vm.running == Task.Check) Busy() else Text("Проверить камеру (только чтение)")
        }

        vm.outcome?.let { text ->
            val ok = vm.outcomeOk
            Card(colors = CardDefaults.cardColors(
                containerColor = if (ok) Color(0xFF1B5E20).copy(alpha = 0.18f) else MaterialTheme.colorScheme.errorContainer,
            )) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                    when {
                        ok && vm.lastTask == Task.Apply -> Hint(
                            "1. Не отключая кабель — переключи камеру в ВИДЕО, потом отключи.",
                            "2. Формат: ${if (vm.withSi) "XAVC S-I 4K или XAVC HS/S 4K" else "XAVC HS/S 4K"}, только 23.98p (50/60p роняют камеру).",
                            "3. Фиолетовая картинка — короткая запись лечит.",
                            "4. Между дублями: фото → сон. Выключатель мод ломает наполовину.",
                            "5. Снять мод: аккумулятор на 10 с.",
                        )
                        !ok && vm.running == null -> Hint(
                            "Вынь аккумулятор на 10 с, включи в ФОТО (в видео не заходи), USB Mass Storage, и снова.",
                            "Камера зависла или перезагрузилась — аккумулятор пока не вынимай, скопируй журнал.",
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(vararg lines: String) {
    lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun Busy() {
    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
}

@Composable
private fun LogPane(vm: GateViewModel, modifier: Modifier) {
    val context = LocalContext.current
    val state = rememberLazyListState()
    LaunchedEffect(vm.log.size) { if (vm.log.isNotEmpty()) state.scrollToItem(vm.log.size - 1) }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Журнал", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("zv-e1 gate log", vm.log.joinToString("\n")))
            }, enabled = vm.log.isNotEmpty()) { Text("Скопировать") }
        }
        SelectionContainer(
            Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                .padding(8.dp),
        ) {
            LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
                items(vm.log) { line ->
                    Text(line, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(withSi: Boolean, onDismiss: () -> Unit, onGo: () -> Unit) {
    val items = listOf(
        "Прошивка камеры — 2.02 (Меню → Настройка → Версия)",
        "Аккумулятор вынимали на 10 с, камера включена в ФОТО и в видео не заходила",
        "USB: Mass Storage, кабель подключён, аккумулятор заряжен",
    )
    var checked by rememberSaveable { mutableStateOf(listOf(false, false, false)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Записать в память камеры?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Только оперативная память: прошивку и настройки не трогает, аккумулятор на 10 с всё снимает." +
                        if (withSi) " С шагом S-I." else "",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(4.dp))
                items.forEachIndexed { i, s ->
                    Row(
                        Modifier.fillMaxWidth().toggleable(checked[i], role = Role.Checkbox) {
                            checked = checked.toMutableList().also { l -> l[i] = it }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked[i], onCheckedChange = null)
                        Spacer(Modifier.width(8.dp))
                        Text(s, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onGo, enabled = checked.all { it }) { Text("Поставить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

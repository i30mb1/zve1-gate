package n7.zvegate

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipInputStream

/** The kit from assets/kit.zip, unpacked to files/kit/windows/tools (its camera_private folder sits next to it and is kept). */
object Kit {
    fun install(context: Context): File {
        val root = File(context.filesDir, "kit/windows")
        val tools = File(root, "tools")
        val want = context.assets.open("kit.sha256").bufferedReader().readText().trim()
        val stamp = File(root, "installed.sha256")
        if (tools.isDirectory && stamp.isFile && stamp.readText().trim() == want) return tools
        tools.deleteRecursively()
        root.mkdirs()
        ZipInputStream(context.assets.open("kit.zip").buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val f = File(root, e.name)
                require(f.canonicalPath.startsWith(root.canonicalPath + File.separator)) { "bad entry ${e.name}" }
                if (e.isDirectory) f.mkdirs() else {
                    f.parentFile?.mkdirs()
                    f.outputStream().use { zip.copyTo(it) }
                }
            }
        }
        stamp.writeText(want)
        return tools
    }

    fun version(context: Context) = context.assets.open("kit.sha256").bufferedReader().readText().trim().take(8)
}

class LineSink(private val onLine: (String) -> Unit) {
    fun line(s: String) = onLine(s)
}

enum class Task {
    Check, Apply,
    /** The kit's dump_info: logs and tables after a crash, read only (experimental build). */
    Dump;

    val readOnly: Boolean get() = this != Apply
}

enum class StepState { Pending, Active, Done, Failed }

class Step(val key: String, val title: String, val detail: String)

/** The steps the screen shows, in the order the kit runs them. */
object Plans {
    fun apply(si: Boolean, full: Boolean = false) = if (full) full4224() else listOfNotNull(
        Step("check", "Проверка памяти", "только чтение: камера чистая, 2.02"),
        Step("L13", "Буфер кадра", "место под полный кадр матрицы"),
        Step("L5", "Матрица во всю высоту", "чтение кадра 3:2"),
        Step("L16", "Размер кадра", "3840×2560 на выходе"),
        Step("M19", "Заголовки файла", "редакторы видят 3:2 сразу"),
        if (si) Step("I19", "XAVC S-I 4K", "All-Intra тоже в 3:2") else null,
        Step("S16", "Экран 3:2", "кадр на весь экран камеры"),
        Step("C19", "Кнопка C2", "превью 3:2 → 2:1 → 2.25:1 → 2.4:1"),
    )

    /** The kit's apply4224 --si: the sensor pixel for pixel into a 4224 x 2816 XAVC S-I file (W19 from upstream issue #60).
     *  Only S-I: the 4224 state in HS / S has not run on an NTSC camera. */
    private fun full4224() = listOf(
        Step("check", "Проверка памяти", "только чтение: камера чистая, 2.02"),
        Step("L13", "Буфер кадра", "место под полный кадр матрицы"),
        Step("N16", "Плоскости вывода", "место под кадр 4224×2816"),
        Step("H5", "Чистые строки", "2816 строк без ужатия"),
        Step("K16", "Размер кадра", "4224×2816 на выходе"),
        Step("K19", "Кодек 4224", "оба ядра кодека и заголовки файла"),
        Step("W19", "XAVC S-I 4K в 4224", "4:2:2 10 бит, ~330 Мбит/с"),
        Step("S16", "Экран 3:2", "кадр на весь экран камеры"),
        Step("C19", "Кнопка C2", "превью 3:2 → 2:1 → 2.25:1 → 2.4:1"),
    )

    val check = listOf(
        Step("found", "Камера найдена", "режим Mass Storage"),
        Step("service", "Сервисный режим", "камера переключается сама"),
        Step("login", "Вход", "прошивка 2.02 подтверждена"),
        Step("read", "Чтение памяти", "ничего не записывается"),
    )
}

class GateViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    val log = mutableStateListOf<String>().apply { addAll(saved.get<ArrayList<String>>("log").orEmpty()) }
    var running by mutableStateOf<Task?>(null); private set
    var lastTask by mutableStateOf(saved.get<String>("lastTask")?.let { Task.valueOf(it) }); private set
    var ok by mutableStateOf(saved.get<Boolean>("ok")); private set          // null: nothing finished yet
    var reason by mutableStateOf(saved.get<String>("reason")); private set
    var camera by mutableStateOf(CameraState.None); private set
    /** Mass Storage or service mode: the kit can start. */
    val cameraReady: Boolean get() = camera == CameraState.Drive || camera == CameraState.Service
    var withSi by mutableStateOf(saved.get<Boolean>("withSi") ?: true); private set
    /** The 4224 x 2816 S-I state (the default); off: the 3840 x 2560 state, S-I optional. */
    var full4224 by mutableStateOf(saved.get<Boolean>("full4224") ?: true); private set
    val states = mutableStateMapOf<String, StepState>().apply {
        saved.get<HashMap<String, String>>("states")?.forEach { (k, v) -> put(k, StepState.valueOf(v)) }
    }

    /** The steps on screen: the running or last task's, else the apply plan. */
    val plan: List<Step> get() = if ((running ?: lastTask)?.readOnly == true) Plans.check else Plans.apply(withSi, full4224)
    val doneCount: Int get() = plan.count { states[it.key] == StepState.Done }

    fun setSi(v: Boolean) {
        if (running != null) return
        withSi = v; saved["withSi"] = v
        if (lastTask == Task.Apply && ok == null) states.clear()
    }

    fun chooseFull4224(v: Boolean) {
        if (running != null) return
        full4224 = v; saved["full4224"] = v
        if (lastTask == Task.Apply && ok == null) states.clear()
    }


    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = refreshDevices()
    }

    init {
        UsbBridge.init(app)
        ContextCompat.registerReceiver(
            app, usbReceiver,
            IntentFilter().apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
        refreshDevices()
    }

    override fun onCleared() {
        getApplication<Application>().unregisterReceiver(usbReceiver)
    }

    fun refreshDevices() {
        camera = UsbBridge.camera()
    }

    fun reset() {
        if (running != null) return
        lastTask = null; ok = null; reason = null; states.clear(); log.clear()
        persist()
    }

    private fun persist() {
        saved["lastTask"] = lastTask?.name
        saved["ok"] = ok
        saved["reason"] = reason
        saved["states"] = HashMap(states.mapValues { it.value.name })
        saved["log"] = ArrayList(log.takeLast(400))
    }

    fun run(task: Task) {
        if (running != null) return
        refreshDevices()
        lastTask = task
        states.clear(); log.clear()
        if (!UsbBridge.cameraReady()) {
            ok = false
            reason = "Камера не видна. Включи её, подключи кабель и выбери на камере MSC."
            persist()
            return
        }
        ok = null; reason = null
        running = task
        val keys = plan.map { it.key }
        viewModelScope.launch {
            val code = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                try {
                    if (!Python.isStarted()) Python.start(AndroidPlatform(app))
                    val tools = Kit.install(app)
                    val (what, args, answers) = when (task) {
                        Task.Check -> Triple("check", emptyList(), "")
                        Task.Dump -> Triple("dump", emptyList(), "")
                        Task.Apply -> Triple("apply", (if (full4224) listOf("apply4224", "--si") else listOf("apply") + if (withSi) listOf("--si") else emptyList()), "2.02\nYES\n")
                    }
                    val sink = LineSink { line -> viewModelScope.launch(Dispatchers.Main) { onLine(task, keys, line) } }
                    Python.getInstance().getModule("gate_runner")
                        .callAttr("run", tools.absolutePath, what, args.toTypedArray(), answers, sink).toInt()
                } catch (t: Throwable) {
                    withContext(Dispatchers.Main) { log += "Ошибка приложения: $t" }
                    3
                } finally {
                    UsbBridge.closeAll()
                }
            }
            val text = log.joinToString("\n")
            val success = code == 0 && when (task) {
                Task.Check -> "VERDICT READY" in text
                Task.Dump -> true
                Task.Apply -> Regex("All \\d+ steps passed").containsMatchIn(text)
            }
            if (success) keys.forEach { states[it] = StepState.Done }
            else keys.firstOrNull { states[it] == StepState.Active }?.let { states[it] = StepState.Failed }
                ?: keys.firstOrNull { states[it] != StepState.Done }?.let { states[it] = StepState.Failed }
            ok = success
            reason = if (success) null else explain(text)
            running = null
            persist()
            refreshDevices()
        }
    }

    private val beginRe = Regex("^Step (\\d+) of \\d+: (\\w+), ")
    private val endRe = Regex("^Step (\\d+) of \\d+: (.+)$")

    private fun onLine(task: Task, keys: List<String>, line: String) {
        log += line
        fun mark(key: String, s: StepState) {
            if (key in keys) states[key] = s
        }
        when (task) {
            Task.Apply -> {
                beginRe.find(line)?.let { m -> mark(m.groupValues[2], StepState.Active); return }
                endRe.find(line)?.let { m ->
                    val key = keys.getOrNull(m.groupValues[1].toInt() - 1) ?: return
                    val r = m.groupValues[2]
                    mark(key, if (r.startsWith("DONE") || r.startsWith("NOTHING TO DO") || r.startsWith("VERDICT READY")) StepState.Done else StepState.Failed)
                }
            }
            Task.Check, Task.Dump -> when {
                "is a camera in mass storage mode" in line -> { mark("found", StepState.Done); mark("service", StepState.Active) }
                "Found a camera in service mode" in line -> {
                    mark("found", StepState.Done); mark("service", StepState.Done); mark("login", StepState.Active)
                }
                line.startsWith("Known-answer read") -> { mark("login", StepState.Done); mark("read", StepState.Active) }
            }
        }
        if (task.readOnly && states.isEmpty()) mark("found", StepState.Active)
    }

    /** The kit's stop, in a sentence a person can act on. */
    private fun explain(text: String): String = when {
        "a result file is already on the RAM disk" in text ->
            "В памяти камеры остался прошлый сеанс. Вынь аккумулятор на 10 с, включи в фото и повтори."
        "VERDICT NOT READY" in text ->
            "Камера не в заводском состоянии: мод уже стоит или стоит наполовину. Вынь аккумулятор на 10 с, включи в фото."
        Regex("L13\\)?:? NOTHING WRITTEN").containsMatchIn(text) ->
            "Камера уже была в режиме видео. Вынь аккумулятор на 10 с, включи в фото и в видео не заходи."
        Regex("H5\\)?:? NOTHING WRITTEN").containsMatchIn(text) ->
            "Шаг 4224 не узнал память камеры и ничего не записал. Камера в PAL? Этот режим — для NTSC 24p. Вынь аккумулятор на 10 с."
        "did not come back as a service device" in text ->
            "Камера не вернулась в сервисном режиме. Подтверди запрос Android «Всегда» и повтори, кабель не отключай."
        "libusb sees 0" in text ->
            "Камера пропала с USB. Проверь кабель и режим Mass Storage."
        "Not 2.02" in text || "does not match the 2.02" in text ->
            "Прошивка не 2.02 — этот мод только для 2.02."
        else -> "Остановилось. Открой журнал и скопируй его — разберёмся."
    }
}

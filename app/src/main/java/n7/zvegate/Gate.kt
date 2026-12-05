package n7.zvegate

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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

enum class Task { Check, Apply }

class GateViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    val log = mutableStateListOf<String>().apply { addAll(saved.get<ArrayList<String>>("log").orEmpty()) }
    var running by mutableStateOf<Task?>(null); private set
    var outcome by mutableStateOf(saved.get<String>("outcome")); private set
    var outcomeOk by mutableStateOf(saved.get<Boolean>("outcomeOk") ?: false); private set
    var lastTask by mutableStateOf(saved.get<String>("lastTask")?.let { Task.valueOf(it) }); private set
    var devices by mutableStateOf(emptyList<String>()); private set
    var withSi by mutableStateOf(saved.get<Boolean>("withSi") ?: true)
        private set

    fun setSi(v: Boolean) { withSi = v; saved["withSi"] = v }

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
        devices = UsbBridge.describe()
    }

    fun run(task: Task) {
        if (running != null) return
        refreshDevices()
        if (!UsbBridge.cameraReady()) {
            outcomeOk = false
            outcome = "Камера не видна в режиме Mass Storage. Включи её, USB-соединение — Mass Storage, подключи кабель."
            return
        }
        running = task
        lastTask = task; saved["lastTask"] = task.name
        outcome = null; saved["outcome"] = null
        log.clear()
        viewModelScope.launch {
            val code = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                try {
                    if (!Python.isStarted()) Python.start(AndroidPlatform(app))
                    val tools = Kit.install(app)
                    val (what, args, answers) = when (task) {
                        Task.Check -> Triple("check", emptyList(), "")
                        Task.Apply -> Triple("apply", listOf("apply") + if (withSi) listOf("--si") else emptyList(), "2.02\nYES\n")
                    }
                    val sink = LineSink { line -> viewModelScope.launch(Dispatchers.Main) { log += line } }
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
            val ok = code == 0 && when (task) {
                Task.Check -> "VERDICT READY" in text
                Task.Apply -> Regex("All \\d+ steps passed").containsMatchIn(text)
            }
            outcomeOk = ok
            outcome = summarize(task, ok, text)
            saved["outcome"] = outcome; saved["outcomeOk"] = ok
            saved["log"] = ArrayList(log.takeLast(400))
            running = null
            refreshDevices()
        }
    }

    private fun summarize(task: Task, ok: Boolean, text: String): String {
        val verdict = Regex("VERDICT [A-Z ]+(\\([^)]*\\))?").findAll(text).lastOrNull()?.value
        val steps = Regex("^Step \\d+ \\((\\w+)\\): (.+)$", RegexOption.MULTILINE).findAll(text)
            .joinToString(" · ") { "${it.groupValues[1]} ${it.groupValues[2].trimEnd('.')}" }
        val stop = Regex("^(STOPPED.*|Stage \\w+: stopped.*)$", RegexOption.MULTILINE).find(text)?.value
        return buildString {
            append(
                when {
                    task == Task.Check && ok -> "Камера чистая, можно ставить."
                    task == Task.Check -> "Проверка: не готово."
                    ok -> "Open gate стоит."
                    else -> "Не поставилось."
                },
            )
            verdict?.let { append("\n").append(it) }
            if (steps.isNotEmpty()) append("\n").append(steps)
            if (!ok) stop?.let { append("\n").append(it) }
        }
    }
}

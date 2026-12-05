package n7.zvegate

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * What the Python stand-in for pyusb (src/main/python/usb) calls. Static, so Python reaches it with jclass().
 * Only Sony devices (vendor 0x054C) are listed; a Sony device the app may not open yet gets the system's permission
 * dialog, and listDevices() waits for the answer, so the kit's own wait for the camera's service mode covers it.
 */
object UsbBridge {
    const val SONY_VID = 0x054C
    private const val ACTION_PERMISSION = "n7.zvegate.USB_PERMISSION"
    private const val CHUNK = 16 * 1024 // a phone's USB stack is happier with 16 KB writes, as a PC sends them

    class EpInfo(@JvmField val address: Int, @JvmField val attributes: Int, @JvmField val maxPacket: Int)
    class IfInfo(
        @JvmField val number: Int, @JvmField val alt: Int, @JvmField val cls: Int, @JvmField val sub: Int,
        @JvmField val proto: Int, @JvmField val endpoints: Array<EpInfo>,
    )
    class DeviceInfo(
        @JvmField val name: String, @JvmField val vid: Int, @JvmField val pid: Int, @JvmField val address: Int,
        @JvmField val interfaces: Array<IfInfo>,
    )

    private lateinit var app: Context
    private val manager by lazy { app.getSystemService(UsbManager::class.java) }

    private class Open(val conn: UsbDeviceConnection, val device: android.hardware.usb.UsbDevice) {
        val claimed = HashMap<Int, UsbInterface>()
    }

    private val handles = HashMap<Int, Open>()
    private var nextHandle = 1
    private val denied = HashSet<String>()

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Sony devices present now, as the kit sees them; "ZV-E1 (Mass Storage)" etc. for the screen. */
    fun describe(): List<String> = manager.deviceList.values.filter { it.vendorId == SONY_VID }.map {
        val mode = when (it.productId) {
            0x0E72 -> "Mass Storage"
            0x0E73 -> "MTP — для мода нужен Mass Storage"
            0x0336 -> "сервисный режим"
            0x096F -> "после сеанса (HID)"
            else -> "%04x".format(it.productId)
        }
        "${it.productName ?: "Sony"} · $mode" + if (manager.hasPermission(it)) "" else " · нет разрешения"
    }

    /** A Sony device in Mass Storage or service mode is attached (the kit can start). */
    fun cameraReady(): Boolean = manager.deviceList.values.any { it.vendorId == SONY_VID && it.productId in setOf(0x0E72, 0x0336) }

    @JvmStatic
    fun listDevices(): Array<DeviceInfo> {
        val out = ArrayList<DeviceInfo>()
        for (d in manager.deviceList.values) {
            if (d.vendorId != SONY_VID) continue
            if (!manager.hasPermission(d) && !askPermission(d)) continue
            val ifs = (0 until d.interfaceCount).map { i ->
                val f = d.getInterface(i)
                IfInfo(
                    f.id, f.alternateSetting, f.interfaceClass, f.interfaceSubclass, f.interfaceProtocol,
                    Array(f.endpointCount) { e -> f.getEndpoint(e).let { EpInfo(it.address, it.attributes, it.maxPacketSize) } },
                )
            }
            out += DeviceInfo(d.deviceName, d.vendorId, d.productId, d.deviceId and 0x7f, ifs.toTypedArray())
        }
        return out.toTypedArray()
    }

    private fun askPermission(d: android.hardware.usb.UsbDevice): Boolean {
        val key = "${d.deviceName}:${d.productId}"
        if (key in denied) return false
        val latch = CountDownLatch(1)
        var granted = false
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                granted = i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                latch.countDown()
            }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(ACTION_PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            val intent = Intent(ACTION_PERMISSION).setPackage(app.packageName)
            val pi = PendingIntent.getBroadcast(app, d.productId, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            manager.requestPermission(d, pi)
            latch.await(90, TimeUnit.SECONDS)
        } finally {
            app.unregisterReceiver(receiver)
        }
        if (!granted) denied += key
        return granted
    }

    @JvmStatic
    @Synchronized
    fun open(name: String): Int {
        handles.entries.firstOrNull { it.value.device.deviceName == name }?.let { return it.key }
        val d = manager.deviceList[name] ?: return -1
        if (!manager.hasPermission(d)) return -1
        val conn = manager.openDevice(d) ?: return -1
        val h = nextHandle++
        handles[h] = Open(conn, d)
        return h
    }

    @JvmStatic
    @Synchronized
    fun claim(h: Int, number: Int): Boolean {
        val o = handles[h] ?: return false
        if (number in o.claimed) return true
        val f = (0 until o.device.interfaceCount).map { o.device.getInterface(it) }.firstOrNull { it.id == number } ?: return false
        // force: the phone may have put its own mass-storage driver on the camera
        if (!o.conn.claimInterface(f, true)) return false
        o.claimed[number] = f
        return true
    }

    @JvmStatic
    @Synchronized
    fun close(h: Int) {
        val o = handles.remove(h) ?: return
        o.claimed.values.forEach { runCatching { o.conn.releaseInterface(it) } }
        o.conn.close()
    }

    @JvmStatic
    @Synchronized
    fun closeAll() {
        handles.keys.toList().forEach { close(it) }
        denied.clear()
    }

    private fun endpoint(o: Open, address: Int) =
        o.claimed.values.asSequence().flatMap { f -> (0 until f.endpointCount).asSequence().map { f.getEndpoint(it) } }
            .firstOrNull { it.address == address }

    /** Bytes written, -2 on a timeout, -1 on another failure. */
    @JvmStatic
    fun bulkOut(h: Int, address: Int, data: ByteArray, timeout: Int): Int {
        val o = synchronized(this) { handles[h] } ?: return -1
        val ep = endpoint(o, address) ?: return -1
        var off = 0
        val started = System.nanoTime()
        do {
            val n = minOf(CHUNK, data.size - off)
            val r = o.conn.bulkTransfer(ep, data, off, n, timeout)
            if (r < 0) {
                return if ((System.nanoTime() - started) / 1_000_000 >= timeout) -2 else -1
            }
            off += r
        } while (off < data.size)
        return off
    }

    @JvmStatic
    fun bulkIn(h: Int, address: Int, length: Int, timeout: Int): ByteArray? {
        val o = synchronized(this) { handles[h] } ?: return null
        val ep = endpoint(o, address) ?: return null
        val buf = ByteArray(length)
        val r = o.conn.bulkTransfer(ep, buf, length, timeout)
        if (r < 0) return null
        return buf.copyOf(r)
    }

    @JvmStatic
    fun controlOut(h: Int, type: Int, request: Int, value: Int, index: Int, data: ByteArray, timeout: Int): Int {
        val o = synchronized(this) { handles[h] } ?: return -1
        return o.conn.controlTransfer(type, request, value, index, data, data.size, timeout)
    }

    @JvmStatic
    fun controlIn(h: Int, type: Int, request: Int, value: Int, index: Int, length: Int, timeout: Int): ByteArray? {
        val o = synchronized(this) { handles[h] } ?: return null
        val buf = ByteArray(length)
        val r = o.conn.controlTransfer(type, request, value, index, buf, length, timeout)
        if (r < 0) return null
        return buf.copyOf(r)
    }
}

package app.carmanager

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID

/** 「>」が来るまで読む（来なければ時間切れで、それまでの分を返す）。 */
private fun readUntilPrompt(input: InputStream, timeoutMs: Long, blockingWithTimeout: Boolean): String {
    val sb = StringBuilder()
    val end = System.currentTimeMillis() + timeoutMs
    val buf = ByteArray(256)
    while (System.currentTimeMillis() < end) {
        if (!blockingWithTimeout && input.available() <= 0) { Thread.sleep(15); continue }
        val n = try { input.read(buf) } catch (e: java.net.SocketTimeoutException) { 0 }
        if (n < 0) break
        if (n > 0) {
            sb.append(String(buf, 0, n, Charsets.US_ASCII))
            if (sb.contains('>')) break
        }
    }
    return sb.toString()
}

private fun write(out: OutputStream, cmd: String) {
    out.write((cmd + "\r").toByteArray(Charsets.US_ASCII))
    out.flush()
}

/** Bluetooth（クラシック・SPP）の ELM327。先にAndroidの設定でペアリングしておく。 */
class BtLink private constructor(private val socket: BluetoothSocket) : ObdLink {
    private val input = socket.inputStream
    private val output = socket.outputStream

    companion object {
        private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        @SuppressLint("MissingPermission")
        fun connect(device: BluetoothDevice): BtLink {
            val tries = listOf<() -> BluetoothSocket>(
                { device.createRfcommSocketToServiceRecord(SPP) },
                { device.createInsecureRfcommSocketToServiceRecord(SPP) },
                // 一部の安いアダプタはチャンネル1に直接つなぐ必要がある
                { device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType).invoke(device, 1) as BluetoothSocket },
            )
            var last: Exception? = null
            for (t in tries) {
                try {
                    val s = t()
                    s.connect()
                    return BtLink(s)
                } catch (e: Exception) {
                    last = e
                }
            }
            throw RuntimeException("アダプタにつながりませんでした。アダプタが車に挿さっていて、イグニッションがONになっているか確認してください", last)
        }
    }

    @Synchronized
    override fun send(cmd: String, timeoutMs: Long): String {
        while (input.available() > 0) input.read() // 前の返事の残りを捨てる
        write(output, cmd)
        return readUntilPrompt(input, timeoutMs, blockingWithTimeout = false)
    }

    override fun close() { try { socket.close() } catch (_: Exception) {} }
}

/** Wi-Fi の ELM327（多くは 192.168.0.10:35000）。スマホをアダプタのWi-Fiにつないでおく。 */
class WifiLink private constructor(private val socket: Socket) : ObdLink {
    private val input = socket.getInputStream()
    private val output = socket.getOutputStream()

    companion object {
        fun connect(context: Context, host: String, port: Int): WifiLink {
            // アダプタのWi-Fiはインターネットにつながっていないので、モバイル回線ではなくWi-Fi側で通信する
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            @Suppress("DEPRECATION")
            val wifi = cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
            val s = wifi?.socketFactory?.createSocket() ?: Socket()
            try {
                s.connect(InetSocketAddress(host, port), 6000)
                s.soTimeout = 300
                s.tcpNoDelay = true
            } catch (e: Exception) {
                try { s.close() } catch (_: Exception) {}
                throw RuntimeException("アダプタにつながりませんでした。スマホのWi-Fiをアダプタ（「OBDII」「WiFi_OBDII」など）につないでから試してください", e)
            }
            return WifiLink(s)
        }
    }

    @Synchronized
    override fun send(cmd: String, timeoutMs: Long): String {
        while (input.available() > 0) input.read()
        write(output, cmd)
        return readUntilPrompt(input, timeoutMs, blockingWithTimeout = true)
    }

    override fun close() { try { socket.close() } catch (_: Exception) {} }
}

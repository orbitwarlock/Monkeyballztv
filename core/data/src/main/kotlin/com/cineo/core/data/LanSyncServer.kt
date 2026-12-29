package com.cineo.core.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit

data class DiscoveredLanDevice(
    val name: String,
    val host: String,
    val port: Int,
) {
    val baseUrl: String get() = "http://$host:$port"
}

/**
 * Automatic Phone <-> TV Wi-Fi sync using Android NSD (mDNS) + lightweight HTTP JSON exchange.
 * Transfers playlists, watchlist, watch progress, language/theme preferences, hidden categories,
 * and optional API keys directly over the home network with no cloud account needed.
 */
class LanSyncManager(private val context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private var serverSocket: ServerSocket? = null
    private var regListener: NsdManager.RegistrationListener? = null
    private var discListener: NsdManager.DiscoveryListener? = null
    @Volatile private var running = false
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun startServer(
        deviceName: String,
        onExportBundle: () -> String,
        onImportBundle: (String) -> String,
    ): String? {
        if (running) return findLanIpAddress()?.let { "http://$it:${serverSocket?.localPort ?: 0}" }
        val ip = findLanIpAddress() ?: return null
        val socket = runCatching { ServerSocket(8777) }.getOrNull()
            ?: runCatching { ServerSocket(0) }.getOrNull()
            ?: return null
        serverSocket = socket
        running = true
        val port = socket.localPort

        Thread {
            while (running && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                Thread { handleClient(client, onExportBundle, onImportBundle) }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true; name = "MonkeyballzLanSync" }.start()

        runCatching {
            val serviceInfo = NsdServiceInfo().apply {
                serviceName = "MonkeyballzTV-$deviceName"
                serviceType = SERVICE_TYPE
                setPort(port)
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {}
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {}
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo?) {}
                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo?) {}
            }
            regListener = listener
            nsdManager?.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        }
        CineoLogger.log("LanSync", "Hosting LAN sync on $ip:$port")
        return "http://$ip:$port"
    }

    fun stopServer() {
        running = false
        runCatching { regListener?.let { nsdManager?.unregisterService(it) } }
        regListener = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    fun discoverPeers(onFound: (DiscoveredLanDevice) -> Unit) {
        stopDiscovery()
        val mgr = nsdManager ?: return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String?) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (!service.serviceType.contains("_monkeyballz")) return
                runCatching {
                    mgr.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {}
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress ?: return
                            if (host == findLanIpAddress() && info.port == serverSocket?.localPort) return
                            onFound(DiscoveredLanDevice(info.serviceName.removePrefix("MonkeyballzTV-"), host, info.port))
                        }
                    })
                }
            }
            override fun onServiceLost(service: NsdServiceInfo?) {}
            override fun onDiscoveryStopped(serviceType: String?) {}
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) { stopDiscovery() }
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
        }
        discListener = listener
        runCatching { mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    fun stopDiscovery() {
        runCatching { discListener?.let { nsdManager?.stopServiceDiscovery(it) } }
        discListener = null
    }

    suspend fun pushBundle(peerBaseUrl: String, bundleJson: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("${peerBaseUrl.trimEnd('/')}/sync")
                .post(bundleJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("LAN push HTTP ${resp.code}")
                resp.body?.string().orEmpty().ifBlank { "Synced with peer" }
            }
        }
    }

    suspend fun pullBundle(peerBaseUrl: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("${peerBaseUrl.trimEnd('/')}/sync")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("LAN pull HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
        }
    }

    private fun handleClient(
        socket: Socket,
        onExportBundle: () -> String,
        onImportBundle: (String) -> String,
    ) {
        socket.use { s ->
            runCatching {
                s.soTimeout = 10_000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val reqLine = reader.readLine() ?: return
                val method = reqLine.substringBefore(' ').uppercase()
                var contentLength = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                    }
                }
                val (code, body) = if (method == "POST") {
                    val buf = CharArray(contentLength.coerceIn(0, 512_000))
                    var read = 0
                    while (read < buf.size) {
                        val n = reader.read(buf, read, buf.size - read)
                        if (n <= 0) break
                        read += n
                    }
                    200 to onImportBundle(String(buf, 0, read))
                } else {
                    200 to onExportBundle()
                }
                val bytes = body.toByteArray(Charsets.UTF_8)
                val headers = "HTTP/1.1 $code OK\r\n" +
                    "Content-Type: application/json; charset=utf-8\r\n" +
                    "Content-Length: ${bytes.size}\r\n" +
                    "Connection: close\r\n\r\n"
                s.getOutputStream().apply {
                    write(headers.toByteArray(Charsets.UTF_8))
                    write(bytes)
                    flush()
                }
            }
        }
    }

    companion object {
        private const val SERVICE_TYPE = "_monkeyballz._tcp."

        fun findLanIpAddress(): String? = runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            val candidates = mutableListOf<String>()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        candidates.add(addr.hostAddress ?: continue)
                    }
                }
            }
            candidates.firstOrNull { it.startsWith("192.168.") }
                ?: candidates.firstOrNull { it.startsWith("10.") }
                ?: candidates.firstOrNull()
        }.getOrNull()
    }
}

package com.cineo.tv.qr

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID

data class ReceivedPlaylistCredentials(
    val name: String,
    val serverUrl: String,
    val username: String,
    val password: String,
    val tmdbApiKey: String = "",
    val openSubtitlesApiKey: String = "",
    val languagePref: String = "",
)

/**
 * Tiny zero-dependency local Wi-Fi HTTP server used for QR-code playlist entry on Android TV.
 * Phone scans QR -> opens mobile-friendly dark form -> submits credentials straight to the TV over LAN.
 */
class QrPlaylistServer(
    private val onCredentialsReceived: (ReceivedPlaylistCredentials) -> Unit,
) {
    private var serverSocket: ServerSocket? = null
    @Volatile private var running = false
    val token: String = UUID.randomUUID().toString().replace("-", "").take(10)
    var setupUrl: String = ""
        private set

    fun start(): String? {
        if (running) return setupUrl.takeIf { it.isNotBlank() }
        val ip = findLanIpAddress() ?: return null
        val socket = runCatching { ServerSocket(8765) }.getOrNull()
            ?: runCatching { ServerSocket(0) }.getOrNull()
            ?: return null
        serverSocket = socket
        running = true
        setupUrl = "http://$ip:${socket.localPort}/?t=$token"

        Thread {
            while (running && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                Thread { handleClient(client) }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true; name = "MonkeyballzQrServer" }.start()

        return setupUrl
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            runCatching {
                s.soTimeout = 10_000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) return
                val method = parts[0]
                val pathAndQuery = parts[1]

                var contentLength = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                    }
                }

                val queryToken = pathAndQuery.substringAfter("t=", "").substringBefore('&')
                if (queryToken != token) {
                    sendHtml(s, 403, "Invalid or Expired Code", "<p>Please scan the QR code currently shown on your TV.</p>")
                    return
                }

                if (method.equals("POST", ignoreCase = true)) {
                    val bodyChars = CharArray(contentLength.coerceIn(0, 16_384))
                    var totalRead = 0
                    while (totalRead < bodyChars.size) {
                        val n = reader.read(bodyChars, totalRead, bodyChars.size - totalRead)
                        if (n <= 0) break
                        totalRead += n
                    }
                    val form = parseForm(String(bodyChars, 0, totalRead))
                    val name = form["name"].orEmpty().trim().ifBlank { "My IPTV" }
                    val server = form["server"].orEmpty().trim()
                    val user = form["username"].orEmpty().trim()
                    val pass = form["password"].orEmpty().trim()
                    val tmdb = form["tmdb"].orEmpty().trim()
                    val opensub = form["opensub"].orEmpty().trim()
                    val lang = form["lang"].orEmpty().trim()

                    if (server.isBlank() || user.isBlank() || pass.isBlank()) {
                        sendHtml(s, 400, "Missing Fields", "<p>Please fill in Server URL, Username, and Password.</p><p><a href=\"/?t=$token\">Go back</a></p>")
                        return
                    }

                    onCredentialsReceived(ReceivedPlaylistCredentials(name, server, user, pass, tmdb, opensub, lang))
                    sendHtml(
                        s,
                        200,
                        "Sent to Monkeyballz TV!",
                        "<div class=\"ok\">✓ Credentials received by your TV.</div><p>Your VOD catalog is syncing now. You can close this browser tab.</p>",
                    )
                } else {
                    sendHtml(s, 200, "Add Xtream Playlist", formHtml(token))
                }
            }
        }
    }

    private fun parseForm(raw: String): Map<String, String> = raw
        .split('&')
        .mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
            }
        }
        .toMap()

    private fun sendHtml(socket: Socket, code: Int, title: String, contentHtml: String) {
        val statusText = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            else -> "Error"
        }
        val html = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="utf-8"/>
              <meta name="viewport" content="width=device-width,initial-scale=1"/>
              <title>$title — Monkeyballz TV</title>
              <style>
                body{margin:0;padding:24px;font-family:-apple-system,BlinkMacSystemFont,Segoe UI,Roboto,sans-serif;background:#090B12;color:#F8FAFC}
                .card{max-width:420px;margin:0 auto;background:#141927;border:1px solid #28324B;border-radius:18px;padding:22px;box-shadow:0 20px 50px rgba(0,0,0,.4)}
                h1{font-size:20px;margin:0 0 4px}
                .brand{color:#3B82F6;font-size:12px;font-weight:800;letter-spacing:1.5px;margin-bottom:14px}
                label{display:block;font-size:12px;color:#94A3B8;margin:12px 0 4px;font-weight:600}
                input{width:100%;box-sizing:border-box;background:#0B0F1A;border:1px solid #334155;color:#fff;padding:12px;border-radius:10px;font-size:15px}
                button{width:100%;margin-top:18px;background:#3B82F6;color:#fff;border:0;border-radius:999px;padding:13px;font-size:15px;font-weight:700;cursor:pointer}
                .ok{background:rgba(16,185,129,.16);border:1px solid rgba(16,185,129,.5);color:#6EE7B7;padding:12px;border-radius:10px;font-weight:700;margin-bottom:10px}
                a{color:#60A5FA}
                p{color:#CBD5E1;font-size:14px;line-height:1.5}
              </style>
            </head>
            <body>
              <div class="card">
                <div class="brand">MONKEYBALLZ TV</div>
                <h1>$title</h1>
                $contentHtml
              </div>
            </body>
            </html>
        """.trimIndent()
        val bodyBytes = html.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $code $statusText\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bodyBytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(headers.toByteArray(Charsets.UTF_8))
            write(bodyBytes)
            flush()
        }
    }

    private fun formHtml(tok: String): String = """
        <p>Enter your Xtream Codes login below. Credentials are sent directly over your home Wi-Fi to your TV.</p>
        <form method="POST" action="/submit?t=$tok">
          <label for="name">Playlist Name (optional)</label>
          <input id="name" name="name" placeholder="My IPTV"/>
          <label for="server">Server URL</label>
          <input id="server" name="server" type="url" required placeholder="http://provider.com:8080"/>
          <label for="username">Username</label>
          <input id="username" name="username" required autocapitalize="none" autocorrect="off"/>
          <label for="password">Password</label>
          <input id="password" name="password" type="password" required/>
          <label for="lang">Language Priority (optional)</label>
          <select id="lang" name="lang" style="width:100%;background:#0B0F1A;border:1px solid #334155;color:#fff;padding:12px;border-radius:10px;font-size:15px">
            <option value="">Keep current</option>
            <option value="EN_THEN_ES">English → Spanish</option>
            <option value="ES_THEN_EN">Spanish → English</option>
            <option value="EN_ONLY">English Only</option>
            <option value="ES_ONLY">Spanish Only</option>
            <option value="ALL">All Languages</option>
          </select>
          <label for="tmdb">TMDB API Key (optional — enables Netflix/Prime/Max discovery)</label>
          <input id="tmdb" name="tmdb" placeholder="Optional free key"/>
          <label for="opensub">OpenSubtitles API Key (optional — SRT subtitles)</label>
          <input id="opensub" name="opensub" placeholder="Optional free key"/>
          <button type="submit">Send to Monkeyballz TV</button>
        </form>
    """.trimIndent()

    companion object {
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

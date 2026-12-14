package io.github.m4hdisa.bridge

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** A downloaded page. Header names are lower case. */
class Page(val code: Int, val headers: Map<String, String>, val body: String) {
    val ok get() = code in 200..299
}

/**
 * HTTP for Bridge's own requests. Bridge itself stays outside the VPN, so `direct` uses the
 * phone's network; `through` goes through the VPN's local proxy, for lists blocked in Iran.
 */
object Net {
    // Panels (Marzban, 3x-ui, Hiddify...) pick the output format from the User-Agent.
    const val USER_AGENT = "v2rayN/7.0 Bridge-Android/${BuildConfig.VERSION_NAME}"
    private const val MAX_BODY = 16 * 1024 * 1024

    fun direct(url: String, timeoutMs: Int = 15_000): Page {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", USER_AGENT)
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            val body = stream?.use { readLimited(it) } ?: ""
            val headers = connection.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }.mapValues { it.value.joinToString(",") }
            return Page(code, headers, body)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * One small HTTPS request through a local SOCKS5 port with no password (Aether's): true when its
     * answer came back, within about `timeoutMs`. As quickPing on Windows. The name is looked up at the far end, so
     * a poisoned DNS here can't spoil it. Never plain http: Android refuses that to anything but the
     * phone itself (network_security_config.xml), which once made the SNI finder fail every name.
     */
    fun pingThroughSocks(port: Int, timeoutMs: Int = 5_000, host: String = "www.google.com", path: String = "/generate_204"): Boolean = try {
        val until = System.nanoTime() + timeoutMs * 1_000_000L
        Socket().use { raw ->
            // What is left of the time, for the socket read next: Android's TLS sockets keep a timeout of their own.
            fun left(socket: Socket) {
                socket.soTimeout = ((until - System.nanoTime()) / 1_000_000).toInt().also { if (it <= 0) throw IOException("timed out") }
            }
            raw.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
            left(raw)
            socksConnect(raw, host, 443)
            left(raw)
            (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, 443, true).use { s ->
                s as SSLSocket
                left(s)
                s.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.session)) throw IOException("wrong certificate")
                left(s)
                s.outputStream.write("GET $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: Bridge\r\nConnection: close\r\n\r\n".toByteArray())
                s.outputStream.flush()
                val status = s.inputStream.bufferedReader(Charsets.ISO_8859_1).readLine().orEmpty()
                Regex("^HTTP/1\\.[01] 204\\b").containsMatchIn(status)
            }
        }
    } catch (_: Exception) {
        false
    }

    /** SOCKS5 without a password: asks for `host` by name and reads the answer to its end. */
    internal fun socksConnect(socket: Socket, host: String, port: Int) {
        val out = socket.outputStream
        val input = java.io.DataInputStream(socket.inputStream)
        out.write(byteArrayOf(5, 1, 0))
        out.flush()
        if (input.readUnsignedByte() != 5 || input.readUnsignedByte() != 0) throw IOException("SOCKS: no way in")
        val name = host.toByteArray(Charsets.US_ASCII)
        out.write(byteArrayOf(5, 1, 0, 3, name.size.toByte()) + name + byteArrayOf((port shr 8).toByte(), port.toByte()))
        out.flush()
        input.readUnsignedByte()
        val reply = input.readUnsignedByte()
        if (reply != 0) throw IOException("SOCKS: refused ($reply)")
        input.readUnsignedByte()
        val size = when (val type = input.readUnsignedByte()) {
            1 -> 4
            3 -> input.readUnsignedByte()
            4 -> 16
            else -> throw IOException("SOCKS: address type $type")
        }
        input.readFully(ByteArray(size + 2))
    }

    /** The same request through the VPN's local proxy (HTTP CONNECT with a password). */
    fun through(proxy: LocalAccess, url: String, timeoutMs: Int = 20_000): Page {
        var target = URL(url)
        repeat(4) {
            val page = once(proxy, target, timeoutMs)
            val location = page.headers["location"]
            if (page.code !in 300..399 || location == null) return page
            target = URL(target, location)
        }
        throw IOException("too many redirects")
    }

    private fun once(proxy: LocalAccess, url: URL, timeoutMs: Int): Page {
        val socket = Socket()
        try {
            val stream = open(socket, proxy, url, timeoutMs)
            val path = (url.path.ifEmpty { "/" }) + (url.query?.let { "?$it" } ?: "")
            write(stream.getOutputStream(), "GET $path HTTP/1.1\r\nHost: ${url.host}\r\nUser-Agent: $USER_AGENT\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n")
            return readResponse(stream.getInputStream())
        } finally {
            runCatching { socket.close() }
        }
    }

    /** A connection to `url`'s host through the VPN's local proxy (HTTP CONNECT with a password), with TLS for https. */
    private fun open(socket: Socket, proxy: LocalAccess, url: URL, timeoutMs: Int): Socket {
        val port = if (url.port > 0) url.port else url.defaultPort
        socket.connect(InetSocketAddress("127.0.0.1", proxy.port), timeoutMs)
        socket.soTimeout = timeoutMs
        val auth = android.util.Base64.encodeToString("${proxy.user}:${proxy.secret}".toByteArray(), android.util.Base64.NO_WRAP)
        write(socket.getOutputStream(), "CONNECT ${url.host}:$port HTTP/1.1\r\nHost: ${url.host}:$port\r\nProxy-Authorization: Basic $auth\r\n\r\n")
        val raw = socket.getInputStream()
        val status = readLine(raw)
        while (readLine(raw).isNotEmpty()) Unit
        if (status.split(' ').getOrNull(1) != "200") throw IOException("the VPN's proxy answered: $status")
        if (url.protocol != "https") return socket
        val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(socket, url.host, port, true) as SSLSocket
        ssl.soTimeout = timeoutMs
        ssl.startHandshake()
        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(url.host, ssl.session)) throw IOException("the certificate is not for ${url.host}")
        return ssl
    }

    /** The caller asked a download to stop. Not a network failure, so it isn't retried. */
    class Stopped : Exception()

    private class Body(val code: Int, val headers: Map<String, String>, val input: InputStream, val close: () -> Unit)

    private fun directBody(url: String, from: Long): Body {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", USER_AGENT)
        connection.setRequestProperty("Accept-Encoding", "identity")
        if (from > 0) connection.setRequestProperty("Range", "bytes=$from-")
        val code = connection.responseCode
        val input = (if (code >= 400) connection.errorStream else connection.inputStream) ?: ByteArray(0).inputStream()
        val headers = connection.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }.mapValues { it.value.joinToString(",") }
        return Body(code, headers, input) { connection.disconnect() }
    }

    private fun proxiedBody(proxy: LocalAccess, url: String, from: Long): Body {
        var target = URL(url)
        repeat(6) {
            val socket = Socket()
            val stream = open(socket, proxy, target, 30_000)
            val path = (target.path.ifEmpty { "/" }) + (target.query?.let { "?$it" } ?: "")
            val range = if (from > 0) "Range: bytes=$from-\r\n" else ""
            write(stream.getOutputStream(), "GET $path HTTP/1.1\r\nHost: ${target.host}\r\nUser-Agent: $USER_AGENT\r\nAccept-Encoding: identity\r\n${range}Connection: close\r\n\r\n")
            val input = stream.getInputStream()
            val code = readLine(input).split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("not an HTTP answer")
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLine(input)
                if (line.isEmpty()) break
                headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':', "").trim()
            }
            val location = headers["location"]
            if (code !in 300..399 || location == null) return Body(code, headers, input) { runCatching { socket.close() } }
            runCatching { socket.close() }
            target = URL(target, location)
        }
        throw IOException("too many redirects")
    }

    /** Saves `url` to `target`, carrying on from what `target` already holds; through the VPN's proxy if `proxy` is given. */
    fun download(url: String, target: File, proxy: LocalAccess?, keepGoing: () -> Boolean, progress: (Long, Long) -> Unit) {
        val have = if (target.exists()) target.length() else 0L
        val body = if (proxy != null) proxiedBody(proxy, url, have) else directBody(url, have)
        try {
            if (body.code == 416) {
                target.delete()
                throw IOException("the partial download doesn't fit")
            }
            if (body.code !in 200..299) throw IOException("HTTP ${body.code}")
            val resumed = body.code == 206
            var done = if (resumed) have else 0L
            val total = (body.headers["content-length"]?.toLongOrNull() ?: 0L) + done
            FileOutputStream(target, resumed).use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (!keepGoing()) throw Stopped()
                    val n = body.input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    progress(done, total)
                }
            }
            if (total > 0 && done < total) throw IOException("the connection ended early")
        } finally {
            body.close()
        }
    }

    private fun readResponse(input: InputStream): Page {
        val status = readLine(input)
        val code = status.split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("not an HTTP answer")
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine(input)
            if (line.isEmpty()) break
            val name = line.substringBefore(':').trim().lowercase()
            val value = line.substringAfter(':', "").trim()
            headers[name] = headers[name]?.let { "$it,$value" } ?: value
        }
        val body = when {
            headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true -> readChunked(input)
            headers["content-length"] != null -> String(readExactly(input, headers["content-length"]!!.trim().toInt()), Charsets.UTF_8)
            else -> readLimited(input)
        }
        return Page(code, headers, body)
    }

    private fun readChunked(input: InputStream): String {
        val out = ByteArrayOutputStream()
        while (true) {
            val size = readLine(input).substringBefore(';').trim().toInt(16)
            if (size == 0) break
            out.write(readExactly(input, size))
            readLine(input)
            if (out.size() > MAX_BODY) throw IOException("the answer is too large")
        }
        return out.toString("UTF-8")
    }

    private fun readExactly(input: InputStream, size: Int): ByteArray {
        if (size > MAX_BODY) throw IOException("the answer is too large")
        val bytes = ByteArray(size)
        var read = 0
        while (read < size) {
            val n = input.read(bytes, read, size - read)
            if (n < 0) throw IOException("the connection closed early")
            read += n
        }
        return bytes
    }

    private fun readLimited(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BODY) throw IOException("the answer is too large")
        }
        return out.toString("UTF-8")
    }

    /** One header line, read a byte at a time so nothing past it is taken from the stream. */
    private fun readLine(input: InputStream): String {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) {
                if (out.size() == 0) throw IOException("the connection closed early")
                break
            }
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
            if (out.size() > 8192) throw IOException("the header is too long")
        }
        return out.toString("UTF-8")
    }

    private fun write(out: OutputStream, text: String) {
        out.write(text.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    /** How long a TCP connection to the server takes, in ms, or DELAY_FAILED. Only says the address answers. */
    fun tcpDelay(host: String, port: Int, timeoutMs: Int = 2_500): Int {
        val started = System.nanoTime()
        return try {
            Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
            ((System.nanoTime() - started) / 1_000_000).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            DELAY_FAILED
        }
    }
}

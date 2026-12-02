package com.peartv.launcher.ui.settings

import android.content.Context
import android.net.ConnectivityManager
import java.io.BufferedInputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import kotlin.concurrent.thread

/** This TV's address on the home network, or null while it is offline. */
internal fun localAddress(context: Context): String? {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val properties = manager.getLinkProperties(manager.activeNetwork) ?: return null
    return properties.linkAddresses
        .map { it.address }
        .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
        ?.hostAddress
}

/**
 * A tiny web server that takes one photo from a phone on the same network. It
 * serves a page with a file chooser at a secret address and accepts the chosen
 * picture there; anything at another address is refused. It runs only while a
 * profile photo is being sent.
 */
internal class ProfilePhotoServer(private val onPhoto: (ByteArray) -> Boolean) {
    /** The secret part of the address, so only a phone that scanned the code can send. */
    val token: String = ByteArray(6).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    var port: Int = 0
        private set

    @Volatile
    private var socket: ServerSocket? = null

    fun start(): Boolean {
        val opened = try {
            ServerSocket(PreferredPort)
        } catch (_: IOException) {
            try { ServerSocket(0) } catch (_: IOException) { return false }
        }
        socket = opened
        port = opened.localPort
        thread(name = "profile-photo-server", isDaemon = true) {
            while (!opened.isClosed) {
                val client = try { opened.accept() } catch (_: IOException) { break }
                thread(name = "profile-photo-client", isDaemon = true) { handle(client) }
            }
        }
        return true
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
    }

    private fun handle(client: Socket) {
        client.use {
            runCatching {
                it.soTimeout = ClientTimeoutMillis
                val input = BufferedInputStream(it.getInputStream())
                val requestLine = readLine(input) ?: return
                var length = 0
                while (true) {
                    val header = readLine(input) ?: return
                    if (header.isEmpty()) break
                    if (header.startsWith("Content-Length:", ignoreCase = true)) {
                        length = header.substringAfter(':').trim().toIntOrNull() ?: -1
                    }
                }
                val parts = requestLine.split(' ')
                val method = parts.getOrNull(0)
                val path = parts.getOrNull(1)?.substringBefore('?')
                val output = it.getOutputStream()
                when {
                    method == "GET" && path == "/p/$token" -> reply(output, 200, "text/html; charset=utf-8", Page.toByteArray())
                    method == "POST" && path == "/p/$token/photo" -> {
                        if (length !in 1..MaxPhotoBytes) {
                            reply(output, 413, "text/plain", "Too large".toByteArray())
                        } else {
                            val body = ByteArray(length)
                            var read = 0
                            while (read < length) {
                                val count = input.read(body, read, length - read)
                                if (count < 0) return
                                read += count
                            }
                            if (onPhoto(body)) {
                                reply(output, 200, "text/plain", "OK".toByteArray())
                            } else {
                                reply(output, 400, "text/plain", "Not a photo".toByteArray())
                            }
                        }
                    }
                    else -> reply(output, 404, "text/plain", "Not found".toByteArray())
                }
            }
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val line = StringBuilder()
        while (line.length < MaxLineLength) {
            val next = input.read()
            if (next < 0) return null
            if (next == '\n'.code) return line.toString().trimEnd('\r')
            line.append(next.toChar())
        }
        return null
    }

    private fun reply(output: java.io.OutputStream, status: Int, type: String, body: ByteArray) {
        val text = when (status) { 200 -> "OK"; 400 -> "Bad Request"; 404 -> "Not Found"; else -> "Payload Too Large" }
        output.write(
            ("HTTP/1.1 $status $text\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(),
        )
        output.write(body)
        output.flush()
    }

    private companion object {
        const val PreferredPort = 8800
        const val ClientTimeoutMillis = 20_000
        const val MaxPhotoBytes = 15 * 1024 * 1024
        const val MaxLineLength = 8192

        /** The page a phone shows: choose a photo, shrink it in the browser, send it. */
        const val Page = """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>PearTV profile photo</title>
<style>body{font:17px -apple-system,system-ui,sans-serif;background:#111;color:#eee;margin:0;padding:32px 24px;text-align:center}
h1{font-size:24px;margin:0 0 8px}p{color:#aaa;margin:0 0 28px}
label,button{display:block;box-sizing:border-box;width:100%;max-width:340px;margin:12px auto;padding:16px;border-radius:14px;border:0;font:inherit}
label{background:#2b2b2e;color:#fff}button{background:#fff;color:#111;font-weight:600}button:disabled{opacity:.4}
input{display:none}img{width:200px;height:200px;object-fit:cover;border-radius:50%;margin:16px auto;display:none}#s{min-height:24px;color:#ff9f0a}
#d{display:none;padding-top:72px}#d .t{width:84px;height:84px;border-radius:50%;background:#30d158;margin:0 auto 24px;position:relative}
#d .t:after{content:"";position:absolute;left:30px;top:16px;width:20px;height:38px;border:solid #111;border-width:0 7px 7px 0;transform:rotate(45deg)}
#d h1{font-size:28px}#d p{margin:0}</style></head>
<body><div id="u"><h1>Profile photo</h1><p>Choose a photo to send to your TV.</p>
<label>Choose a photo<input id="f" type="file" accept="image/*"></label><img id="v" alt="">
<button id="b" disabled>Send to TV</button><div id="s"></div></div>
<div id="d"><div class="t"></div><h1>Photo sent</h1><p>Finish on your TV. You can close this page.</p></div>
<script>
var f=document.getElementById('f'),b=document.getElementById('b'),s=document.getElementById('s'),v=document.getElementById('v'),im=null;
f.onchange=function(){var u=URL.createObjectURL(f.files[0]);var i=new Image();i.onload=function(){im=i;v.src=u;v.style.display='block';b.disabled=false;s.textContent=''};i.src=u};
b.onclick=function(){b.disabled=true;s.textContent='Sending...';var m=1600,k=Math.min(1,m/Math.max(im.naturalWidth,im.naturalHeight)),c=document.createElement('canvas');
c.width=Math.round(im.naturalWidth*k);c.height=Math.round(im.naturalHeight*k);c.getContext('2d').drawImage(im,0,0,c.width,c.height);
c.toBlob(function(x){fetch(location.pathname+'/photo',{method:'POST',body:x}).then(function(r){if(r.ok){document.getElementById('u').style.display='none';document.getElementById('d').style.display='block'}else{s.textContent='Could not send.';b.disabled=false}}).catch(function(){s.textContent='Could not send.';b.disabled=false})},'image/jpeg',.9)};
</script></body></html>"""
    }
}

package com.lily.assistant

import java.net.HttpURLConnection
import java.net.URL

object Telegram {
    fun sendPhoto(token: String, chat: String, jpg: ByteArray, caption: String) {
        val b = "----lily" + System.currentTimeMillis()
        val c = URL("https://api.telegram.org/bot$token/sendPhoto").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$b")
        c.outputStream.use { o ->
            fun field(n: String, v: String) =
                o.write("--$b\r\nContent-Disposition: form-data; name=\"$n\"\r\n\r\n$v\r\n".toByteArray())
            field("chat_id", chat)
            field("caption", caption)
            o.write(("--$b\r\nContent-Disposition: form-data; name=\"photo\"; filename=\"alert.jpg\"\r\n" +
                    "Content-Type: image/jpeg\r\n\r\n").toByteArray())
            o.write(jpg)
            o.write("\r\n--$b--\r\n".toByteArray())
        }
        c.responseCode
    }
}

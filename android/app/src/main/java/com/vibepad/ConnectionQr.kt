package com.vibepad

import java.net.URI
import java.net.URLDecoder

// Only accept our local connection format; unrelated QR codes never open a URL.
internal fun parseConnectionQr(content: String): String? = runCatching {
    if (content.length > 512) return null
    val uri = URI(content)
    if (uri.scheme != "vibepad" || uri.host != "connect" || uri.rawUserInfo != null || uri.port != -1 ||
        !uri.rawPath.isNullOrEmpty() || uri.rawFragment != null) return null
    val parameters = mutableMapOf<String, String>()
    for (part in (uri.rawQuery ?: return null).split('&')) {
        val pair = part.split('=', limit = 2)
        if (pair.size != 2) return null
        val key = URLDecoder.decode(pair[0], "UTF-8")
        if (parameters.put(key, URLDecoder.decode(pair[1], "UTF-8")) != null) return null
    }
    if (parameters.keys != setOf("host", "port", "v") || parameters["port"] != "8765" || parameters["v"] != "1") return null
    val host = parameters["host"] ?: return null
    val parts = host.split('.')
    if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || it.any { c -> c !in '0'..'9' } }) return null
    val octets = parts.map { it.toInt() }
    if (octets.any { it !in 0..255 }) return null
    if (!(octets[0] == 10 || octets[0] == 192 && octets[1] == 168 || octets[0] == 172 && octets[1] in 16..31)) return null
    octets.joinToString(".")
}.getOrNull()

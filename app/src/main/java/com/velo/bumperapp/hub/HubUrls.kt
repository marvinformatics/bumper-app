package com.velo.bumperapp.hub

import java.net.URI
import java.net.URISyntaxException

/** The hub addresses the app accepts: a LAN listener to pair with, and public URLs it moves to. */
object HubUrls {
  private val IPV4 = Regex("[0-9.]+")

  fun isLan(url: String): Boolean {
    val uri = parse(url) ?: return false
    val host = uri.host ?: return false
    return uri.scheme == "https" &&
        uri.rawUserInfo == null &&
        !host.matches(IPV4) &&
        !host.startsWith("[") &&
        uri.rawPath.orEmpty().trimEnd('/').isEmpty() &&
        uri.rawQuery == null &&
        uri.rawFragment == null
  }

  /** True when `url` is https and under the parent domain of `lanUrl`, which TLS verified. */
  fun isPublicOf(url: String, lanUrl: String?): Boolean {
    val lanHost = lanUrl?.takeIf(::isLan)?.let(::parse)?.host?.lowercase() ?: return false
    val parent = lanHost.substringAfter('.', "").takeIf { it.contains('.') } ?: return false
    val uri = parse(url) ?: return false
    val host = uri.host?.lowercase() ?: return false
    return uri.scheme == "https" &&
        uri.rawUserInfo == null &&
        (host == parent || host.endsWith(".$parent"))
  }

  private fun parse(url: String): URI? =
      try {
        URI(url.trim())
      } catch (_: URISyntaxException) {
        null
      }
}

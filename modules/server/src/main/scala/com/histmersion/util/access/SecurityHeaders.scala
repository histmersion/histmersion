package com.histmersion
package util.access

import com.histmersion.api.basemap.BaseMapSource
import io.netty.channel.{ChannelHandlerContext, ChannelOutboundHandlerAdapter, ChannelPromise}
import io.netty.handler.codec.http.{HttpResponse, HttpStatusClass}

final class SecurityHeaders(headers: () => List[(String, String)]) extends ChannelOutboundHandlerAdapter:

  override def write(ctx: ChannelHandlerContext, msg: AnyRef, promise: ChannelPromise): Unit =
    msg match
      case r: HttpResponse if !r.status().codeClass().equals(HttpStatusClass.INFORMATIONAL) =>
        val hs = r.headers()
        headers().foreach((name, value) => if !hs.contains(name) then { val _ = hs.set(name, value) })
      case _ => ()
    super.write(ctx, msg, promise)

object SecurityHeaders:
  val Policy = "Content-Security-Policy"

  def of(tiles: List[String]): List[(String, String)] =
    List(
      Policy -> contentSecurityPolicy(tiles.flatMap(origins).distinct),
      "X-Content-Type-Options" -> "nosniff",
      "X-Frame-Options" -> "DENY"
    )

  def contentSecurityPolicy(tiles: List[String]): String = List(
    "default-src 'self'",
    "script-src 'self'",
    "style-src 'self' 'unsafe-inline'",
    "img-src 'self' data: blob: https: http:",
    "font-src 'self' data:",
    ("connect-src 'self'" :: tiles).mkString(" "),
    "media-src 'self' https: http:",
    "worker-src 'self' blob:",
    "child-src 'self' blob:",
    "frame-src 'none'",
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
    "frame-ancestors 'none'"
  ).mkString("; ")

  private val Absolute = """(?i)^(https?)://([^/?#]*)""".r
  private val HostPort =
    """(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)*[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?::[0-9]{1,5})?""".r

  def origins(template: String): List[String] =
    Absolute.findPrefixMatchOf(template.trim) match
      case None    => Nil
      case Some(m) =>
        val scheme = m.group(1).toLowerCase(java.util.Locale.ROOT)
        val authority = m.group(2).toLowerCase(java.util.Locale.ROOT)
        val hosts =
          if authority.contains("{s}") then BaseMapSource.Subdomains.map(s => authority.replace("{s}", s))
          else List(authority)
        hosts.filter(HostPort.matches).map(h => s"$scheme://$h")

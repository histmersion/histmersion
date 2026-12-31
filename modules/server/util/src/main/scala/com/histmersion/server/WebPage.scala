package com.histmersion
package server

import api.kernel.{ApiKey, BuildId, SessionToken}
import util.runtime.Live

import sttp.model.{Header, HeaderNames, StatusCode}
import sttp.shared.Identity
import sttp.tapir.{
  byteArrayBody,
  endpoint,
  extractFromRequest,
  header,
  headers,
  htmlBodyUtf8,
  oneOfBody,
  path,
  paths,
  statusCode,
  stringToPath,
  Codec,
  CodecFormat,
  EndpointIO,
  PublicEndpoint,
  RawBodyType,
  Schema
}
import sttp.tapir.server.ServerEndpoint

import java.util.Locale

import scala.util.matching.Regex

final class WebPage(
    index: String,
    loader: ClassLoader,
    build: BuildId,
    authentication: ServerAuthentication,
    tiles: WebPage.TileOrigins,
    theme: Live[PageTheme]
):
  private val built: String = index.replace(WebPage.buildToken, BuildId.written(build))

  private def filled: String = built.replace(PageTheme.mark, theme.current.word)

  def endpoints: List[ServerEndpoint[Any, Identity]] =
    List(
      page(endpoint.get.in("")),
      page(endpoint.get.in("explore")),
      page(endpoint.get.in("setup")),
      page(endpoint.get.in("library").in(paths)),
      page(endpoint.get.in("research").in(paths)),
      page(endpoint.get.in("settings").in(paths)),
      page(endpoint.get.in("place").in(path[String]("id"))),
      page(endpoint.get.in("event").in(path[String]("id"))),
      page(endpoint.get.in("job").in(path[String]("id"))),
      page(endpoint.get.in("run").in(path[String]("id"))),
      page(endpoint.get.in("manager").in(path[String]("id"))),
      keyed,
      endpoint.get
        .in(WebPage.served)
        .in(paths)
        .errorOut(statusCode(StatusCode.NotFound))
        .out(header(Header(WebPage.policyHeader, WebPage.mapPolicy(tiles))))
        .out(header[String](HeaderNames.ContentType))
        .out(oneOfBody(byteArrayBody, WebPage.jsonBytes))
        .serverLogic[Identity](segments => WebPage.resource(segments).flatMap(asset).toRight(()))
    )

  private def page[I](route: PublicEndpoint[I, Unit, Unit, Any]): ServerEndpoint[Any, Identity] =
    route
      .in(extractFromRequest(request => request))
      .out(header(Header(WebPage.policyHeader, WebPage.mapPolicy(tiles))))
      .out(header(Header(HeaderNames.CacheControl, "no-store")))
      .out(headers)
      .out(htmlBodyUtf8)
      .serverLogicSuccess[Identity] { (_, request) =>
        authentication.opening(request) match
          case ServerAuthentication.Opening.Issued(opened) =>
            (
              List(Header(HeaderNames.SetCookie, opened.setCookie)),
              filled.replace(WebPage.sessionMark, SessionToken.written(opened.issued.token))
            )
          case ServerAuthentication.Opening.Resumed(token) =>
            (Nil, filled.replace(WebPage.sessionMark, SessionToken.written(token)))
          case ServerAuthentication.Opening.Closed => (Nil, filled.replace(WebPage.sessionMark, ""))
      }

  private def keyed: ServerEndpoint[Any, Identity] =
    endpoint.post
      .in(ApiKey.opening)
      .in(extractFromRequest(request => request))
      .out(header(Header(HeaderNames.CacheControl, "no-store")))
      .out(headers)
      .out(statusCode(StatusCode.NoContent))
      .errorOut(statusCode(StatusCode.Forbidden))
      .serverLogic[Identity] { request =>
        authentication
          .keyed(request)
          .map(opened => List(Header(HeaderNames.SetCookie, opened.setCookie)))
          .left
          .map(_ => ())
      }

  private def asset(name: String): Option[(String, Array[Byte])] =
    Option(loader.getResourceAsStream(name)).map { stream =>
      try (WebPage.contentType(name), stream.readAllBytes())
      finally stream.close()
    }

object WebPage:
  def served: String = "web"
  def indexResource: String = "web/index.html"
  def buildResource: String = "web/build-id.txt"
  def buildToken: String = "{{build}}"
  def sessionMark: String = "{{session}}"
  def jsonBytes: EndpointIO.Body[Array[Byte], Array[Byte]] =
    EndpointIO.Body(
      RawBodyType.ByteArrayBody,
      Codec.id(CodecFormat.Json(), Schema.schemaForByteArray),
      EndpointIO.Info.empty
    )

  def policyHeader: String = "Content-Security-Policy"
  def policy: String = "default-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'"

  final case class TileOrigins(origins: Vector[String]) derives CanEqual

  object TileOrigins:
    private val hostAndPort: Regex =
      "(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)*[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?::[0-9]{1,5})?".r

    def of(templates: String*): TileOrigins = TileOrigins(templates.toVector.flatMap(origins).distinct)

    private def origins(template: String): Vector[String] =
      val lowered = template.trim.toLowerCase(Locale.ROOT)
      Vector("https", "http").find(scheme => lowered.startsWith(s"$scheme://")).toVector.flatMap { scheme =>
        val authority = lowered.drop(scheme.length + 3).takeWhile(char => char != '/' && char != '?' && char != '#')
        val hosts =
          if authority.contains("{s}") then Vector("a", "b", "c").map(server => authority.replace("{s}", server))
          else Vector(authority)
        hosts.filter(hostAndPort.matches).map(host => s"$scheme://$host")
      }

  def mapPolicy(tiles: TileOrigins): String =
    val remote = tiles.origins.map(origin => s" $origin").mkString
    s"default-src 'self'; img-src 'self' data: blob:$remote; connect-src 'self'$remote; worker-src 'self' blob:; " +
      "object-src 'none'; base-uri 'none'; frame-ancestors 'none'"

  def resource(segments: List[String]): Option[String] =
    Option.when(
      segments.nonEmpty && segments.forall(segment =>
        segment.nonEmpty && segment != "." && segment != ".." && !segment.exists(char => char == '\\' || char == ':')
      )
    )((served +: segments).mkString("/"))

  def contentType(name: String): String = name.substring(name.lastIndexOf('.') + 1) match
    case "js"    => "text/javascript; charset=utf-8"
    case "css"   => "text/css; charset=utf-8"
    case "html"  => "text/html; charset=utf-8"
    case "json"  => "application/json"
    case "svg"   => "image/svg+xml"
    case "png"   => "image/png"
    case "woff2" => "font/woff2"
    case _       => "application/octet-stream"

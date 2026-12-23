package com.histmersion.util.http

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.net.{URI, URISyntaxException}
import java.util.Locale

type Url = Url.T

object Url extends Newtype[String, Pure]:
  extension (url: Url)
    private[http] def text: String = unwrap(url)
    def host: Option[Host] =
      try Option(URI(unwrap(url)).getHost).map(found => Host.lowered(found))
      catch case _: URISyntaxException => None

    def transport: Option[Transport] =
      try
        Option(URI(unwrap(url)).getScheme).map(_.toLowerCase(Locale.ROOT)).collect {
          case "https" => Transport.Https
          case "http"  => Transport.Http
        }
      catch case _: URISyntaxException => None

    def origin: Option[Origin] =
      try
        val parsed = URI(unwrap(url))
        for
          scheme <- Option(parsed.getScheme).map(_.toLowerCase(Locale.ROOT))
          host <- Option(parsed.getHost).map(_.toLowerCase(Locale.ROOT))
          port <- (parsed.getPort, scheme) match
            case (-1, "https") => Some(443)
            case (-1, "http")  => Some(80)
            case (-1, _)       => None
            case (stated, _)   => Some(stated)
        yield Origin.of(s"$scheme://$host:${port.toString}")
      catch case _: URISyntaxException => None

    def resolved(location: Header.Value): Option[Url] =
      try
        val target = URI(unwrap(url)).resolve(location.text.trim)
        Option(target.getScheme)
          .map(_.toLowerCase(Locale.ROOT))
          .filter(scheme => scheme == "http" || scheme == "https")
          .flatMap(_ => Option(target.getHost))
          .map(_ => carry(target.toString))
      catch case _: (URISyntaxException | IllegalArgumentException) => None
  private[http] def of(text: String): Url = carry(text)

  type Origin = Origin.T
  object Origin extends Newtype[String, Pure]:
    private[Url] def of(text: String): Origin = carry(text)

  type Host = Host.T
  object Host extends Newtype[String, Pure]:
    private[Url] def lowered(text: String): Host = carry(text.toLowerCase(Locale.ROOT))

    extension (host: Host)
      private[http] def name: String = unwrap(host)

      def within(granted: Host): Coverage =
        val name = unwrap(host)
        val grant = unwrap(granted).toLowerCase(Locale.ROOT)
        val covered =
          if grant.startsWith("*.") then name.endsWith(grant.drop(1)) else name == grant
        if covered then Coverage.Within else Coverage.Outside

  enum Coverage derives CanEqual:
    case Within, Outside

  enum Transport derives CanEqual:
    case Https, Http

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
  private[http] def of(text: String): Url = carry(text)

  type Host = Host.T
  object Host extends Newtype[String, Pure]:
    private[Url] def lowered(text: String): Host = carry(text.toLowerCase(Locale.ROOT))

    extension (host: Host)
      def within(granted: Host): Coverage =
        val name = unwrap(host)
        val grant = unwrap(granted).toLowerCase(Locale.ROOT)
        val covered =
          if grant.startsWith("*.") then name.endsWith(grant.drop(1)) else name == grant
        if covered then Coverage.Within else Coverage.Outside

  enum Coverage derives CanEqual:
    case Within, Outside

package com.histmersion.upstreams.landing

import com.histmersion.plugin.api.Http
import java.util.Locale
import java.util.regex.Pattern

final case class InvenioRecord(files: Http.Url)

object InvenioRecord:
  def of(locator: RepositoryLanding.Locator, repositories: RepositoryLanding.Word): Option[InvenioRecord] =
    repositories.plain
      .split(",")
      .toVector
      .flatMap { entry =>
        entry.split("=", 2).toList.map(_.trim.toLowerCase(Locale.ROOT)) match
          case host :: prefix :: Nil if host.matches("[a-z0-9.-]+") && prefix.matches("10\\.[0-9]+") =>
            val record = "([a-z0-9]+(?:-[a-z0-9]+)+)"
            val url =
              (s"(?i)^https?://(?:www\\.)?${Pattern.quote(host)}(?:/(?:records|api/records)/|:)" + record + "(?=$|[/?#])").r
            val doi = (s"(?i)^(?:https?://(?:dx\\.)?doi\\.org/)?${Pattern.quote(prefix)}/" + record + "$").r
            url
              .findFirstMatchIn(locator.plain.trim)
              .orElse(doi.findFirstMatchIn(locator.plain.trim))
              .flatMap(found => Option(found.group(1)))
              .map(id => InvenioRecord(Http.Url.of(s"https://$host/api/records/${id.toLowerCase(Locale.ROOT)}/files")))
              .toVector
          case _ => Vector.empty
      }
      .headOption

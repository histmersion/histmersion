package com.histmersion.upstreams.landing

import com.histmersion.plugin.api.Http
import java.util.Locale
import java.util.regex.Pattern

final case class InvenioRecord(files: Http.Url)

object InvenioRecord:
  def of(locator: RepositoryLanding.Locator, repositories: RepositoryLanding.Word): Option[InvenioRecord] =
    val repository = """(?i)^https?://([a-z0-9.-]+)$""".r
    repositories.plain
      .split(",")
      .toVector
      .flatMap { entry =>
        entry.split("=", 2).toList.map(_.trim.toLowerCase(Locale.ROOT).stripSuffix("/")) match
          case base :: prefix :: Nil if prefix.matches("10\\.[0-9]+") =>
            repository.findFirstMatchIn(base).flatMap(found => Option(found.group(1))).toVector.flatMap { host =>
              val record = "([a-z0-9]+(?:-[a-z0-9]+)+)"
              val url =
                (s"(?i)^https?://(?:www\\.)?${Pattern.quote(host)}(?:/(?:records|api/records)/|:)" + record +
                  "(?=$|[/?#])").r
              val doi = (s"(?i)^(?:https?://(?:dx\\.)?doi\\.org/)?${Pattern.quote(prefix)}/" + record + "$").r
              url
                .findFirstMatchIn(locator.plain.trim)
                .orElse(doi.findFirstMatchIn(locator.plain.trim))
                .flatMap(found => Option(found.group(1)))
                .map(id => InvenioRecord(Http.Url.of(s"$base/api/records/${id.toLowerCase(Locale.ROOT)}/files")))
                .toVector
            }
          case _ => Vector.empty
      }
      .headOption

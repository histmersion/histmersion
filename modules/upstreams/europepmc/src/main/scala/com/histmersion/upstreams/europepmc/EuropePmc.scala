package com.histmersion.upstreams.europepmc

import com.histmersion.plugin.api.{Http, Plugin, SourceFetcher}
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

final class EuropePmc(base: EuropePmc.Base, http: Http):
  def hit(doi: SourceFetcher.Work.Doi): Either[Plugin.Failure, Option[Hit]] =
    val query = URLEncoder.encode(s"DOI:\"${doi.plain}\"", StandardCharsets.UTF_8)
    http
      .get(Http.Url.of(s"${base.root}/search?query=$query&resultType=core&format=json&pageSize=5"), Vector.empty)
      .flatMap(answer => Hit.read(doi, answer.body))

object EuropePmc:
  type Base = Base.T
  object Base extends Plugin.Value[String]:
    extension (base: Base) private[EuropePmc] def root: String = base.plain.stripSuffix("/")

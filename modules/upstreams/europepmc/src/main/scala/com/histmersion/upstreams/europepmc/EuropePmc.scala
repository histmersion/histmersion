package com.histmersion
package upstreams.europepmc

import plugin.api.Text
import plugin.api.{Http, Plugin, SourceFetcher}

import scala.language.experimental.captureChecking

final class EuropePmc(base: EuropePmc.Base, http: Http^):
  def hit(doi: SourceFetcher.Work.Doi): Either[Plugin.Failure, Option[Hit]] =
    val query = Text.form(s"DOI:\"${doi.plain}\"")
    http
      .get(Http.Url.of(s"${base.root}/search?query=$query&resultType=core&format=json&pageSize=5"), Vector.empty)
      .flatMap(answer => Hit.read(doi, answer.body))

object EuropePmc:
  type Base = Base.T
  object Base extends Plugin.Value[String]:
    extension (base: Base) private[EuropePmc] def root: String = base.plain.stripSuffix("/")

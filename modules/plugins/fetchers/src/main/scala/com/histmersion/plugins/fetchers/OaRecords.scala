package com.histmersion
package plugins.fetchers
import com.histmersion.util.json.RawJson
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.JsonCodec.given
import hearth.kindlings.jsoniterjson.Json

import com.histmersion.upstreams.http.json
import com.histmersion.upstreams.openalex.OpenAlexCrossref
import com.histmersion.upstreams.landing.RepositoryLanding
import com.histmersion.upstreams.settings.UpstreamSettings
import com.histmersion.upstreams.http.Url
import com.histmersion.plugin.Plugin
import com.histmersion.lint.{tolerated, LintRule}

final class OaRecords(
    val doi: OaRecords.Doi,
    cfg: UpstreamSettings,
    http: Plugin.Http,
    openalexClient: OpenAlexCrossref,
    log: Plugin.Log
):
  lazy val openalex: Option[Json] = openalexClient.raw(doi).toOption

  lazy val datacite: Option[Plugin.Http.Url] = OaRecords.dataciteUrl(cfg, http, log, doi)

  lazy val handle: Option[Plugin.Http.Url] = OaRecords.handleUrl(cfg, http, log, doi)

object OaRecords:
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type Doi = plugin.Doi
  val Doi: plugin.Doi.type = plugin.Doi

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def handleUrl(cfg: UpstreamSettings, http: Plugin.Http, log: Plugin.Log, doi: Doi): Option[Plugin.Http.Url] =
    http.json(
      Url(
        RepositoryLanding.Candidate.Url(cfg.doiHandles.url.value),
        Url.UrlPath(s"/${doi.value}"),
        "type" -> "URL"
      ).value
    ) match
      case Right(j) => RepositoryLanding.handleUrl(j).map(u => Plugin.Http.Url(u.value))
      case Left(e)  =>
        log.info(Plugin.Log.Line(s"doi handles: no URL for ${doi.value} ($e)")); None

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def dataciteUrl(cfg: UpstreamSettings, http: Plugin.Http, log: Plugin.Log, doi: Doi): Option[Plugin.Http.Url] =
    http.json(
      Url(RepositoryLanding.Candidate.Url(cfg.datacite.url.value), Url.UrlPath(s"/dois/${doi.value}")).value
    ) match
      case Right(j) => RepositoryLanding.dataciteUrl(j).map(u => Plugin.Http.Url(u.value))
      case Left(e)  =>
        log.info(Plugin.Log.Line(s"datacite: no record for ${doi.value} ($e)")); None

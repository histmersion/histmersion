package com.histmersion
package plugins.fetchers
import com.histmersion.util.problem.Text.sentence
import com.histmersion.util.json.RawJson
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.JsonCodec.given
import hearth.kindlings.jsoniterjson.Json
import com.histmersion.util.problem.Problem

import com.histmersion.plugin.{Fetch, FetchedFile, SourceFetcher, UpstreamQuota, WorkKey}
import com.histmersion.upstreams.http.json
import com.histmersion.upstreams.parse.AcquireParse
import com.histmersion.upstreams.PageSize
import com.histmersion.upstreams.core.{CoreApi, CoreFailure}
import com.histmersion.upstreams.openalex.OpenAlexCrossref
import com.histmersion.upstreams.landing.{InvenioRecord, RepositoryLanding}
import com.histmersion.upstreams.settings.UpstreamSettings
import com.histmersion.upstreams.http.Url
import com.histmersion.plugin.Plugin
import com.histmersion.plugin.Access
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final class OpenAccess(cfg: UpstreamSettings, client: () => Plugin.Http, log: Plugin.Log):

  private def http: Plugin.Http = client()
  private def downloads = Downloads(http)
  private lazy val openalexClient = OpenAlexCrossref(cfg, http, log)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def records(ctx: Fetch.Context, doi: OaRecords.Doi): OaRecords =
    ctx.memo(Fetch.Context.MemoKey(s"oa:records:$doi"))(OaRecords(doi, cfg, http, openalexClient, ctx.log))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def unpaywallRecord(
      ctx: Fetch.Context,
      doi: OaRecords.Doi,
      email: Option[UnpaywallConfig.ContactEmail]
  ): Option[Either[Problem, Json]] =
    email.map(e =>
      ctx.memo(Fetch.Context.MemoKey(s"oa:unpaywall:$e:$doi"))(
        http
          .json(
            Url(
              RepositoryLanding.Candidate.Url(cfg.unpaywall.url.value),
              Url.UrlPath(s"/$doi"),
              "email" -> e.value
            ).value
          )
      )
    )

  def unpaywall(email: Option[UnpaywallConfig.ContactEmail]): SourceFetcher =
    ByDoi(
      ByDoi.Step("unpaywall"),
      (ctx, d) =>
        unpaywallRecord(ctx, d, email) match
          case None =>
            Iterator(
              Fetch.Miss(
                Fetch.Absence.Unconfigured,
                Problem.Config.Setting(
                  Problem.SettingKey("histmersion.plugins.oa-unpaywall.contact-email"),
                  Problem.Config.Fault.Empty
                )
              )
            )
          case Some(Left(e))       => Iterator(Fetch.failed(e))
          case Some(Right(record)) => unpaywallPdf(ctx, record)
    )

  def core(key: Option[OpenAccess.CoreKey], quota: UpstreamQuota): SourceFetcher = new SourceFetcher:
    val access = Access.Open
    def fetch(work: WorkKey, ctx: Fetch.Context): Fetch =
      work.doi
        .map(d => d)
        .fold[Fetch](ByDoi.noIdentifier(Problem.Field("doi")))(corePdf(ctx, _, key, quota))

  val openalex: SourceFetcher = ByDoi(ByDoi.Step("openalex"), (ctx, d) => openalexOa(ctx, records(ctx, d)))

  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def landing(unpaywallEmail: Option[UnpaywallConfig.ContactEmail]): SourceFetcher = ByDoi(
    ByDoi.Step("landing"),
    (ctx, d) =>
      landingPdf(
        ctx,
        records(ctx, d),
        Option
          .when(ctx.registered(OpenAccess.Unpaywall))(unpaywallEmail)
          .flatMap(e => unpaywallRecord(ctx, d, e).flatMap(_.toOption)),
        ctx.registered(OpenAccess.OpenAlex)
      )
  )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def unpaywallPdf(ctx: Fetch.Context, record: Json): Iterator[Fetch] =
    AcquireParse
      .unpaywall(record)
      ._1
      .iterator
      .map(u => downloads.pdf(ctx.log, FetchedFile.Source("unpaywall"), Plugin.Http.Url(u.value)))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def corePdf(
      ctx: Fetch.Context,
      doi: OaRecords.Doi,
      key: Option[OpenAccess.CoreKey],
      quota: UpstreamQuota
  ): Fetch =
    key.fold[Fetch](
      Fetch.Miss(
        Fetch.Absence.Unconfigured,
        Problem.Config.Setting(Problem.SettingKey("histmersion.plugins.oa-core.api-key"), Problem.Config.Fault.Empty)
      )
    ) { key =>
      CoreApi(cfg.core, http, quota).searchWorks(
        CoreApi.SearchWorksKey(key.value),
        CoreApi.SearchWorksQuery(s"""doi:"$doi""""),
        PageSize(1),
        OpenAccess.Lookup
      ) match
        case Left(skip @ CoreFailure.Skipped(_)) => Fetch.Miss(Fetch.Absence.RateLimited, skip.message)
        case Left(CoreFailure.Failed(why))       =>
          ctx.log.info(Plugin.Log.Line(s"CORE lookup failed (${why.sentence})"))
          Fetch.failed(why)
        case Right(json) =>
          val api = CoreApi(cfg.core, http, quota)
          def viaApi(id: CoreApi.OutputId): Fetch =
            api.downloadOutput(CoreApi.SearchWorksKey(key.value), id, OpenAccess.Download) match
              case Left(skip @ CoreFailure.Skipped(_)) => Fetch.Miss(Fetch.Absence.RateLimited, skip.message)
              case Left(CoreFailure.Failed(why))       =>
                ctx.log.info(Plugin.Log.Line(s"CORE output $id: no download (${why.sentence})"))
                Fetch.failed(why)
              case Right(body) if Downloads.looksLikePdf(FetchedFile.Bytes(body.value)) =>
                Fetch.Found(
                  FetchedFile(
                    FetchedFile.Source("core"),
                    Some(FetchedFile.Url(id.downloadUrl(cfg.core.url).value)),
                    FetchedFile.Bytes(body.value),
                    FetchedFile.Extension("pdf")
                  )
                )
              case Right(body) =>
                ctx.log.info(Plugin.Log.Line(s"CORE output $id: ${body.value.length} bytes that are not a PDF"))
                Downloads.NotPdf
          Fetch.firstFound(
            AcquireParse
              .coreDownloadUrls(json)
              .iterator
              .map(u => downloads.pdf(ctx.log, FetchedFile.Source("core"), Plugin.Http.Url(u.value))) ++
              AcquireParse.coreOutputIds(json).iterator.take(cfg.core.apiDownloads.atMost).map(viaApi),
            ByDoi.notHeld(Problem.Raw(s"$doi"))
          )
    }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def openalexOa(ctx: Fetch.Context, r: OaRecords): Iterator[Fetch] =
    r.openalex.iterator
      .flatMap(AcquireParse.openalexPdfUrls)
      .map(u => downloads.pdf(ctx.log, FetchedFile.Source("openalex"), Plugin.Http.Url(u.value)))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def landingPdf(
      ctx: Fetch.Context,
      r: OaRecords,
      unpaywall: => Option[Json],
      openalex: Boolean
  ): Iterator[Fetch] =
    if !cfg.landing.enabled.value then
      Iterator(
        Fetch.Miss(
          Fetch.Absence.Unconfigured,
          Problem.Refused.Disabled(
            Problem.Refused.Feature("landing pages"),
            Problem.SettingKey("histmersion.acquire.landing.enabled"),
            None,
            None
          )
        )
      )
    else
      val rules = cfg.landing.rules
      val doiUrl = s"https://doi.org/${r.doi}"
      def invenioRecord(url: RepositoryLanding.Candidate.Url): Option[InvenioRecord] =
        InvenioRecord.of(InvenioRecord.Locator(url.value), cfg.landing.invenioRepositories.repositories)
      def asRecord(c: RepositoryLanding.Candidate): RepositoryLanding.Candidate =
        invenioRecord(c.url).fold(c)(record =>
          RepositoryLanding.Candidate(
            record.filesUrl,
            RepositoryLanding.Candidate.Repository(true),
            RepositoryLanding.Candidate.Publisher(false),
            c.open
          )
        )
      val indexed = RepositoryLanding.distinct(
        (Option
          .when(
            RepositoryLanding.zenodoRecordId(RepositoryLanding.ZenodoLocator(r.doi.value)).isDefined ||
              invenioRecord(RepositoryLanding.Candidate.Url(doiUrl)).isDefined
          )(
            RepositoryLanding
              .Candidate(RepositoryLanding.Candidate.Url(doiUrl), RepositoryLanding.Candidate.Repository(true))
          )
          .toList ++
          unpaywall.toList.flatMap(RepositoryLanding.unpaywallCandidates) ++
          (if openalex then r.openalex.toList else Nil).flatMap(RepositoryLanding.openalexCandidates))
          .map(asRecord)
      )
      def viaDoi(c: RepositoryLanding.Candidate): LazyList[RepositoryLanding.Candidate] =
        val isDoi = RepositoryLanding.host(c.url).exists(h => h.value == "doi.org" || h.value == "dx.doi.org")
        if !isDoi || RepositoryLanding.zenodoRecordId(RepositoryLanding.ZenodoLocator(c.url.value)).isDefined then
          LazyList(c)
        else
          val d = OaRecords.Doi(c.url.value.replaceFirst("(?i)^https?://(dx\\.)?doi\\.org/", ""))
          val own = d.value.equalsIgnoreCase(r.doi.value)
          def viaHandle = Option
            .when(c.open.value)(
              (if own then r.handle.map(h => RepositoryLanding.Candidate.Url(h.value))
               else OaRecords.handleUrl(cfg, http, ctx.log, d).map(u => RepositoryLanding.Candidate.Url(u.value)))
            )
            .flatten
            .filter(u => RepositoryLanding.host(u).exists(rules.oaPublisher))
          LazyList.from(
            (if own then r.datacite.map(u => RepositoryLanding.Candidate.Url(u.value))
             else OaRecords.dataciteUrl(cfg, http, ctx.log, d).map(u => RepositoryLanding.Candidate.Url(u.value)))
              .orElse(viaHandle)
              .map(RepositoryLanding.Candidate(_, c.repository, c.publisher, c.open))
          )
      val pages = (LazyList.from(indexed).flatMap(viaDoi) ++
        LazyList(()).flatMap(_ =>
          LazyList.from(
            r.datacite.map(u =>
              RepositoryLanding.Candidate(
                RepositoryLanding.Candidate.Url(u.value),
                RepositoryLanding.Candidate.Repository(false)
              )
            )
          )
        ))
        .scanLeft((Set.empty[RepositoryLanding.Candidate.Url], Option.empty[RepositoryLanding.Candidate])) {
          case ((seen, _), c) =>
            if seen(c.url) then (seen, None) else (seen + c.url, Some(c))
        }
        .flatMap(_._2)
        .filter(c =>
          RepositoryLanding.zenodoRecordId(RepositoryLanding.ZenodoLocator(c.url.value)).isDefined ||
            invenioRecord(c.url).isDefined || !publisherPage(ctx, c, rules)
        )
        .take(math.max(0, cfg.landing.maxPages.value))
      pages.iterator.map(resolvePage(ctx, _, rules))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def publisherPage(
      ctx: Fetch.Context,
      c: RepositoryLanding.Candidate,
      rules: RepositoryLanding.Rules
  ): Boolean =
    val no = !RepositoryLanding.oaPublisherPage(c, rules) &&
      (c.publisher.value || RepositoryLanding.host(c.url).exists(rules.denied))
    if no then ctx.log.info(Plugin.Log.Line(s"landing: ${c.url} is a publisher's page — not read"))
    no

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def resolvePage(
      ctx: Fetch.Context,
      c: RepositoryLanding.Candidate,
      rules: RepositoryLanding.Rules
  ): Fetch =
    val none = Downloads.NoPage
    val invenio =
      InvenioRecord.of(InvenioRecord.Locator(c.url.value), cfg.landing.invenioRepositories.repositories)
    (RepositoryLanding.zenodoRecordId(RepositoryLanding.ZenodoLocator(c.url.value)), invenio) match
      case (Some(id), _) =>
        recordFiles(
          ctx,
          FetchedFile.Source("zenodo"),
          Url(RepositoryLanding.Candidate.Url(cfg.zenodo.url.value), Url.UrlPath(s"/api/records/$id")).value,
          RepositoryLanding.zenodoFiles,
          none
        )
      case (None, Some(record)) =>
        recordFiles(ctx, FetchedFile.Source("repository"), record.filesUrl.value, RepositoryLanding.invenioFiles, none)
      case (None, None) if publisherPage(ctx, c, rules) => none
      case (None, None)                                 =>
        val oaPub = RepositoryLanding.oaPublisherPage(c, rules)
        val source = FetchedFile.Source(if oaPub then "publisher" else "repository")
        http.get(Plugin.Http.Url(c.url.value)) match
          case Left(e) =>
            ctx.log.info(Plugin.Log.Line(s"landing: ${c.url} failed (${e.sentence})")); Fetch.failed(e)
          case Right(b) if Downloads.looksLikePdf(FetchedFile.Bytes(b.value)) =>
            Fetch.Found(
              FetchedFile(
                source,
                Some(FetchedFile.Url(c.url.value)),
                FetchedFile.Bytes(b.value),
                FetchedFile.Extension("pdf")
              )
            )
          case Right(b) if !RepositoryLanding.looksLikeHtml(RepositoryLanding.PageBytes(b.value)) =>
            ctx.log.info(Plugin.Log.Line(s"landing: ${c.url} is neither a PDF nor a page — skipping")); none
          case Right(b) =>
            val html = String(b.value, "UTF-8")
            val pdfs = RepositoryLanding.pdfsOf(
              c.url,
              c.repository,
              RepositoryLanding.Html(html),
              rules,
              RepositoryLanding.Candidate.Publisher(oaPub)
            )
            if pdfs.isEmpty then
              val why = if oaPub then "names no PDF on its own hosts"
              else if RepositoryLanding.isRepository(c.url, c.repository, RepositoryLanding.Html(html), rules) then
                "names no citation_pdf_url"
              else "is not a repository's page"
              ctx.log.info(Plugin.Log.Line(s"landing: ${c.url} $why — skipping"))
            Fetch.firstFound(pdfs.iterator.map(u => downloads.pdf(ctx.log, source, Plugin.Http.Url(u.value))), none)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def recordFiles(
      ctx: Fetch.Context,
      source: FetchedFile.Source,
      api: String,
      files: Json => List[RepositoryLanding.ZenodoFile],
      none: Fetch
  ): Fetch =
    http.json(api) match
      case Left(e) =>
        ctx.log.info(Plugin.Log.Line(s"$source: record $api failed (${e.sentence})")); Fetch.failed(e)
      case Right(j) =>
        val listed = files(j)
        if listed.isEmpty then ctx.log.info(Plugin.Log.Line(s"$source: record $api has no open PDF"))
        Fetch.firstFound(
          listed.iterator
            .map { f =>
              downloads.pdf(ctx.log, source, Plugin.Http.Url(f.url.value)) match
                case Fetch.Found(got) if !f.md5.forall(m => Downloads.md5(got.bytes).forall(_ == m)) =>
                  ctx.log.warn(
                    Plugin.Log.Line(s"$source: ${f.url} does not match the MD5 its record gives — skipping")
                  )
                  Downloads.NotPdf
                case other => other
            },
          none
        )

object OpenAccess:
  type CoreKey = CoreKey.T
  object CoreKey extends Newtype[String, Pure]

  val Unpaywall: Fetch.Context.RegisteredPluginId = Fetch.Context.RegisteredPluginId("oa-unpaywall")
  val OpenAlex: Fetch.Context.RegisteredPluginId = Fetch.Context.RegisteredPluginId("oa-openalex")

  val Lookup: UpstreamQuota.TakePurpose = UpstreamQuota.TakePurpose("lookup")
  val Download: UpstreamQuota.TakePurpose = UpstreamQuota.TakePurpose("download")

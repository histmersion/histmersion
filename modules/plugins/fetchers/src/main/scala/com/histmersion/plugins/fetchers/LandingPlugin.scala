package com.histmersion.plugins.fetchers

import scala.language.experimental.captureChecking
import com.histmersion.plugin.api.Text
import com.histmersion.plugin.api.{Http, Log, Plugin, Registry, Settings, SourceFetcher}
import com.histmersion.upstreams.landing.{InvenioRecord, RepositoryLanding}
import com.histmersion.upstreams.openalex.OpenAlex
import com.histmersion.upstreams.unpaywall.Unpaywall
import scala.annotation.tailrec

final class LandingPlugin extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("oa-landing"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    LandingPlugin.Configuration
      .read(settings)
      .flatMap(configuration =>
        context.sourceFetchers.add(Registry.Id("landing"), LandingPlugin.Locations(configuration, context.http))
      )

object LandingPlugin:
  final case class Configuration(
      enabled: Settings.Flag,
      maxPages: Settings.Number,
      maxHead: RepositoryLanding.Limit,
      openAlex: Http.Url,
      unpaywall: Http.Url,
      datacite: Http.Url,
      handles: Http.Url,
      zenodo: Http.Url,
      contact: Option[Settings.Text],
      unpaywallContact: Option[Settings.Text],
      repositories: Option[RepositoryLanding.Word],
      rules: RepositoryLanding.Rules
  )

  object Configuration:
    def read(settings: Settings): Either[Plugin.Failure, Configuration] =
      for
        enabled <- settings.flag(Settings.Key("acquire.landing.enabled"))
        maxPages <- settings.number(Settings.Key("acquire.landing.max-pages"))
        head <- settings.number(Settings.Key("acquire.landing.max-head-bytes"))
        maxHead <- head
          .filter(number => number.plain > 0L && number.plain <= Int.MaxValue.toLong)
          .toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("acquire.landing.max-head-bytes")))
        openAlex <- url(settings, Settings.Key("acquire.openalex.url"))
        unpaywall <- url(settings, Settings.Key("acquire.unpaywall.url"))
        datacite <- url(settings, Settings.Key("acquire.datacite.url"))
        handles <- url(settings, Settings.Key("acquire.doi-handles.url"))
        zenodo <- url(settings, Settings.Key("acquire.zenodo.url"))
        contact <- settings.text(Settings.Key("acquire.contact-email"))
        own <- settings.text(Settings.Key("plugins.oa-unpaywall.contact-email"))
        allowed <- listed(settings, Settings.Key("acquire.landing.allow-hosts"))
        denied <- listed(settings, Settings.Key("acquire.landing.deny-hosts"))
        extra <- listed(settings, Settings.Key("acquire.landing.deny-hosts-extra"))
        academic <- listed(settings, Settings.Key("acquire.landing.academic-host-words"))
        generators <- listed(settings, Settings.Key("acquire.landing.generators"))
        denyGenerators <- listed(settings, Settings.Key("acquire.landing.deny-generators"))
        denyWords <- listed(settings, Settings.Key("acquire.landing.deny-host-words"))
        publishers <- listed(settings, Settings.Key("acquire.landing.oa-publisher-hosts"))
        repositories <- settings.text(Settings.Key("acquire.landing.invenio-repositories"))
      yield Configuration(
        enabled.getOrElse(Settings.Flag(true)),
        maxPages.getOrElse(Settings.Number(4L)),
        RepositoryLanding.Limit.of(maxHead.plain.toInt),
        openAlex = openAlex,
        unpaywall = unpaywall,
        datacite = datacite,
        handles = handles,
        zenodo = zenodo,
        contact = contact.filter(_.plain.trim.nonEmpty),
        unpaywallContact = own.filter(_.plain.trim.nonEmpty).orElse(contact.filter(_.plain.trim.nonEmpty)),
        repositories.map(text => RepositoryLanding.Word.of(text.plain)),
        RepositoryLanding.Rules(
          allowHosts = allowed.map(word => RepositoryLanding.Host.of(word.plain)),
          denyHosts = (denied ++ extra).distinct.map(word => RepositoryLanding.Host.of(word.plain)),
          academicWords = academic,
          generators = generators,
          denyGenerators = denyGenerators,
          denyWords = denyWords,
          publisherHosts = publishers.map(word => RepositoryLanding.Host.of(word.plain))
        )
      )

    private def url(settings: Settings, key: Settings.Key): Either[Plugin.Failure, Http.Url] =
      settings
        .text(key)
        .flatMap(
          _.filter(_.plain.trim.nonEmpty)
            .map(text => Http.Url.of(text.plain.stripSuffix("/")))
            .toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.of(key.plain)))
        )

    private def listed(settings: Settings, key: Settings.Key): Either[Plugin.Failure, Vector[RepositoryLanding.Word]] =
      settings.text(key).map(_.toVector.flatMap(text => RepositoryLanding.words(RepositoryLanding.Word.of(text.plain))))

  final class Locations(configuration: Configuration, http: Http^) extends SourceFetcher:
    private val landing = RepositoryLanding(configuration.rules, configuration.maxHead)
    private val openAlex = OpenAlex(
      OpenAlex.Base.of(configuration.openAlex.plain),
      configuration.contact.map(text => OpenAlex.Contact.of(text.plain.trim)),
      http
    )
    private val unpaywall = configuration.unpaywallContact.map(text =>
      Unpaywall(Unpaywall.Base.of(configuration.unpaywall.plain), Unpaywall.Contact.of(text.plain.trim), http)
    )

    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context^): SourceFetcher.Fetched^{this, context} =
      work.doi match
        case None => Downloads.noIdentifier(Plugin.Failure.Field("doi"))
        case Some(_) if configuration.enabled == Settings.Flag(literal = false) => missing
        case Some(doi)                                                          =>
          val special = RepositoryLanding
            .zenodoId(RepositoryLanding.Locator.of(doi.plain))
            .map(id => Http.Url.of(s"${configuration.zenodo.plain}/api/records/${id.plain}"))
          val knownInvenio = invenio(RepositoryLanding.Locator.of(doi.plain))
          val limit = configuration.maxPages.plain.max(0L).min(Int.MaxValue.toLong).toInt
          if limit == 0 then missing
          else
            val initial = special match
              case Some(api) => record(api, context, RepositoryLanding.zenodoFiles)
              case None      =>
                knownInvenio.fold[Either[Plugin.Failure, Vector[SourceFetcher.Copy]]](Right(Vector.empty))(record =>
                  files(record.files, context)
                )
            val spent = if special.isDefined || knownInvenio.isDefined then 1 else 0
            val indexed = indexedPages(doi, context)
            val seen = (special.toVector ++ knownInvenio.toVector.map(_.files)).toSet
            val resolved = collect(
              indexed.toList,
              context,
              limit - spent,
              seen,
              initial.getOrElse(Vector.empty),
              initial.left.toOption
            )
            if resolved.remaining <= 0 then completed(resolved)
            else
              SourceFetcher.Fetched.AfterCopies(
                resolved.copies,
                new SourceFetcher.Fallback:
                  def fetch(resumed: SourceFetcher.Context^): SourceFetcher.Fetched^{this, resumed} =
                    val fallback = datacite(doi, resumed).toVector.map(url =>
                      RepositoryLanding
                        .Candidate(url, RepositoryLanding.Kind.Unknown, RepositoryLanding.Openness.Unknown)
                    )
                    completed(
                      collect(
                        fallback.toList,
                        resumed,
                        resolved.remaining,
                        resolved.seen,
                        Vector.empty,
                        resolved.failure
                      )
                    )
              )

    private def indexedPages(
        doi: SourceFetcher.Work.Doi,
        context: SourceFetcher.Context^
    ): Vector[RepositoryLanding.Candidate] =
      val unpaid = if context.registered.contains(Plugin.Info.Id("oa-unpaywall")) then
        unpaywall.toVector.flatMap(client =>
          client
            .record(doi, context.memo)
            .flatMap(answer => RepositoryLanding.unpaywall(answer.body))
            .getOrElse(Vector.empty)
        )
      else Vector.empty
      val alex = if context.registered.contains(Plugin.Info.Id("oa-openalex")) then
        openAlex
          .record(doi, context.memo)
          .flatMap(answer => RepositoryLanding.openAlex(answer.body))
          .getOrElse(Vector.empty)
      else Vector.empty
      RepositoryLanding.distinct(unpaid ++ alex)

    @tailrec private def collect(
        waiting: List[RepositoryLanding.Candidate],
        context: SourceFetcher.Context^,
        remaining: Int,
        seen: Set[Http.Url],
        copies: Vector[SourceFetcher.Copy],
        failure: Option[Plugin.Failure]
    ): Resolved = waiting match
      case _ if remaining <= 0 => Resolved(copies, remaining, seen, failure)
      case Nil                 => Resolved(copies, remaining, seen, failure)
      case candidate :: later  =>
        resolved(candidate, context) match
          case Some(target)
              if !seen
                .contains(target.candidate.url) && (target.record.isDefined || landing.admitted(target.candidate)) =>
            val found = pageCopies(target, context)
            collect(
              later,
              context,
              remaining - 1,
              seen + target.candidate.url,
              copies ++ found.getOrElse(Vector.empty),
              strongest(previous = failure, next = found.left.toOption)
            )
          case _ => collect(later, context, remaining, seen, copies, failure)

    private def resolved(
        candidate: RepositoryLanding.Candidate,
        context: SourceFetcher.Context^
    ): Option[Target] =
      catalogue(candidate).orElse(viaDoi(candidate, context).map(page => catalogue(page).getOrElse(Target(page, None))))

    private def catalogue(candidate: RepositoryLanding.Candidate): Option[Target] =
      val locator = RepositoryLanding.Locator.of(candidate.url.plain)
      RepositoryLanding
        .zenodoId(locator)
        .map { id =>
          val url = Http.Url.of(s"${configuration.zenodo.plain}/api/records/${id.plain}")
          Target(
            RepositoryLanding.Candidate(url, RepositoryLanding.Kind.Repository, candidate.open),
            Some(Target.Record.Zenodo)
          )
        }
        .orElse(
          invenio(locator).map(record =>
            Target(
              RepositoryLanding.Candidate(record.files, RepositoryLanding.Kind.Repository, candidate.open),
              Some(Target.Record.Invenio)
            )
          )
        )

    private def viaDoi(
        candidate: RepositoryLanding.Candidate,
        context: SourceFetcher.Context^
    ): Option[RepositoryLanding.Candidate] =
      RepositoryLanding.host(candidate.url) match
        case Some(host) if host == RepositoryLanding.Host("doi.org") || host == RepositoryLanding.Host("dx.doi.org") =>
          RepositoryLanding.zenodoId(RepositoryLanding.Locator.of(candidate.url.plain)) match
            case Some(_) => Some(candidate)
            case None    =>
              val doi =
                SourceFetcher.Work.Doi.of(candidate.url.plain.replaceFirst("(?i)^https?://(?:dx\\.)?doi\\.org/", ""))
              val through = datacite(doi, context).orElse(
                Option
                  .when(candidate.open == RepositoryLanding.Openness.Open)(handle(doi, context))
                  .flatten
                  .filter(url => RepositoryLanding.host(url).exists(configuration.rules.publisher))
              )
              through.map(url => RepositoryLanding.Candidate(url, candidate.kind, candidate.open))
        case _ => Some(candidate)

    private def pageCopies(
        target: Target,
        context: SourceFetcher.Context^
    ): Either[Plugin.Failure, Vector[SourceFetcher.Copy]] =
      target.record match
        case Some(Target.Record.Zenodo)  => record(target.candidate.url, context, RepositoryLanding.zenodoFiles)
        case Some(Target.Record.Invenio) => files(target.candidate.url, context)
        case None                        => htmlCopies(target.candidate, context)

    private def htmlCopies(
        candidate: RepositoryLanding.Candidate,
        context: SourceFetcher.Context^
    ): Either[Plugin.Failure, Vector[SourceFetcher.Copy]] =
      context.pages.read(candidate.url) match
        case Left(failure) =>
          context.log.info(Log.Line.of(s"landing: ${candidate.url.plain} could not be read"))
          Left(failure)
        case Right(page) =>
          val at = RepositoryLanding.Candidate(page.url, candidate.kind, candidate.open)
          if !landing.admitted(at) then Right(Vector.empty)
          else if pdf(page.answer.body) then
            Right(
              Vector(
                SourceFetcher.Copy(
                  SourceFetcher.File.Source.of(if landing.publisher(at) then "publisher" else "repository"),
                  SourceFetcher.File.Url.of(page.url.plain),
                  SourceFetcher.File.Extension("pdf"),
                  None
                )
              )
            )
          else Right(landing.pdfs(at, page.answer.body))

    private def invenio(locator: RepositoryLanding.Locator): Option[InvenioRecord] =
      configuration.repositories.flatMap(repositories => InvenioRecord.of(locator, repositories))

    private def files(
        url: Http.Url,
        context: SourceFetcher.Context^
    ): Either[Plugin.Failure, Vector[SourceFetcher.Copy]] =
      context.pages.read(url).flatMap(page => RepositoryLanding.invenioFiles(page.answer.body))

    private def record(
        url: Http.Url,
        context: SourceFetcher.Context^,
        parse: Http.Answer.Body => Either[Plugin.Failure, Vector[SourceFetcher.Copy]]
    ): Either[Plugin.Failure, Vector[SourceFetcher.Copy]] =
      context.memo(url)(http.get(url, Vector.empty)).flatMap(answer => parse(answer.body))

    private def datacite(doi: SourceFetcher.Work.Doi, context: SourceFetcher.Context^): Option[Http.Url] =
      val url = Http.Url.of(s"${configuration.datacite.plain}/dois/${path(doi)}")
      context.memo(url)(http.get(url, Vector.empty)).toOption.flatMap(answer => RepositoryLanding.datacite(answer.body))

    private def handle(doi: SourceFetcher.Work.Doi, context: SourceFetcher.Context^): Option[Http.Url] =
      val url = Http.Url.of(s"${configuration.handles.plain}/${path(doi)}?type=URL")
      context.memo(url)(http.get(url, Vector.empty)).toOption.flatMap(answer => RepositoryLanding.handle(answer.body))

    private def path(doi: SourceFetcher.Work.Doi): String =
      Text.form(doi.plain.trim).replace("%2F", "/").replace("+", "%20")

    private def pdf(body: Http.Answer.Body): Boolean =
      body.plain.length > 1024 && Text
        .latin1(body.plain, limit = 1024)
        .contains("%PDF")

    private def completed(resolved: Resolved): SourceFetcher.Fetched =
      if resolved.copies.nonEmpty then SourceFetcher.Fetched.Elsewhere(resolved.copies)
      else resolved.failure.fold(missing)(Downloads.failed)

    private def strongest(previous: Option[Plugin.Failure], next: Option[Plugin.Failure]): Option[Plugin.Failure] =
      (previous, next) match
        case (Some(before), Some(after)) => Some(if weight(before) >= weight(after) then before else after)
        case _                           => previous.orElse(next)

    private def weight(failure: Plugin.Failure): Int = failure match
      case Plugin.Failure.Refused(_)                                                                => 2
      case Plugin.Failure.Unreachable | Plugin.Failure.RateLimited(_, _) | Plugin.Failure.Broken(_) => 1
      case Plugin.Failure.NotFound | Plugin.Failure.Invalid(_)                                      => 0

    private def missing: SourceFetcher.Fetched =
      SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)

  final private case class Resolved(
      copies: Vector[SourceFetcher.Copy],
      remaining: Int,
      seen: Set[Http.Url],
      failure: Option[Plugin.Failure]
  )

  final private case class Target(candidate: RepositoryLanding.Candidate, record: Option[Target.Record])

  private object Target:
    enum Record:
      case Zenodo, Invenio

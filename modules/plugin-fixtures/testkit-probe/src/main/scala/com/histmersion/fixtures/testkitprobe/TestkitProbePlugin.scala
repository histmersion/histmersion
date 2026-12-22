package com.histmersion
package fixtures.testkitprobe

import plugin.api.{
  Credential,
  Http,
  Log,
  MediaItem,
  Pacing,
  Plugin,
  Registry,
  SecretVault,
  Settings,
  SourceFetcher,
  UpstreamBudget
}

final class TestkitProbePlugin extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("testkit-probe"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context): Either[Plugin.Failure, Unit] =
    for
      loud <- settings.flag(Settings.Key("loud"))
      write <- settings.flag(Settings.Key("write-back"))
      entry <- TestkitProbePlugin.url(settings, Settings.Key("entry-url"))
      other <- TestkitProbePlugin.url(settings, Settings.Key("other-url"))
      pdf <- TestkitProbePlugin.url(settings, Settings.Key("pdf-url"))
      memoUrl <- TestkitProbePlugin.url(settings, Settings.Key("memo-url"))
      pace <- settings
        .number(Settings.Key("pace-millis"))
        .flatMap(_.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("pace-millis"))))
      catalogueUrl <- TestkitProbePlugin.url(settings, Settings.Key("catalogue-url"))
      catalogueOther <- TestkitProbePlugin.url(settings, Settings.Key("catalogue-ungranted-url"))
      gazetteerUrl <- TestkitProbePlugin.url(settings, Settings.Key("gazetteer-url"))
      mediaPage <- TestkitProbePlugin.url(settings, Settings.Key("media-page-url"))
      mediaImage <- TestkitProbePlugin.url(settings, Settings.Key("media-image-url"))
      credential <- settings.credential(Settings.Key("api-key"))
      _ = context.log.info(if loud.contains(Settings.Flag(literal = true)) then Log.Line("LOUD") else Log.Line("quiet"))
      _ <- context.secretVaults.add(
        Registry.Id("probe"),
        TestkitProbePlugin.Fetching(entry = entry, other = other, context.http)
      )
      _ <- context.sourceFetchers.add(Registry.Id("probe-fetcher"), TestkitProbePlugin.Copies(pdf, context.http))
      _ <- context.sourceFetchers.add(Registry.Id("probe-budget"), TestkitProbePlugin.Metered(entry, context.http))
      _ <- context.sourceFetchers.add(
        Registry.Id("probe-paced"),
        TestkitProbePlugin.Paced(
          entry,
          credential,
          context.http,
          context.pacing,
          Pacing.Interval.of(pace.plain)
        )
      )
      _ <- context.sourceFetchers.add(
        Registry.Id("probe-memo-first"),
        TestkitProbePlugin.Memoized(memoUrl, context.http)
      )
      _ <- context.sourceFetchers.add(
        Registry.Id("probe-memo-second"),
        TestkitProbePlugin.Memoized(memoUrl, context.http)
      )
      _ <- context.sourceCollections.add(
        Registry.Id("probe-collection"),
        CollectionProbe(write.contains(Settings.Flag(literal = true)))
      )
      _ <- context.eventCatalogues.add(
        Registry.Id("probe-catalogue"),
        CatalogueProbe(entry = catalogueUrl, other = catalogueOther, credential = credential)
      )
      _ <- context.gazetteerSources.add(Registry.Id("probe-gazetteer"), GazetteerProbe(gazetteerUrl, credential))
      _ <- context.mediaCollections.add(
        Registry.Id("probe-media"),
        MediaProbe(
          gazetteerUrl,
          MediaItem.PageUrl.of(mediaPage.plain),
          MediaItem.ImageUrl.of(mediaImage.plain),
          credential,
          own = false,
          licences = context.licences
        )
      )
      _ <- context.mediaCollections.add(
        Registry.Id("probe-own-media"),
        MediaProbe(
          gazetteerUrl,
          MediaItem.PageUrl.of(mediaPage.plain),
          MediaItem.ImageUrl.of(mediaImage.plain),
          credential,
          own = true,
          licences = context.licences
        )
      )
    yield ()

object TestkitProbePlugin:
  def url(settings: Settings, key: Settings.Key): Either[Plugin.Failure, Http.Url] =
    settings
      .text(key)
      .flatMap(_.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("url"))))
      .map(text => Http.Url.of(text.plain))

  final class Memoized(base: Http.Url, http: Http) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      if !context.registered.contains(Plugin.Info.Id("testkit-probe")) then
        SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unconfigured, Plugin.Failure.NotFound)
      else
        val url = Http.Url.of(s"${base.plain}/${work.doi.fold("")(_.plain)}")
        val answer = context.memo(url)(http.get(url, Vector.empty))
        SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, answer.fold(identity, _ => Plugin.Failure.NotFound))

  final class Metered(entry: Http.Url, http: Http) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      val budget = context.budgets.budget(UpstreamBudget.Upstream("core"))
      budget.take(UpstreamBudget.Purpose.Lookup) match
        case Left(failure) => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.RateLimited, failure)
        case Right(_)      =>
          val answer = http.get(entry, Vector.empty)
          budget.observe(answer)
          SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, answer.fold(identity, _ => Plugin.Failure.NotFound))

  final class Paced(
      entry: Http.Url,
      credential: Option[Credential],
      http: Http,
      pacing: Pacing,
      interval: Pacing.Interval
  ) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Unauthorised

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      val waited = pacing.await(Pacing.Key("zq.example"), interval)
      context.log.info(Log.Line.of(s"waited ${waited.plain.toString}"))
      val parameters = credential.toVector.map(Http.Parameter(Http.Parameter.Name("key"), _))
      http.get(entry, Vector.empty, parameters) match
        case Left(failure) => SourceFetcher.Fetched.Refused(SourceFetcher.Refusal.of(failure), failure)
        case Right(answer) =>
          SourceFetcher.Fetched.Found(
            SourceFetcher.File(
              SourceFetcher.File.Source("probe"),
              Some(SourceFetcher.File.Url.of(entry.plain)),
              SourceFetcher.File.Bytes.of(answer.body.plain),
              SourceFetcher.File.Extension.of(work.format.fold("epub")(_.plain)),
              None
            )
          )

  final class Copies(pdf: Http.Url, http: Http) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      work.arxiv match
        case None =>
          SourceFetcher.Fetched.Miss(
            SourceFetcher.Absence.NoIdentifier,
            Plugin.Failure.Invalid(Plugin.Failure.Field("arxiv"))
          )
        case Some(_) =>
          context.log.info(Log.Line("asking"))
          http.get(pdf, Vector.empty) match
            case Left(failure) => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unanswered, failure)
            case Right(answer) =>
              SourceFetcher.Fetched.Found(
                SourceFetcher.File(
                  SourceFetcher.File.Source("probe"),
                  Some(SourceFetcher.File.Url.of(pdf.plain)),
                  SourceFetcher.File.Bytes.of(answer.body.plain),
                  SourceFetcher.File.Extension("pdf"),
                  None
                )
              )

  final class Fetching(entry: Http.Url, other: Http.Url, http: Http) extends SecretVault:
    def resolve(reference: SecretVault.Reference): Either[Plugin.Failure, SecretVault.Revealed] =
      val url = if reference == SecretVault.Reference("entry") then entry else other
      http.get(url, Vector.empty).map(_ => SecretVault.Revealed("opened"))

package com.histmersion.fixtures.testkitprobe

import com.histmersion.plugin.api.{Http, Log, Plugin, Registry, SecretVault, Settings, SourceFetcher, UpstreamBudget}

final class TestkitProbePlugin extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("testkit-probe"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context): Either[Plugin.Failure, Unit] =
    for
      loud <- settings.flag(Settings.Key("loud"))
      entry <- TestkitProbePlugin.url(settings, Settings.Key("entry-url"))
      other <- TestkitProbePlugin.url(settings, Settings.Key("other-url"))
      pdf <- TestkitProbePlugin.url(settings, Settings.Key("pdf-url"))
      _ = context.log.info(if loud.contains(Settings.Flag(literal = true)) then Log.Line("LOUD") else Log.Line("quiet"))
      _ <- context.secretVaults.add(Registry.Id("probe"), TestkitProbePlugin.Fetching(entry, other, context.http))
      _ <- context.sourceFetchers.add(Registry.Id("probe-fetcher"), TestkitProbePlugin.Copies(pdf, context.http))
      _ <- context.sourceFetchers.add(Registry.Id("probe-budget"), TestkitProbePlugin.Metered(entry, context.http))
    yield ()

object TestkitProbePlugin:
  def url(settings: Settings, key: Settings.Key): Either[Plugin.Failure, Http.Url] =
    settings
      .text(key)
      .flatMap(_.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("url"))))
      .map(text => Http.Url.of(text.plain))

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

package com.histmersion.fixtures.testkitprobe

import com.histmersion.plugin.api.{Http, Log, Plugin, Registry, SecretVault, Settings, SourceFetcher, UpstreamBudget}

final class TestkitProbePlugin extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("testkit-probe"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context): Either[Plugin.Failure, Unit] =
    for
      loud <- settings.flag(Settings.Key("loud"))
      write <- settings.flag(Settings.Key("write-back"))
      read <- settings.text(Settings.Key("memo-url"))
      memoUrl <- read.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("memo-url")))
      _ = context.log.info(if loud.contains(Settings.Flag(true)) then Log.Line("LOUD") else Log.Line("quiet"))
      _ <- context.secretVaults.add(Registry.Id("probe"), TestkitProbePlugin.Fetching(context.http))
      _ <- context.sourceFetchers.add(Registry.Id("probe-fetcher"), TestkitProbePlugin.Copies(context.http))
      _ <- context.sourceFetchers.add(Registry.Id("probe-budget"), TestkitProbePlugin.Metered(context.http))
      _ <- context.sourceFetchers.add(
        Registry.Id("probe-memo-first"),
        TestkitProbePlugin.Memoized(Http.Url.of(memoUrl.plain), context.http)
      )
      _ <- context.sourceFetchers.add(
        Registry.Id("probe-memo-second"),
        TestkitProbePlugin.Memoized(Http.Url.of(memoUrl.plain), context.http)
      )
      _ <- context.sourceCollections.add(
        Registry.Id("probe-collection"),
        CollectionProbe(write.contains(Settings.Flag(true)))
      )
    yield ()

object TestkitProbePlugin:
  final class Memoized(base: Http.Url, http: Http) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      if !context.registered.contains(Plugin.Info.Id("testkit-probe")) then
        SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unconfigured, Plugin.Failure.NotFound)
      else
        val url = Http.Url.of(s"${base.plain}/${work.doi.fold("")(_.plain)}")
        val answer = context.memo(url)(http.get(url, Vector.empty))
        SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, answer.fold(identity, _ => Plugin.Failure.NotFound))

  final class Metered(http: Http) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      val budget = context.budgets.budget(UpstreamBudget.Upstream("core"))
      budget.take(UpstreamBudget.Purpose.Lookup) match
        case Left(failure) => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.RateLimited, failure)
        case Right(_)      =>
          val answer = http.get(Http.Url("https://zq.example/entry"), Vector.empty)
          budget.observe(answer)
          SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, answer.fold(identity, _ => Plugin.Failure.NotFound))

  final class Copies(http: Http) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      work.arxiv match
        case None =>
          SourceFetcher.Fetched.Miss(
            SourceFetcher.Absence.NoIdentifier,
            Plugin.Failure.Invalid(Plugin.Failure.Field("arxiv"))
          )
        case Some(_) =>
          val url = Http.Url("https://zq.example/pdf")
          context.log.info(Log.Line("asking"))
          http.get(url, Vector.empty) match
            case Left(failure) => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unanswered, failure)
            case Right(answer) =>
              SourceFetcher.Fetched.Found(
                SourceFetcher.File(
                  SourceFetcher.File.Source("probe"),
                  Some(SourceFetcher.File.Url("https://zq.example/pdf")),
                  SourceFetcher.File.Bytes.of(answer.body.plain),
                  SourceFetcher.File.Extension("pdf"),
                  None
                )
              )

  final class Fetching(http: Http) extends SecretVault:
    def resolve(reference: SecretVault.Reference): Either[Plugin.Failure, SecretVault.Revealed] =
      val url =
        if reference == SecretVault.Reference("entry") then Http.Url("https://zq.example/entry")
        else Http.Url("https://zq.example/other")
      http.get(url, Vector.empty).map(_ => SecretVault.Revealed("opened"))

package com.histmersion.plugins.fetchers

import scala.language.experimental.captureChecking
import com.histmersion.plugin.api.{Plugin, Registry, Settings, SourceFetcher, UpstreamBudget}
import com.histmersion.upstreams.core.CoreApi
import scala.annotation.tailrec

final class CorePlugin extends Plugin:
  def info: Plugin.Info = Plugin.Info(Plugin.Info.Id("oa-core"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      read <- settings.text(Settings.Key("acquire.core.url"))
      base <- read.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("acquire.core.url")))
      own <- settings.credential(Settings.Key("api-key"))
      key <- own.fold(settings.credential(Settings.Key("acquire.core.api-key")))(credential => Right(Some(credential)))
      count <- settings.number(Settings.Key("acquire.core.api-downloads"))
      attempts <- CorePlugin.Attempts.read(count)
      api = key.map(credential => CoreApi(CoreApi.Base.of(base.plain), credential, context.http))
      _ <- context.sourceFetchers.add(Registry.Id("core"), CorePlugin.Locations(api, attempts))
    yield ()

object CorePlugin:
  type Attempts = Attempts.T
  object Attempts extends Plugin.Value[Long]:
    def read(count: Option[Settings.Number]): Either[Plugin.Failure, Attempts] =
      count.fold[Either[Plugin.Failure, Attempts]](Right(Attempts(2L)))(read =>
        if read.plain < 0L then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("acquire.core.api-downloads")))
        else Right(of(read.plain))
      )
    extension (attempts: Attempts)
      def first(outputs: Vector[CoreApi.Output]): Vector[CoreApi.Output] =
        outputs.take(attempts.plain.min(Int.MaxValue.toLong).toInt)

  final class Locations(api: Option[CoreApi^], attempts: Attempts) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context^): SourceFetcher.Fetched^{this, context} =
      (work.doi, api) match
        case (None, _)               => Downloads.noIdentifier(Plugin.Failure.Field("doi"))
        case (Some(_), None)         => Downloads.failed(Plugin.Failure.Invalid(Plugin.Failure.Field("api-key")))
        case (Some(doi), Some(core)) =>
          core.lookup(doi, context.budgets.budget(UpstreamBudget.Upstream("core"))) match
            case Left(failure)    => Downloads.failed(failure)
            case Right(locations) =>
              val outputs = attempts.first(locations.outputs)
              Downloads.elsewhere(SourceFetcher.File.Source("core"), locations.urls.map(_ -> None)) match
                case SourceFetcher.Fetched.Elsewhere(copies) if outputs.nonEmpty =>
                  SourceFetcher.Fetched.AfterCopies(copies, Outputs(core, outputs))
                case copies @ SourceFetcher.Fetched.Elsewhere(_) => copies
                case SourceFetcher.Fetched.Miss(_, _) | SourceFetcher.Fetched.Refused(_, _) |
                    SourceFetcher.Fetched.Found(_) | SourceFetcher.Fetched.AfterCopies(_, _) =>
                  Outputs(core, outputs).fetch(context)

  final class Outputs(api: CoreApi^, outputs: Vector[CoreApi.Output]) extends SourceFetcher.Fallback:
    def fetch(context: SourceFetcher.Context^): SourceFetcher.Fetched^{this, context} =
      val budget = context.budgets.budget(UpstreamBudget.Upstream("core"))
      @tailrec def next(rest: List[CoreApi.Output], last: SourceFetcher.Fetched): SourceFetcher.Fetched = rest match
        case Nil             => last
        case output :: later =>
          api.output(output, budget) match
            case Right(file)                                      => SourceFetcher.Fetched.Found(file)
            case Left(failure @ Plugin.Failure.RateLimited(_, _)) => Downloads.failed(failure)
            case Left(failure)                                    => next(later, Downloads.failed(failure))
      next(outputs.toList, Downloads.failed(Plugin.Failure.NotFound))

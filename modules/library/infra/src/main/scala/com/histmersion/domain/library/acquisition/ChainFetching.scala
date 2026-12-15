package com.histmersion
package domain.library.acquisition

import domain.library.ingest.Upload
import plugin.api.{Plugin, Registry, SourceFetcher, UpstreamBudget}
import util.plugins.{FetchChain, FetchOrder, FetchOutcome, PluginSet}
import util.plugins.guard.{Guarded, HostDownload, PluginLog}
import util.runtime.Live

final class ChainFetching(
    guarded: Guarded,
    sink: PluginLog.Sink,
    download: HostDownload^,
    budgets: UpstreamBudget.Lender,
    plugins: Live[PluginSet],
    settings: Live[ChainFetching.Settings]
) extends Fetching:
  def generation: Attempt.Generation =
    val registered = plugins.current
    val chosen = settings.current
    Attempt.Generation.chain(
      Vector(Attempt.Generation.Part("plugins")) ++ registered.plugins.flatMap(entry =>
        Vector(
          Attempt.Generation.Part.lift.carried(entry.info.id),
          Attempt.Generation.Part.lift.carried(entry.info.version)
        )
      ) ++ Vector(Attempt.Generation.Part("order")) ++
        FetchOrder
          .of(registered.fetchers, chosen.order)
          .steps
          .map(step => Attempt.Generation.Part.lift.carried(step.id)) ++
        Vector(chosen.unauthorised match
          case FetchOrder.Unauthorised.Allowed  => Attempt.Generation.Part("unauthorised:allowed")
          case FetchOrder.Unauthorised.Withheld => Attempt.Generation.Part("unauthorised:withheld"))
    )

  def fetch(wanted: Fetching.Wanted, path: Fetching.Path): Fetching.Fetched =
    val generation = plugins.current
    val chosen = settings.current
    val outcome = FetchChain(guarded, sink, download, budgets, generation.registered.toSet).fetch(
      FetchOrder.of(generation.fetchers, chosen.order),
      ChainFetching.work(wanted),
      path match
        case Fetching.Path.LegalOnly  => FetchOrder.Path.LegalOnly
        case Fetching.Path.AnyAllowed => FetchOrder.Path.AnyAllowed
      ,
      chosen.unauthorised
    )
    outcome match
      case FetchOutcome.Found(_, file, _) => Fetching.Fetched.Found(ChainFetching.copy(file))
      case FetchOutcome.Missing(answers)  => Fetching.Fetched.Missing(answers.map(ChainFetching.answer))

object ChainFetching:
  final case class Settings(order: Vector[Registry.Id], unauthorised: FetchOrder.Unauthorised)

  def work(wanted: Fetching.Wanted): SourceFetcher.Work =
    SourceFetcher.Work(
      doi = wanted.doi.map(SourceFetcher.Work.Doi.lift.carried(_)),
      arxiv = wanted.arxiv.map(SourceFetcher.Work.Arxiv.lift.carried(_)),
      pmid = None,
      pmcid = None,
      archive = None,
      isbn = None,
      title = wanted.title.map(SourceFetcher.Work.Title.lift.carried(_)),
      authors = wanted.authors.map(SourceFetcher.Work.Author.lift.carried(_)),
      year = wanted.year.map(year => SourceFetcher.Work.Year.of(year.rawValue.toInt))
    )

  def copy(file: SourceFetcher.File): Fetching.Copy =
    Fetching.Copy(
      source = Fetching.Source.lift.carried(file.source),
      url = file.url.map(Work.Url.lift.carried(_)),
      bytes = Upload.Bytes.copied(file.bytes.plain),
      extension = Upload.Extension.lift.carried(file.extension),
      licence = file.licence.map(Work.Licence.lift.carried(_))
    )

  def answer(said: FetchOutcome.Answer): Fetching.Answer =
    Fetching.Answer(
      Fetching.Fetcher.lift.carried(said.fetcher),
      said.said match
        case FetchOutcome.Said.Missed(absence, failure)  => Fetching.Said.Missed(missed(absence), failed(failure))
        case FetchOutcome.Said.Refused(refusal, failure) => Fetching.Said.Refused(refused(refusal), failed(failure))
        case FetchOutcome.Said.Withheld(_)               => Fetching.Said.Withheld
        case FetchOutcome.Said.Failed(_)                 => Fetching.Said.Failed
    )

  private def missed(absence: SourceFetcher.Absence): Fetching.Absence = absence match
    case SourceFetcher.Absence.NoIdentifier => Fetching.Absence.NoIdentifier
    case SourceFetcher.Absence.NotHeld      => Fetching.Absence.NotHeld
    case SourceFetcher.Absence.Unanswered   => Fetching.Absence.Unanswered
    case SourceFetcher.Absence.RateLimited  => Fetching.Absence.RateLimited
    case SourceFetcher.Absence.Unconfigured => Fetching.Absence.Unconfigured

  private def refused(refusal: SourceFetcher.Refusal): Fetching.Refusal = refusal match
    case SourceFetcher.Refusal.BotChallenge   => Fetching.Refusal.BotChallenge
    case SourceFetcher.Refusal.LendingOnly    => Fetching.Refusal.LendingOnly
    case SourceFetcher.Refusal.NoEntitlement  => Fetching.Refusal.NoEntitlement
    case SourceFetcher.Refusal.LicenceForbids => Fetching.Refusal.LicenceForbids

  private def failed(failure: Plugin.Failure): Fetching.Failure = failure match
    case Plugin.Failure.Unreachable       => Fetching.Failure.Unreachable
    case Plugin.Failure.RateLimited(_, _) => Fetching.Failure.RateLimited
    case Plugin.Failure.Refused(reason)   => Fetching.Failure.Refused(Fetching.Reason.lift.carried(reason))
    case Plugin.Failure.NotFound          => Fetching.Failure.NotFound
    case Plugin.Failure.Invalid(field)    => Fetching.Failure.Invalid(Fetching.Field.lift.carried(field))
    case Plugin.Failure.Broken(_)         => Fetching.Failure.Broken
    case Plugin.Failure.Unreadable(_)     => Fetching.Failure.Broken

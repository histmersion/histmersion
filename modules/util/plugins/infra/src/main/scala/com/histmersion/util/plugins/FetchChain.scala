package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Log, Plugin, SourceFetcher, UpstreamBudget}
import com.histmersion.util.plugins.guard.{FetchMemo, Guarded, HostDownload, PluginLog}
import scala.annotation.tailrec

final class FetchChain(
    guarded: Guarded,
    sink: PluginLog.Sink,
    download: HostDownload^,
    budgets: UpstreamBudget.Lender = UpstreamBudget.Lender.withheld,
    registered: Set[Plugin.Info.Id] = Set.empty
):
  def fetch(
      order: FetchOrder[SourceFetcher],
      work: SourceFetcher.Work,
      path: FetchOrder.Path,
      unauthorised: FetchOrder.Unauthorised
  ): FetchOutcome =
    val memo = FetchMemo()
    @tailrec def next(
        rest: List[Staged.Contribution[SourceFetcher]],
        answers: Vector[FetchOutcome.Answer]
    ): FetchOutcome =
      rest match
        case Nil           => FetchOutcome.Missing(answers)
        case step :: later =>
          def noted(said: FetchOutcome.Said) = answers :+ FetchOutcome.Answer(step.id, said)
          guarded.access(step) match
            case Left(problems) => next(later, noted(FetchOutcome.Said.Failed(problems)))
            case Right(access)  =>
              FetchOrder.gate(access, path, unauthorised) match
                case FetchOrder.Gate.Withheld => next(later, noted(FetchOutcome.Said.Withheld(access)))
                case FetchOrder.Gate.Asked    =>
                  val log = PluginLog(step.plugin, sink)
                  access match
                    case SourceFetcher.Access.Unauthorised =>
                      log.warn(
                        Log.Line("takes copies without the rights holder's leave: acquire.allow-unauthorised is on")
                      )
                    case SourceFetcher.Access.Open | SourceFetcher.Access.Subscription => ()
                  guarded.completed(step, work, FetchContext(log, budgets, registered, memo, download), download) match
                    case Left(problems) => next(later, noted(FetchOutcome.Said.Failed(problems)))
                    case Right(SourceFetcher.Fetched.Found(file)) => FetchOutcome.Found(step.id, file, answers)
                    case Right(SourceFetcher.Fetched.Miss(absence, failure)) =>
                      next(later, noted(FetchOutcome.Said.Missed(absence, failure)))
                    case Right(SourceFetcher.Fetched.Refused(refusal, failure)) =>
                      next(later, noted(FetchOutcome.Said.Refused(refusal, failure)))
                    case Right(SourceFetcher.Fetched.Elsewhere(_) | SourceFetcher.Fetched.AfterCopies(_, _)) =>
                      next(
                        later,
                        noted(FetchOutcome.Said.Missed(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound))
                      )
    next(order.steps.toList, Vector.empty)

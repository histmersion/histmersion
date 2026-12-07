package com.histmersion.util.plugins.guard

import com.histmersion.domain.kernel.problem.{Fault, Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.boundary.faults.Faults
import com.histmersion.plugin.api.Plugin
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.plugins.ProviderCalled
import com.histmersion.util.runtime.{Budget, Generation}
import java.time.{Clock, Duration}

final class PluginCall(plugin: Plugin.Info.Id, limit: Duration, clock: Clock, journal: ProviderCalled.Journal):
  private val budget = Budget(limit, Generation.Worker.lift.rewrapped(plugin))

  def guarded[A <: Any^](operation: ProviderCalled.Operation)(call: => Either[Plugin.Failure, A]): Either[Problems, A] =
    val started = clock.instant()
    val judged = answered(call)
    journal.called(
      ProviderCalled(
        plugin = plugin,
        operation = operation,
        took = Duration.between(started, clock.instant()),
        outcome = judged.left.toOption.map(_.head.outcome)
      )
    )
    judged

  private def answered[A <: Any^](call: => Either[Plugin.Failure, A]): Either[Problems, A] =
    val spent =
      try
        budget.spend(call) match
          case Budget.Outcome.Kept(answer) => Option(answer).toRight(PluginCall.Problem.Unanswered(plugin))
          case Budget.Outcome.Overran      => Left(PluginCall.Problem.Overran(plugin, limit))
          case Budget.Outcome.Lost         => Left(PluginCall.Problem.Unanswered(plugin))
      catch
        case Faults.Caught(fault)   => Left(PluginCall.Problem.Threw(plugin, fault))
        case Faults.Unlinked(fault) => Left(PluginCall.Problem.Unlinked(plugin, fault))
    spent match
      case Left(problem)         => Left(NonEmptyVector.one(problem))
      case Right(Left(failure))  => Left(NonEmptyVector.one(PluginCall.Problem.Failed(plugin, failure)))
      case Right(Right(present)) => Option(present).toRight(NonEmptyVector.one(PluginCall.Problem.Unanswered(plugin)))

object PluginCall:
  enum Problem extends KernelProblem derives CanEqual:
    case Failed(plugin: Plugin.Info.Id, failure: Plugin.Failure)
    case Threw(plugin: Plugin.Info.Id, fault: Fault)
    case Unlinked(plugin: Plugin.Info.Id, fault: Fault)
    case Unanswered(plugin: Plugin.Info.Id)
    case Overran(plugin: Plugin.Info.Id, limit: Duration)

    def outcome: Outcome = this match
      case Failed(_, Plugin.Failure.Unreachable)        => Outcome.Unreachable
      case Failed(_, Plugin.Failure.RateLimited(_, _))  => Outcome.Unavailable
      case Failed(_, Plugin.Failure.Refused(_))         => Outcome.Refused
      case Failed(_, Plugin.Failure.NotFound)           => Outcome.NotFound
      case Failed(_, Plugin.Failure.Invalid(_))         => Outcome.Usage
      case Failed(_, Plugin.Failure.Broken(_))          => Outcome.Fault
      case Overran(_, _)                                => Outcome.Unavailable
      case Threw(_, _) | Unlinked(_, _) | Unanswered(_) => Outcome.Fault

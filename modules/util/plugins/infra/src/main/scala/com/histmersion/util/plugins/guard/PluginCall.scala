package com.histmersion.util.plugins.guard

import com.histmersion.domain.kernel.problem.{Fault, Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.boundary.faults.Faults
import com.histmersion.plugin.api.Plugin
import com.histmersion.util.nonempty.NonEmptyVector

final class PluginCall(plugin: Plugin.Info.Id):
  def guarded[A](call: => Either[Plugin.Failure, A]): Either[Problems, A] =
    val answered =
      try Option(call).toRight(PluginCall.Problem.Unanswered(plugin))
      catch
        case Faults.Caught(fault)   => Left(PluginCall.Problem.Threw(plugin, fault))
        case Faults.Unlinked(fault) => Left(PluginCall.Problem.Unlinked(plugin, fault))
    answered match
      case Left(problem)         => Left(NonEmptyVector.one(problem))
      case Right(Left(failure))  => Left(NonEmptyVector.one(PluginCall.Problem.Failed(plugin, failure)))
      case Right(Right(present)) => Option(present).toRight(NonEmptyVector.one(PluginCall.Problem.Unanswered(plugin)))

object PluginCall:
  enum Problem extends KernelProblem derives CanEqual:
    case Failed(plugin: Plugin.Info.Id, failure: Plugin.Failure)
    case Threw(plugin: Plugin.Info.Id, fault: Fault)
    case Unlinked(plugin: Plugin.Info.Id, fault: Fault)
    case Unanswered(plugin: Plugin.Info.Id)

    def outcome: Outcome = this match
      case Failed(_, Plugin.Failure.Unreachable)        => Outcome.Unreachable
      case Failed(_, Plugin.Failure.RateLimited(_))     => Outcome.Unavailable
      case Failed(_, Plugin.Failure.Refused(_))         => Outcome.Refused
      case Failed(_, Plugin.Failure.NotFound)           => Outcome.NotFound
      case Failed(_, Plugin.Failure.Invalid(_))         => Outcome.Usage
      case Failed(_, Plugin.Failure.Broken(_))          => Outcome.Fault
      case Threw(_, _) | Unlinked(_, _) | Unanswered(_) => Outcome.Fault

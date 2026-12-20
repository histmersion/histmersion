package com.histmersion
package domain.automation.models

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

trait ModelClients extends SharedCapability:
  def client(ref: ModelRef): Either[Problems, ModelClient]
  def providers: Either[Problems, Vector[ModelClients.Provider]]
  def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]]
  def doctor(ref: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor]

object ModelClients:
  type PluginName = PluginName.T
  object PluginName extends Newtype[String, Pure]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  type Setting = Setting.T
  object Setting extends Newtype[String, Pure]

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]

  type Url = Url.T
  object Url extends Newtype[String, Pure]

  type Status = Status.T
  object Status extends Newtype[Int, Pure]

  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Pure]:
    private[models] def count(seconds: Seconds): Long = unwrap(seconds)

  enum State derives CanEqual:
    case Registered, SwitchedOff

  enum Reach derives CanEqual:
    case Offline, Online

  final case class Provider(
      name: ModelRef.Provider,
      plugin: PluginName,
      title: Title,
      description: Title,
      features: Set[ModelClient.Feature],
      state: State
  ) derives CanEqual

  final case class Check(name: Title, level: Check.Level, detail: Title) derives CanEqual

  object Check:
    enum Level derives CanEqual:
      case Ok, Warn, Fail

  final case class Doctor(ref: ModelRef, refused: Vector[KernelProblem], checks: Vector[Check])

  enum Failure derives CanEqual:
    case Unset(setting: Setting)
    case Unusable(setting: Setting, reason: Reason)
    case Unsupported(reason: Reason)
    case Answered(url: Url, status: Status, said: Reason)
    case Unreadable(url: Url, reason: Reason)
    case Unreachable(url: Url, reason: Reason)
    case Ungranted(url: Url)
    case UngrantedCommand(setting: Setting)
    case Unlaunched(setting: Setting, reason: Reason)
    case Overran(setting: Setting, seconds: Seconds)

  enum Problem extends KernelProblem derives CanEqual:
    case Unknown(ref: ModelRef, known: Vector[ModelRef.Provider])
    case SwitchedOff(ref: ModelRef, plugin: PluginName)
    case PlanOutsideLoopback(ref: ModelRef)
    case Failed(ref: ModelRef, failure: Failure)
    case Unready(ref: ModelRef, failure: Failure)
    case Limited(ref: ModelRef, retryAfter: Option[Seconds])
    case LimitedUntil(ref: ModelRef, resetsAt: Seconds)
    case Unlisted(provider: ModelRef.Provider, failure: Failure)

    def outcome: Outcome = this match
      case Unknown(_, _)                                                                 => Outcome.Usage
      case Unlisted(_, _)                                                                => Outcome.Unavailable
      case SwitchedOff(_, _) | PlanOutsideLoopback(_)                                    => Outcome.Refused
      case Limited(_, _) | LimitedUntil(_, _)                                            => Outcome.Unavailable
      case Unready(_, _)                                                                 => Outcome.Usage
      case Failed(_, Failure.Unset(_) | Failure.Unusable(_, _) | Failure.Unsupported(_)) => Outcome.Usage
      case Failed(_, Failure.Ungranted(_) | Failure.UngrantedCommand(_))                 => Outcome.Refused
      case Failed(_, Failure.Unreachable(_, _) | Failure.Unlaunched(_, _))               => Outcome.Unreachable
      case Failed(_, Failure.Overran(_, _))                                              => Outcome.Unavailable
      case Failed(_, Failure.Answered(_, _, _) | Failure.Unreadable(_, _))               => Outcome.Fault

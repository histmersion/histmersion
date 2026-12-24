package com.histmersion
package domain.library.acquisition

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.{Outcome as KernelOutcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

final case class Attempt(
    attemptedAt: Worklist.Time,
    trigger: Attempt.Trigger,
    generation: Attempt.Generation,
    outcome: Attempt.Outcome,
    answers: Vector[Attempt.Answer],
    oa: Option[Attempt.Oa]
) derives CanEqual:
  private[acquisition] def failed: Boolean = outcome match
    case Attempt.Outcome.Failed(_) => true
    case Attempt.Outcome.NoCopy    => answers.exists(_.said.unanswered) || !answers.exists(_.said.looked)
    case Attempt.Outcome.Closed(_) | Attempt.Outcome.Fetched(_) | Attempt.Outcome.Legacy(_, _) |
        Attempt.Outcome.Unreadable(_, _, _) =>
      false

  def recordable: Either[Problems, Attempt] = outcome match
    case Attempt.Outcome.Unreadable(_, _, _) => Left(NonEmptyVector.one(Attempt.Problem.Unrecordable))
    case Attempt.Outcome.Closed(_) | Attempt.Outcome.Fetched(_) | Attempt.Outcome.NoCopy | Attempt.Outcome.Failed(_) |
        Attempt.Outcome.Legacy(_, _) =>
      Right(this)

object Attempt:
  type Generation = Generation.T
  object Generation extends Newtype[String, Pure]:
    type Part = Part.T
    object Part extends Newtype[String, Pure]:
      private[Generation] def framed(part: Part): String = s"${unwrap(part).length}:${unwrap(part)}"

    def chain(parts: Vector[Part]): Generation = carry(parts.map(Part.framed).mkString)
  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]
  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]
  type LegacyNote = LegacyNote.T
  object LegacyNote extends Newtype[String, Pure]
  type Tries = Tries.T
  object Tries extends Newtype[Int, Pure]:
    def of(attempts: Vector[Attempt]): Tries = carry(
      attempts
        .map(_.outcome match
          case Outcome.Legacy(_, checks) => unwrap(checks).max(1)
          case Outcome.Closed(_) | Outcome.Fetched(_) | Outcome.NoCopy | Outcome.Failed(_) |
              Outcome.Unreadable(_, _, _) =>
            1)
        .sum
    )
  type Kept = Kept.T
  object Kept extends Newtype[Int, Pure]:
    def first(kept: Kept, attempts: Vector[Attempt]): Vector[Attempt] = attempts.take(unwrap(kept).max(1))
  type Url = Url.T
  object Url extends Newtype[String, Pure]
  type Licence = Licence.T
  object Licence extends Newtype[String, Pure]
  type Status = Status.T
  object Status extends Newtype[String, Pure]

  enum Trigger(val wire: Trigger.Wire) derives CanEqual:
    case PersonIngest extends Trigger(Trigger.Wire("person-ingest"))
    case WatcherBacklog extends Trigger(Trigger.Wire("watcher-backlog"))
    case Recheck extends Trigger(Trigger.Wire("recheck"))
    case Legacy extends Trigger(Trigger.Wire("legacy"))
    case Unread extends Trigger(Trigger.Wire("unreadable"))
  object Trigger:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

  enum Outcome derives CanEqual:
    case Closed(citekey: Citekey)
    case Fetched(source: Provider)
    case NoCopy
    case Failed(why: NonEmptyVector[AcquisitionIssue])
    case Legacy(note: Option[LegacyNote], checks: Tries)
    case Unreadable(trigger: Word, outcome: Word, why: NonEmptyVector[AcquisitionIssue])

  type Word = Word.T
  object Word extends Newtype[String, Pure]

  enum Problem extends KernelProblem derives CanEqual:
    case Unrecordable

    def outcome: KernelOutcome = this match
      case Unrecordable => KernelOutcome.Fault

  enum Said(val wire: Said.Wire) derives CanEqual:
    case NoIdentifier extends Said(Said.Wire("no-identifier"))
    case NotHeld extends Said(Said.Wire("not-held"))
    case Unanswered extends Said(Said.Wire("unanswered"))
    case RateLimited extends Said(Said.Wire("rate-limited"))
    case Unconfigured extends Said(Said.Wire("unconfigured"))
    case BotChallenge extends Said(Said.Wire("bot-challenge"))
    case LendingOnly extends Said(Said.Wire("lending-only"))
    case NoEntitlement extends Said(Said.Wire("no-entitlement"))
    case LicenceForbids extends Said(Said.Wire("licence-forbids"))

    private[acquisition] def unanswered: Boolean = this match
      case Unanswered | RateLimited                                                                            => true
      case NoIdentifier | NotHeld | Unconfigured | BotChallenge | LendingOnly | NoEntitlement | LicenceForbids => false
    private[acquisition] def looked: Boolean = this match
      case NotHeld | BotChallenge | LendingOnly | NoEntitlement | LicenceForbids => true
      case NoIdentifier | Unanswered | RateLimited | Unconfigured                => false
  object Said:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

  enum Scripts(val wire: Scripts.Wire) derives CanEqual:
    case Allowed extends Scripts(Scripts.Wire("allowed"))
    case Refused extends Scripts(Scripts.Wire("refused"))
  object Scripts:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

  final case class Answer(fetcher: Provider, said: Said, why: AcquisitionIssue) derives CanEqual
  final case class Oa(status: Option[Status], url: Option[Url], licence: Option[Licence], scripts: Scripts)
      derives CanEqual

  trait Repository:
    def of(items: Vector[Worklist.Id])(using ReadTx): Either[Problems, Map[Worklist.Id, Vector[Attempt]]]
    def record(item: Worklist.Id, attempt: Attempt, kept: Kept)(using WriteTx): Either[Problems, Unit]

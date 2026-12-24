package com.histmersion
package domain.library.acquisition

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

enum Verdict derives CanEqual:
  case Unchecked(due: Worklist.Time)
  case Converting(source: Option[Attempt.Provider])
  case Retrying(failures: Verdict.Failures, next: Worklist.Time, last: Vector[AcquisitionIssue])
  case Stuck(failures: Verdict.Failures, since: Worklist.Time, last: Vector[AcquisitionIssue])
  case ManualDownload(url: Option[Attempt.Url])
  case Borrow
  case NoFreeCopy(recheck: Worklist.Time)
  case NoIdentifier

  def actor: Worklist.Actor = this match
    case Unchecked(_) | Converting(_) | Retrying(_, _, _)                           => Worklist.Actor.Agents
    case Stuck(_, _, _) | ManualDownload(_) | Borrow | NoFreeCopy(_) | NoIdentifier => Worklist.Actor.Person

object Verdict:
  type Failures = Failures.T
  object Failures extends Newtype[Int, Pure]:
    def count(attempts: Vector[Attempt]): Failures = carry(attempts.size)
    private[acquisition] def reaches(failures: Failures, limit: Failures): Boolean =
      unwrap(failures) >= unwrap(limit).max(1)

  enum Identifier derives CanEqual:
    case Named, Missing

  final case class Settings(every: Duration, retry: Duration, giveUpChecks: Failures, giveUpAfter: Duration)

  def of(
      identifier: Identifier,
      attempts: Vector[Attempt],
      generation: Attempt.Generation,
      settings: Settings,
      now: Worklist.Time
  ): Verdict =
    identifier match
      case Identifier.Missing => NoIdentifier
      case Identifier.Named   =>
        val current = attempts.filter(_.generation == generation)
        current.headOption.fold[Verdict](Unchecked(now)) { last =>
          last.outcome match
            case Attempt.Outcome.Closed(_)                                          => Converting(None)
            case Attempt.Outcome.Fetched(source)                                    => Converting(Some(source))
            case Attempt.Outcome.Legacy(_, _) | Attempt.Outcome.Unreadable(_, _, _) => Unchecked(now)
            case Attempt.Outcome.NoCopy | Attempt.Outcome.Failed(_)                 =>
              if last.answers.exists(_.said == Attempt.Said.BotChallenge) || last.oa.exists(
                  _.scripts == Attempt.Scripts.Refused
                )
              then ManualDownload(last.oa.flatMap(_.url))
              else if last.answers.exists(_.said == Attempt.Said.LendingOnly) then Borrow
              else if last.failed then
                val streak = current.takeWhile(_.failed)
                val failures = Failures.count(streak)
                val since = streak.lastOption.fold(last.attemptedAt)(_.attemptedAt)
                val why = last.outcome match
                  case Attempt.Outcome.Failed(why) => why.toVector
                  case Attempt.Outcome.NoCopy      => last.answers.filter(_.said.unanswered).map(_.why)
                  case Attempt.Outcome.Closed(_) | Attempt.Outcome.Fetched(_) | Attempt.Outcome.Legacy(_, _) |
                      Attempt.Outcome.Unreadable(_, _, _) =>
                    Vector.empty
                if Failures.reaches(failures = failures, limit = settings.giveUpChecks) || Worklist.Time.due(
                    at = Worklist.Time.plus(since, settings.giveUpAfter),
                    now = now
                  )
                then Stuck(failures, since, why)
                else Retrying(failures, Worklist.Time.plus(last.attemptedAt, settings.retry), why)
              else if last.oa.exists(_.url.isDefined) then ManualDownload(last.oa.flatMap(_.url))
              else NoFreeCopy(Worklist.Time.plus(last.attemptedAt, settings.every))
        }

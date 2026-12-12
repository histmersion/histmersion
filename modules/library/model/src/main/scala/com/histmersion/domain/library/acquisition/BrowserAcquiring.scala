package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import util.runtime.Serial

import java.time.Clock

import scala.caps.SharedCapability

final class BrowserAcquiring(worklist: WorklistService, attempts: AttemptService, fetching: Fetching, clock: Clock)
    extends SharedCapability:
  private val serial = Serial()
  def offer(work: Work, doi: Work.Doi, citekey: Citekey, answers: Vector[Fetching.Answer], creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, BrowserAcquiring.Offered] =
    serial {
      worklist.list(Worklist.Scope.Open).flatMap { listed =>
        listed.find(item => Work.Doi.within(Work.Written.lift.carried(item.text)).contains(doi)) match
          case Some(item) => Right(BrowserAcquiring.Offered.Existing(item.id))
          case None       =>
            for
              item <- worklist.add(
                Worklist.Added(
                  text = Worklist.Text.browser(work, doi, citekey),
                  topic = Some(Worklist.Topic("browser download")),
                  status = Worklist.Status.Open,
                  reason = None,
                  created = None,
                  goal = None,
                  job = None,
                  creator = creator
                )
              )
              _ <- attempts.record(
                item.id,
                Attempt(
                  attemptedAt = Worklist.Time.of(clock),
                  trigger = Attempt.Trigger.PersonIngest,
                  generation = fetching.generation,
                  outcome = Attempt.Outcome.NoCopy,
                  answers = answers.flatMap(BrowserAcquiring.answer),
                  oa = Some(
                    Attempt.Oa(
                      status = work.oaStatus.map(Attempt.Status.lift.carried(_)),
                      url = work.oaUrl.map(Attempt.Url.lift.carried(_)),
                      licence = work.licence.map(Attempt.Licence.lift.carried(_)),
                      scripts = Attempt.Scripts.Allowed
                    )
                  )
                ),
                Attempt.Kept(1)
              )
            yield BrowserAcquiring.Offered.Added(item.id)
      }
    }

object BrowserAcquiring:
  enum Offered derives CanEqual:
    case Added(id: Worklist.Id)
    case Existing(id: Worklist.Id)

  def answer(answer: Fetching.Answer): Option[Attempt.Answer] =
    val failure = answer.said match
      case Fetching.Said.Missed(_, why)                  => Some(why)
      case Fetching.Said.Refused(_, why)                 => Some(why)
      case Fetching.Said.Withheld | Fetching.Said.Failed => None
    val said = answer.said match
      case Fetching.Said.Withheld           => None
      case Fetching.Said.Failed             => Some(Attempt.Said.Unanswered)
      case Fetching.Said.Missed(absence, _) =>
        Some(absence match
          case Fetching.Absence.NoIdentifier => Attempt.Said.NoIdentifier
          case Fetching.Absence.NotHeld      => Attempt.Said.NotHeld
          case Fetching.Absence.Unanswered   => Attempt.Said.Unanswered
          case Fetching.Absence.RateLimited  => Attempt.Said.RateLimited
          case Fetching.Absence.Unconfigured => Attempt.Said.Unconfigured)
      case Fetching.Said.Refused(refusal, _) =>
        Some(refusal match
          case Fetching.Refusal.BotChallenge   => Attempt.Said.BotChallenge
          case Fetching.Refusal.LendingOnly    => Attempt.Said.LendingOnly
          case Fetching.Refusal.NoEntitlement  => Attempt.Said.NoEntitlement
          case Fetching.Refusal.LicenceForbids => Attempt.Said.LicenceForbids)
    said.map(mark =>
      Attempt.Answer(
        Attempt.Provider.lift.carried(answer.fetcher),
        mark,
        AcquisitionIssue(
          AcquisitionIssue.Group("acquisition"),
          AcquisitionIssue.Kind.lift.carried(mark.wire),
          failure
            .collect { case Fetching.Failure.Refused(reason) => AcquisitionIssue.Text.lift.carried(reason) }
            .getOrElse(AcquisitionIssue.Text.lift.carried(mark.wire)),
          failure
            .collect { case Fetching.Failure.Invalid(field) =>
              AcquisitionIssue.Value.Fields(
                Vector(
                  AcquisitionIssue.Key("field") ->
                    AcquisitionIssue.Value.Text(AcquisitionIssue.Text.lift.carried(field))
                )
              )
            }
            .getOrElse(AcquisitionIssue.Value.Empty)
        )
      )
    )

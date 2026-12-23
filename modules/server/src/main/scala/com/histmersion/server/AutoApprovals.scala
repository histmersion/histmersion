package com.histmersion
package server

import domain.automation.approvals.ApprovalService
import domain.automation.autopilot.{AutoDecisions, CheckedDecisions}
import domain.automation.managers.{Manager, ManagerService}
import domain.automation.workflows.Housework
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import kernel.Newtype
import operations.grant.{Authorizer, Grant}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

final class AutoApprovals(
    decisions: CheckedDecisions,
    owners: CheckedDecisions.Owners,
    managers: Option[ManagerService],
    queues: QueueService,
    authorizer: Authorizer,
    rules: Live[CheckedDecisions.Rules],
    clock: Clock
) extends Housework:
  def name: Housework.Name = Housework.Name("auto-approvals")
  def cadence: Housework.Cadence = Housework.Cadence.EachTick

  def due(facts: Housework.Facts): Housework.Due =
    if facts.drainage == AutoDecisions.Drainage.Working then Housework.Due.Now else Housework.Due.Later

  def run(facts: Housework.Facts): Either[Problems, Housework.Done] =
    authorizer
      .lend(Grant.ResearchWrite, Principal.System(SystemRole.Autopilot)) {
        decisions.sweep(rules.current, facts.drainage)(using summon[Granted.ResearchWrite], AutoApprovals.creator)
      }
      .flatten
      .flatMap { outcomes =>
        val unrecorded = outcomes.flatMap(outcome => recorded(outcome).left.toOption)
        NonEmptyVector.from(unrecorded.flatMap(_.toVector)) match
          case Some(problems) => Left(problems)
          case None           =>
            Right(Housework.Done.Written(AutoApprovals.note(outcomes.map(AutoApprovals.decidedCount).sum)))
      }

  private def recorded(outcome: CheckedDecisions.Outcome): Either[Problems, Unit] =
    for
      _ <- outcome.worklog.fold[Either[Problems, Unit]](Right(()))(line =>
        queues
          .addition(
            QueueItem.Addition(
              list = QueueItem.List.Log,
              text = line,
              topic = Some(QueueItem.Topic.day(clock)),
              status = QueueItem.Status.Open,
              reason = None,
              createdAt = None,
              goal = None,
              job = None
            )
          )(using AutoApprovals.creator)
          .map(_ => ())
      )
      _ <- (outcome.event, AutoApprovals.recordOf(outcome), managers) match
        case (Some(text), Some(record), Some(store)) =>
          owners.of(record).flatMap {
            case None        => Right(())
            case Some(owner) => evented(store, owner, text, outcome)
          }
        case _ => Right(())
    yield ()

  private def evented(
      store: ManagerService,
      owner: CheckedDecisions.Owner,
      text: Manager.Event.Text,
      outcome: CheckedDecisions.Outcome
  ): Either[Problems, Unit] =
    val repeated = outcome match
      case CheckedDecisions.Outcome.Waits(_, _) =>
        store
          .events(owner.manager, None, Manager.Event.Limit(50))
          .map(_.filter(_.kind == Manager.Event.Kind.Approval).headOption.exists(_.text == text))
      case CheckedDecisions.Outcome.Decided(_, _) | CheckedDecisions.Outcome.Gone(_) |
          CheckedDecisions.Outcome.Failed(_, _) =>
        Right(false)
    repeated.flatMap(same =>
      if same then Right(())
      else
        store
          .appended(Manager.Event.Written(owner.manager, owner.item, owner.run, Manager.Event.Kind.Approval, text))
          .map(_ => ())
    )

object AutoApprovals:
  def creator: Creator = Creator.Automated(
    Creator.Part.Known(Creator.Plugin("engine")),
    Creator.Part.Known(Creator.Workflow("auto-approvals")),
    Creator.Part.Known(Creator.Agent.Code),
    Creator.Part.Known(Creator.Surface.Internal)
  )

  private def recordOf(outcome: CheckedDecisions.Outcome): Option[ApprovalService.Record] = outcome match
    case CheckedDecisions.Outcome.Decided(record, _)                              => Some(record)
    case CheckedDecisions.Outcome.Waits(record, _)                                => Some(record)
    case CheckedDecisions.Outcome.Gone(_) | CheckedDecisions.Outcome.Failed(_, _) => None

  private def decidedCount(outcome: CheckedDecisions.Outcome): Int = outcome match
    case CheckedDecisions.Outcome.Decided(_, _) => 1
    case CheckedDecisions.Outcome.Waits(_, _) | CheckedDecisions.Outcome.Gone(_) |
        CheckedDecisions.Outcome.Failed(_, _) =>
      0

  private def note(decided: Int): Housework.Note = Words.note(decided)

  private object Words extends Newtype[String, Pure]:
    private[AutoApprovals] def note(decided: Int): Housework.Note =
      Housework.Note.lift.carried(carry(s"$decided approval(s) decided by the checks"))

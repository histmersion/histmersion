package com.histmersion
package server

import api.automation.approvals.Approval as Wire
import api.kernel.Markdown
import domain.automation.agents.{RunService, RunState}
import domain.automation.approvals.ApprovalControllers
import domain.automation.autopilot.{AutopilotPolicy, AutopilotService}
import domain.automation.managers.{Manager, ManagerService}
import domain.automation.workflows.Housework
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import kernel.Newtype
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

final class ApprovalDigestTick(
    controllers: ApprovalControllers,
    queues: QueueService,
    held: ApprovalDigestTick.Held,
    hour: Live[AutopilotPolicy.Hour],
    clock: Clock
) extends Housework:
  def name: Housework.Name = Housework.Name("approval-digest")
  def cadence: Housework.Cadence = Housework.Cadence.Stamped(AutopilotService.Cadence.Digest)

  def due(facts: Housework.Facts): Housework.Due =
    AutopilotPolicy.digestDue(
      facts.last.map(AutopilotPolicy.At.lift.rewrapped(_)),
      hour.current,
      AutopilotPolicy.At.lift.rewrapped(facts.now)
    ) match
      case AutopilotPolicy.Due.Now   => Housework.Due.Now
      case AutopilotPolicy.Due.Later => Housework.Due.Later

  def run(facts: Housework.Facts): Either[Problems, Housework.Done] =
    for
      digest <- controllers.digest
      waiting <- held.forPerson
      line = ApprovalDigestTick.Words.line(Wire.line(digest, waiting))
      _ <- queues.addition(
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
      )(using ApprovalDigestTick.creator)
    yield Housework.Done.Written(Housework.Note("approval digest written"))

object ApprovalDigestTick:
  def creator: Creator = Creator.Automated(
    Creator.Part.Known(Creator.Plugin("engine")),
    Creator.Part.Known(Creator.Workflow("approval-digest")),
    Creator.Part.Known(Creator.Agent.Code),
    Creator.Part.Known(Creator.Surface.Internal)
  )

  trait Held:
    def forPerson: Either[Problems, Wire.Count]

  object Held:
    def none: Held = new Held:
      def forPerson: Either[Problems, Wire.Count] = Right(Wire.Count(0))

  final class ManagerHolds(managers: ManagerService, runs: RunService) extends Held:
    def forPerson: Either[Problems, Wire.Count] =
      managers.listed.flatMap(listed =>
        listed
          .filter(_.state != Manager.State.Stopped)
          .foldLeft[Either[Problems, Tally]](Right(Tally.none))((counted, manager) =>
            counted.flatMap(total =>
              managers
                .items(manager.id, Set(Manager.Item.Status.Held, Manager.Item.Status.Active))
                .flatMap(items =>
                  items.foldLeft[Either[Problems, Tally]](Right(total))((sum, item) =>
                    for
                      running <- sum
                      state <- item.run.fold[Either[Problems, Option[RunState]]](Right(None))(run =>
                        runs.found(run).map(record => Some(record.state))
                      )
                    yield Manager.Item.waiting(manager, item, state) match
                      case Manager.Item.Waiting.ForPerson => Tally.next(running)
                      case Manager.Item.Waiting.ForNobody => running
                  )
                )
            )
          )
          .map(Tally.count)
      )

  private type Tally = Tally.T
  private object Tally extends Newtype[Int, Pure]:
    private[ApprovalDigestTick] def none: Tally = carry(0)
    private[ApprovalDigestTick] def next(tally: Tally): Tally = carry(unwrap(tally) + 1)
    private[ApprovalDigestTick] def count(tally: Tally): Wire.Count = Wire.Count.lift.carried(tally)

  private object Words extends Newtype[String, Pure]:
    private[ApprovalDigestTick] def line(digest: Markdown): QueueItem.Text =
      QueueItem.Text.lift.carried(carry(unwrap(lift.carried(digest)).take(1000)))

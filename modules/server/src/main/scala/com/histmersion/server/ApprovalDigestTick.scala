package com.histmersion
package server

import api.automation.approvals.Approval as Wire
import api.kernel.Markdown
import domain.automation.approvals.ApprovalControllers
import domain.automation.autopilot.{AutopilotPolicy, AutopilotService}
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
      line = ApprovalDigestTick.Words.line(Wire.line(digest))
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

  private object Words extends Newtype[String, Pure]:
    private[ApprovalDigestTick] def line(digest: Markdown): QueueItem.Text =
      QueueItem.Text.lift.carried(carry(unwrap(lift.carried(digest)).take(1000)))

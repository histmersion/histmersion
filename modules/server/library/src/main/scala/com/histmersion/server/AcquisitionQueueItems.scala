package com.histmersion
package server

import api.automation.worklists.{QueueImported, QueueItem as WireItem}
import domain.automation.worklists.{QueueControllers, QueueItem}
import domain.kernel.problem.Problems
import domain.library.acquisition.{Worklist, WorklistService}
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, RequestedCreator}

final class AcquisitionQueueItems(worklist: WorklistService, authorizer: Authorizer)
    extends QueueControllers.Acquisitions:
  def patched(id: QueueItem.Id, patch: QueueItem.Patch, caller: Caller): Option[Either[Problems, WireItem]] =
    val known = Worklist.Id.lift.carried(id)
    held(known, caller).map(_.flatMap { _ =>
      authorizer
        .lend(Grant.LibraryWrite, caller.principal)(worklist.edit(known, AcquisitionQueueItems.edit(patch)))
        .flatten
        .map(AcquisitionQueueItems.wire)
    })

  def removed(id: QueueItem.Id, caller: Caller): Option[Either[Problems, WireItem]] =
    val known = Worklist.Id.lift.carried(id)
    held(known, caller).map(_.flatMap { _ =>
      authorizer
        .lend(Grant.LibraryWrite, caller.principal)(worklist.remove(known))
        .flatten
        .map(AcquisitionQueueItems.wire)
    })

  private def held(id: Worklist.Id, caller: Caller): Option[Either[Problems, Worklist.Item]] =
    authorizer.lend(Grant.LibraryWrite, caller.principal)(worklist.find(id)).flatten match
      case Left(problems) if problems.toVector.forall {
            case Worklist.Problem.Missing(_) => true
            case _                           => false
          } =>
        None
      case found => Some(found)

object AcquisitionQueueItems:
  def edit(patch: QueueItem.Patch): Worklist.Edit =
    Worklist.Edit(
      status = patch.status.flatMap(status => Worklist.Status.parse(Worklist.Status.Wire.lift.carried(status.wire))),
      text = patch.text.map(Worklist.Text.lift.carried(_)),
      topic = patch.topic.map(_.fold(Worklist.Topic(""))(Worklist.Topic.lift.carried(_))),
      reason = patch.reason.map(_.fold(Worklist.Reason(""))(Worklist.Reason.lift.carried(_))),
      goal = patch.goal.map(_.fold(Worklist.Goal(""))(Worklist.Goal.lift.carried(_))),
      closedBy = patch.closedJob.flatten.map(Worklist.Job.lift.carried(_)),
      actor = patch.actor.flatMap(actor => Worklist.Actor.parse(Worklist.Actor.Wire.lift.carried(actor.wire)))
    )

  def wire(item: Worklist.Item): WireItem =
    WireItem(
      id = WireItem.Id.lift.carried(item.id),
      list = QueueImported.List.lift.carried(QueueItem.List.Acquire.wire),
      text = WireItem.Text.lift.carried(item.text),
      topic = item.topic.map(WireItem.Topic.lift.carried(_)),
      status = WireItem.Status.lift.carried(item.status.wire),
      reason = item.reason.map(WireItem.Reason.lift.carried(_)),
      createdAt = Some(WireItem.At.lift.carried(item.created)),
      doneAt = item.done.map(WireItem.At.lift.carried(_)),
      goal = item.goal.map(WireItem.Goal.lift.carried(_)),
      createdBy = item.createdBy.map(WireItem.Job.lift.carried(_)),
      closedBy = item.closedBy.map(WireItem.Job.lift.carried(_)),
      creator = Some(RequestedCreator.creation(item.creator)),
      actor = item.actor.map(found => WireItem.Actor.lift.carried(found.wire))
    )

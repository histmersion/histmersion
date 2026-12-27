package com.histmersion
package domain.automation.managers

import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Instant

final case class SettledItems(goals: Map[Goal.Slug, SettledItems.Summary], recent: Vector[Manager.Item])
    derives CanEqual

object SettledItems:
  final case class Summary(lastDone: Option[Manager.Time], failed: Count, waiting: Count) derives CanEqual

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def size(of: Iterable[?]): Count = carry(of.size)
    private[automation] def counted(count: Count): Int = unwrap(count)

  type Window = Window.T
  object Window extends Newtype[Int, Pure]:
    private[automation] def counted(window: Window): Int = unwrap(window)

  def none: SettledItems = SettledItems(Map.empty, Vector.empty)

  def recentFirst: Ordering[Manager.Item] =
    Ordering.by[Manager.Item, (Long, Long)](item => (Times.millis(item.updated), Manager.Item.Id.rank(item.id))).reverse

  private[automation] def failing(status: Manager.Item.Status): Boolean =
    status == Manager.Item.Status.Failed || status == Manager.Item.Status.Stopped

  private[automation] def waitingPerson(item: Manager.Item): Boolean = item.hold.exists(_.untilApproval.isDefined)

  def summarized(
      managers: Vector[Manager],
      items: Vector[Manager.Item],
      kinds: Set[ManagerKindDefinition.Item],
      window: Window
  ): SettledItems =
    val goalOf = managers.flatMap(manager => manager.goal.map(manager.id -> _)).toMap
    val settled = items.filter(item => Manager.Item.Status.settled(item.status))
    SettledItems(
      goals = settled
        .groupBy(item => goalOf.get(item.manager))
        .collect { case (Some(goal), own) =>
          goal -> Summary(
            lastDone = own.filter(_.status == Manager.Item.Status.Done).map(_.updated).maxOption,
            failed = Count.size(own.filter(item => failing(item.status))),
            waiting = Count.size(own.filter(waitingPerson))
          )
        },
      recent = settled
        .filter(item => item.run.isDefined && kinds.contains(item.kind))
        .sorted(using recentFirst)
        .take(Window.counted(window))
    )

  private object Times extends Newtype[Instant, Pure]:
    private[SettledItems] def millis(time: Manager.Time): Long = unwrap(lift.carried(time)).toEpochMilli

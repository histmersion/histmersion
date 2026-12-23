package com.histmersion
package domain.automation.managers

import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final class RaisedTasks(queues: QueueService, creator: Creator) extends Supervisor.Tasks:
  def raised(task: Supervisor.Task): Either[Problems, Unit] =
    val text = RaisedTasks.Words.text(task)
    queues
      .listed(QueueItem.List.Tasks)
      .flatMap(open =>
        if open.exists(row => row.status == QueueItem.Status.Open && row.text == text && row.goal == task.goal) then
          Right(())
        else
          queues
            .addition(
              QueueItem.Addition(
                list = QueueItem.List.Tasks,
                text = text,
                topic = None,
                status = QueueItem.Status.Open,
                reason = Some(RaisedTasks.Words.reason(task)),
                createdAt = None,
                goal = task.goal,
                job = None
              )
            )(using creator)
            .map(_ => ())
      )

object RaisedTasks:
  private object Words extends Newtype[String, Pure]:
    private[RaisedTasks] def text(task: Supervisor.Task): QueueItem.Text =
      QueueItem.Text.lift.carried(
        carry(s"manager ${shown(task.manager)}: ${shown(task.target)}: ${shown(task.note)}")
      )
    private[RaisedTasks] def reason(task: Supervisor.Task): QueueItem.Reason =
      QueueItem.Reason.lift.carried(carry(shown(task.note)))
    private def shown[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String = unwrap(lift.carried(value))

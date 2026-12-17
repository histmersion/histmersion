package com.histmersion
package domain.automation.data

import domain.automation.goals.GoalControllers
import domain.automation.worklists.{QueueFile, QueueItem, QueueService}
import domain.kernel.problem.Problems
import util.data.mirror.{Export, Mirror}
import util.nonempty.NonEmptyVector

final class MetaMirror(queues: QueueService, goals: GoalControllers) extends Mirror.Notes:
  def name: Export.Name = MetaMirror.files.name

  def listed: Either[Problems, Vector[Export.Listed]] =
    Right(
      (QueueItem.List.values.toVector.map(MetaMirror.record) :+ MetaMirror.goals).map(Export.Listed(_, None))
    )

  def retired: Either[Problems, Vector[Export.Record]] = Right(Vector.empty)

  def note(record: Export.Record): Either[Problems, Mirror.Text] =
    if record == MetaMirror.goals then goals.file.map(file => Mirror.Text.lift.carried(file.text))
    else
      QueueItem.List.values.toVector
        .filter(list => MetaMirror.record(list) == record)
        .foldLeft[Option[QueueItem.List]](None)((found, list) => found.orElse(Some(list)))
        .toRight(NonEmptyVector.one(Export.Problem.Unregistered(name)))
        .flatMap(list => queues.listed(list).map(items => Mirror.Text.lift.carried(QueueFile.of(list, items).text)))

object MetaMirror:
  def files: Export = Export(Export.Name("meta"), Export.Placement.InDirectory(Export.Directory("meta")))

  def goals: Export.Record = Export.Record("GOALS")

  def record(list: QueueItem.List): Export.Record = list match
    case QueueItem.List.Acquire => Export.Record("ACQUIRE")
    case QueueItem.List.Tasks   => Export.Record("TASKS")
    case QueueItem.List.Log     => Export.Record("LOG")

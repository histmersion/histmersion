package com.histmersion
package domain.automation.worklists

import api.automation.worklists.{QueueImport, QueueImported}
import api.kernel.Markdown
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import util.nonempty.NonEmptyVector

final class QueueControllers(queues: QueueService):
  def exported(list: QueueImported.List): Either[Problems, Markdown] =
    for
      known <- QueueControllers.listed(list)
      items <- queues.listed(known)
    yield Markdown.lift.carried(QueueFile.of(known, items).text)

  def imported(list: QueueImported.List, request: QueueImport)(using
      Granted.ResearchWrite
  ): Either[Problems, QueueImported] =
    given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
    val mode =
      if request.replace.contains(QueueImport.Replace(literal = false)) then QueueFile.Mode.Merge
      else QueueFile.Mode.Replace
    for
      known <- QueueControllers.listed(list)
      counted <- queues.replace(QueueFile.parsed(known, QueueFile.Text.lift.carried(request.text)), mode)
    yield QueueImported(
      list = QueueImported.List.lift.carried(known.wire),
      items = QueueImported.Count.lift.rewrapped(counted.items),
      notes = QueueImported.Count.lift.rewrapped(counted.notes),
      replaced = QueueImported.Count.lift.rewrapped(counted.replaced)
    )

object QueueControllers:
  enum Problem extends KernelProblem derives CanEqual:
    case UnknownList(list: QueueImported.List)
    def outcome: Outcome = Outcome.Usage

  private def listed(list: QueueImported.List): Either[Problems, QueueItem.List] =
    QueueItem.List
      .read(QueueItem.Word.lift.carried(list))
      .toRight(NonEmptyVector.one(Problem.UnknownList(list)))

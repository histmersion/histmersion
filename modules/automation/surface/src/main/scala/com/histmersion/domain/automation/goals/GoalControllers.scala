package com.histmersion
package domain.automation.goals

import api.kernel.Markdown
import domain.automation.worklists.QueueService
import domain.kernel.problem.Problems

final class GoalControllers(goals: GoalService, queues: QueueService, titles: GoalsFile.Titles):
  def file: Either[Problems, GoalsFile] =
    for
      state <- goals.snapshot
      items <- queues.snapshot
      titled <- GoalsFile.titled(state, titles)
    yield GoalsFile.of(state, items, titled)

  def exported: Either[Problems, Markdown] = file.map(found => Markdown.lift.carried(found.text))

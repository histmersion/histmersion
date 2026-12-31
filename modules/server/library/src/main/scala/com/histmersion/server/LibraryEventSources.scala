package com.histmersion
package server

import config.library.LibraryConfig
import config.settings.Layers
import domain.automation.goals.{GoalService, PostgresGoalRepository}
import domain.catalogue.events.EventsControllers
import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import domain.library.search.{GoalLinks, PostgresEventSourceFilter}
import util.nonempty.NonEmptyVector
import util.settings.Setting

object LibraryEventSources:
  def postgres(transactor: Transactor): PostgresEventSourceFilter =
    PostgresEventSourceFilter(GoalLinks(GoalService(transactor, PostgresGoalRepository())))

  def paging(layers: Layers): Either[Problems, EventComponents.Paging] =
    LibraryConfig
      .settings(layers.resolved)
      .left
      .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.limits"))))
      .map(limits =>
        EventComponents.Paging(
          pageSize = EventsControllers.Limits.PageSize.lift.carried(limits.search),
          maxPage = EventsControllers.Limits.MaxPage.lift.carried(limits.maxPage)
        )
      )

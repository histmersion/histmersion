package com.histmersion.server

import com.histmersion.config.library.CoreBudgetConfig
import com.histmersion.config.settings.Layers
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.acquisition.CoreQuota
import com.histmersion.util.http.Http
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.{Graph, Hot, Live, Plan}
import com.histmersion.util.settings.Setting

object CoreBudgetBoot:
  def limits(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[CoreQuota.Limits]] =
    graph
      .node[CoreQuota.Limits](Plan.Name("core.budget"), Vector.empty, Vector(Plan.Key("histmersion.acquire.core")))(
        building =>
          CoreBudgetConfig
            .settings(building.config.resolved)
            .map(_.limits)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.acquire.core"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

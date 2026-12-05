package com.histmersion.server

import com.histmersion.config.settings.Layers
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.{Graph, Plan}
import com.histmersion.util.settings.{Reload, SettingsFile}

trait Reloading:
  def reload(): Either[Problems, Graph.Reload]

object Reloading:
  def apply(graph: Graph[Layers], file: SettingsFile, drain: Reload.Drain): Reloading =
    Implementation(graph = graph, file = file, drain = drain)

  final private class Implementation(graph: Graph[Layers], file: SettingsFile, drain: Reload.Drain) extends Reloading:
    def reload(): Either[Problems, Graph.Reload] =
      val before = graph.pinned(graph.config)
      for
        written <- file.read
        after <- before.reread(written).left.map(NonEmptyVector.one(_))
        changed = before.changed(after).map(key => Plan.Key.lift.carried(key)).toSet
        reloaded <- graph.reload(after, changed, drain.period)
      yield reloaded

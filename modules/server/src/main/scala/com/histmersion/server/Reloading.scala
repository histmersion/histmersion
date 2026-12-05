package com.histmersion.server

import com.histmersion.config.settings.{LayeredSettings, Layers}
import com.histmersion.util.http.Http
import com.histmersion.util.runtime.{Graph, Plan}
import com.histmersion.util.settings.{Page, Reload, Reloader}
import java.util.concurrent.locks.ReentrantLock

final class Reloading(graph: Graph[Layers, Http^{}], settings: LayeredSettings, drain: Reload.Drain)(using
    outbound: Http^
) extends Reloader:
  private val reloading = ReentrantLock()

  def reload(): Reload.Report =
    reloading.lock()
    try
      val running = graph.pinned(graph.config)
      settings.reread() match
        case Left(problems) =>
          unpublished(settings.file, Reload.Changes(Vector.empty, Vector.empty), Reload.Result.Refused(problems))
        case Right(after) =>
          val changes = Reload.Changes.of(settings.catalogue, running.changed(after))
          if changes.applied.isEmpty then unpublished(after.file, changes, Reload.Result.Unchanged)
          else
            graph.reload(
              after.keeping(running, changes.restartOnly),
              changes.applied.map(key => Plan.Key.lift.carried(key)).toSet,
              drain.period
            )(using outbound) match
              case Left(problems)  => unpublished(after.file, changes, Reload.Result.Refused(problems))
              case Right(reloaded) =>
                Reload.Report(
                  Reload.Generation.of(reloaded.generation),
                  after.file,
                  changes,
                  Reload.Result.of(reloaded)
                )
    finally reloading.unlock()

  private def unpublished(file: Page.File, changes: Reload.Changes, result: Reload.Result): Reload.Report =
    Reload.Report(Reload.Generation.of(graph.generation), file, changes, result)

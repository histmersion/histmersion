package com.histmersion
package domain.library.managers

import domain.automation.agents.RunOptions
import domain.automation.managers.{Cron, Manager}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class WatchAllowanceSuite extends FunSuite:
  private val settings = WatchKind.Settings(Cron.Text("@weekly"), Manager.Config.Count(1), Manager.Config.Count(5))

  private val optedIn = Manager.Config.empty.modify(_.autoIngest).setTo(Some(Manager.Config.Flag(literal = true)))

  private def allowed(
      config: Manager.Config,
      today: IngestBacklog.Count,
      shared: Option[IngestBacklog.Count]
  ): RunOptions = WatchKind.ingesting(config, settings, today, shared, None)

  test("S13: with the backlog wired, a sweep parks its picks and leaves the backlog its share of the allowance"):
    val waiting = WatchKind.Waiting(own = IngestBacklog.Count(2), all = IngestBacklog.Count(2))
    val parked = WatchKind.ingesting(optedIn, settings, IngestBacklog.Count(0), None, Some(waiting))
    assertEquals(parked.oaBacklog, Some(RunOptions.Switch.On))
    assertEquals(parked.autoIngest, Some(RunOptions.Count(3)))
    val full = WatchKind.Waiting(own = IngestBacklog.Count(9), all = IngestBacklog.Count(9))
    val none = WatchKind.ingesting(optedIn, settings, IngestBacklog.Count(0), None, Some(full))
    assertEquals((none.oaBacklog, none.autoIngest), (Some(RunOptions.Switch.On), None))
    assertEquals(
      WatchKind.ingesting(Manager.Config.empty, settings, IngestBacklog.Count(0), None, Some(waiting)),
      RunOptions.none
    )

  test("H3: an opted-in watcher's sweep may ingest what is left of its day: the cap less the day's ingests"):
    assertEquals(allowed(optedIn, IngestBacklog.Count(0), None).autoIngest, Some(RunOptions.Count(5)))
    assertEquals(allowed(optedIn, IngestBacklog.Count(2), None).autoIngest, Some(RunOptions.Count(3)))
    assertEquals(allowed(optedIn, IngestBacklog.Count(5), None).autoIngest, None)
    assertEquals(allowed(optedIn, IngestBacklog.Count(9), None).autoIngest, None)

  test("H3: the watcher's own cap wins over the setting, and the autopilot's shared allowance caps both"):
    val own = optedIn.modify(_.autoIngestPerDay).setTo(Some(Manager.Config.Count(2)))
    assertEquals(allowed(own, IngestBacklog.Count(0), None).autoIngest, Some(RunOptions.Count(2)))
    assertEquals(
      allowed(optedIn, IngestBacklog.Count(1), Some(IngestBacklog.Count(2))).autoIngest,
      Some(RunOptions.Count(2))
    )
    assertEquals(allowed(optedIn, IngestBacklog.Count(1), Some(IngestBacklog.Count(0))).autoIngest, None)

  test("H3: no sweep turns the ingest backlog on while nothing parks it, and a watcher not opted in ingests nothing"):
    assertEquals(allowed(optedIn, IngestBacklog.Count(0), None).oaBacklog, None)
    assertEquals(allowed(Manager.Config.empty, IngestBacklog.Count(0), None), RunOptions.none)

  test("law H3: over a day, the sweeps' allowances never add up to more than the cap"):
    val ingestedPerSweep = Vector(3, 0, 4, 1, 2, 5, 0, 1)
    val numbers = Vector(
      RunOptions.Count(1) -> 1,
      RunOptions.Count(2) -> 2,
      RunOptions.Count(3) -> 3,
      RunOptions.Count(4) -> 4,
      RunOptions.Count(5) -> 5
    )
    val total = ingestedPerSweep.foldLeft(0) { (spent, wanted) =>
      val granted = allowed(optedIn, IngestBacklog.Count.counting(Vector.fill(spent)(())), None).autoIngest
        .fold(0)(count => numbers.find(_._1 == count).fold(Int.MaxValue)(_._2))
      spent + wanted.min(granted)
    }
    assert(total <= 5, s"$total ingested in a day")

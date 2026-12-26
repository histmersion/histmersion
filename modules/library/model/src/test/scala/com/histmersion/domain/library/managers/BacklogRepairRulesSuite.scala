package com.histmersion
package domain.library.managers

import domain.automation.managers.Manager
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.library.Citekey
import domain.library.acquisition.{Candidate, Work, Worklist}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class BacklogRepairRulesSuite extends FunSuite:
  import IngestBacklog.Repair.*

  private val at = Manager.Time.at(Clock.fixed(Instant.parse("2026-12-26T10:00:00Z"), ZoneOffset.UTC))
  private val watcher = Manager.Id("watch:zq-walls")
  private val open = Facts(Candidate.OpenAccess.Open, watcher, Standing.Ingesting, None)

  test("an open-access sweep item of an ingesting watcher moves into its backlog"):
    assertEquals(action(open), Action.Move(None))

  test("a work the corpus holds leaves the list, whatever its watcher"):
    Standing.values.foreach(standing =>
      assertEquals(
        action(open.modify(_.inCorpus).setTo(Some(Citekey("zq_held"))).modify(_.standing).setTo(standing)),
        Action.Remove(Citekey("zq_held"))
      )
    )

  test("a closed work stays on the list even when the corpus holds it"):
    assertEquals(
      action(open.modify(_.access).setTo(Candidate.OpenAccess.Closed).modify(_.inCorpus).setTo(Some(Citekey("zq_x")))),
      Action.Keep(Kept.NoLegalCopyKnown)
    )

  test("a gone or manual watcher keeps the item, naming the watcher"):
    assertEquals(action(open.modify(_.standing).setTo(Standing.Gone)), Action.Keep(Kept.WatcherGone(watcher)))
    assertEquals(action(open.modify(_.standing).setTo(Standing.Manual)), Action.Keep(Kept.WatcherManual(watcher)))

  test("only a watcher that is not stopped and opted in to auto-ingest is ingesting"):
    val created = Manager(
      watcher,
      ManagerKindDefinition.Kind("watch"),
      None,
      Manager.State.Active,
      Manager.PauseRuns(literal = false),
      Manager.Config.empty.modify(_.autoIngest).setTo(Some(Manager.Config.Flag(literal = true))),
      status = None,
      cron = None,
      nextTick = None,
      created = at,
      updated = at,
      creator = Creator.unrecorded
    )
    assertEquals(Standing.of(None), Standing.Gone)
    assertEquals(Standing.of(Some(created)), Standing.Ingesting)
    assertEquals(Standing.of(Some(created.modify(_.state).setTo(Manager.State.Paused))), Standing.Ingesting)
    assertEquals(Standing.of(Some(created.modify(_.state).setTo(Manager.State.Stopped))), Standing.Manual)
    assertEquals(Standing.of(Some(created.modify(_.config).setTo(Manager.Config.empty))), Standing.Manual)

  test("a report counts its moves, removals and keeps; By falls back to the person"):
    val rows = Vector(
      Row(Worklist.Id(1), Work.Doi("10.5555/zq.1"), None, watcher, Action.Move(None)),
      Row(Worklist.Id(2), Work.Doi("10.5555/zq.2"), None, watcher, Action.Remove(Citekey("zq_2"))),
      Row(Worklist.Id(3), Work.Doi("10.5555/zq.3"), None, watcher, Action.Keep(Kept.NoLegalCopyKnown)),
      Row(Worklist.Id(4), Work.Doi("10.5555/zq.4"), None, watcher, Action.Keep(Kept.WatcherGone(watcher)))
    )
    val report = Report(Mode.Apply, rows, IngestBacklog.Count(0), IngestBacklog.Count(0))
    assertEquals(
      (report.moved, report.removed, report.kept),
      (IngestBacklog.Count(1), IngestBacklog.Count(1), IngestBacklog.Count(2))
    )
    assertEquals(By.named(None), By.person)
    assertEquals(By.named(Some(By("  "))), By.person)
    assertEquals(By.named(Some(By(" autopilot "))), By("autopilot"))

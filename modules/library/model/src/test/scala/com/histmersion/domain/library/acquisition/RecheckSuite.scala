package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator
import domain.library.Citekey
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class RecheckSuite extends FunSuite:
  private def at(text: String): Worklist.Time = Worklist.Time.of(Clock.fixed(Instant.parse(text), ZoneOffset.UTC))
  private def now: Worklist.Time = at("2026-12-13T10:00:00Z")
  private def generation: Attempt.Generation = Attempt.Generation("current")
  private def verdicts: Verdict.Settings = Verdict.Settings(
    every = Duration.ofDays(7),
    retry = Duration.ofHours(6),
    giveUpChecks = Verdict.Failures(5),
    giveUpAfter = Duration.ofDays(14)
  )
  private def settings: Recheck.Settings =
    Recheck.Settings(perPass = Recheck.Count(2), perDay = Recheck.Count(4), kept = Attempt.Kept(20))
  private def item(id: Int): Worklist.Item = Worklist.made(
    Worklist.Id.lift.carried(Count.of(id)),
    Worklist.Added(
      Worklist.Text("Get 10.5555/example"),
      None,
      Worklist.Status.Open,
      None,
      None,
      None,
      None,
      Creator.Manual(Creator.Part.Unrecorded)
    ),
    now
  )
  private def fact(id: Int, attempts: Vector[Attempt]): Recheck.Fact =
    Recheck.Fact(item(id), Recheck.Action.Fetch(Work.Doi("10.5555/example"), None), attempts)
  private def attempt(time: String, outcome: Attempt.Outcome, gen: Attempt.Generation = generation): Attempt = Attempt(
    at(time),
    Attempt.Trigger.Recheck,
    gen,
    outcome,
    Vector(
      Attempt.Answer(
        Attempt.Provider("fixture"),
        Attempt.Said.NotHeld,
        AcquisitionIssue(
          AcquisitionIssue.Group("fixture"),
          AcquisitionIssue.Kind("NotHeld"),
          AcquisitionIssue.Text("not held"),
          AcquisitionIssue.Value.Empty
        )
      )
    ),
    None
  )
  private def asked: Recheck.Asked = Recheck.Asked(Recheck.Mode.DryRun, Recheck.Scope.Due, None, None)

  test("the first DOI decides, preserving the original holder and distinguishing metadata from an original"):
    val first = Work.Doi("10.5555/first")
    val text = Worklist.Text("Get https://doi.org/10.5555/FIRST, then 10.5555/second.")
    val citekey = Citekey("zqa_held")
    assertEquals(Recheck.action(text, Map.empty), Recheck.Action.Fetch(first, None))
    assertEquals(
      Recheck.action(text, Map(first -> Recheck.Held(citekey, Recheck.Held.Original.Missing))),
      Recheck.Action.Fetch(first, Some(citekey))
    )
    assertEquals(
      Recheck.action(text, Map(first -> Recheck.Held(citekey, Recheck.Held.Original.Stored))),
      Recheck.Action.Close(first, citekey)
    )
    assertEquals(Recheck.action(Worklist.Text("A paper without a DOI"), Map.empty), Recheck.Action.NoDoi)

  test("a failure retries at the boundary, a no-copy check waits seven days and a new generation is due now"):
    val failed = Attempt.Outcome.Failed(
      NonEmptyVector.one(
        AcquisitionIssue(
          AcquisitionIssue.Group("fixture"),
          AcquisitionIssue.Kind("Failed"),
          AcquisitionIssue.Text("unavailable"),
          AcquisitionIssue.Value.Empty
        )
      )
    )
    assert(fact(1, Vector(attempt("2026-12-13T04:00:00Z", failed))).due(generation, verdicts, now))
    assert(!fact(1, Vector(attempt("2026-12-13T04:00:01Z", failed))).due(generation, verdicts, now))
    assert(fact(1, Vector(attempt("2026-12-06T10:00:00Z", Attempt.Outcome.NoCopy))).due(generation, verdicts, now))
    assert(!fact(1, Vector(attempt("2026-12-06T10:00:01Z", Attempt.Outcome.NoCopy))).due(generation, verdicts, now))
    assert(
      fact(1, Vector(attempt("2026-12-13T09:00:00Z", Attempt.Outcome.NoCopy, Attempt.Generation("old"))))
        .due(generation, verdicts, now)
    )

  test("closings are uncapped; never-checked items precede older checks with ids breaking ties"):
    val closing =
      Recheck.Fact(item(9), Recheck.Action.Close(Work.Doi("10.5555/example"), Citekey("zqa_held")), Vector.empty)
    val facts = Vector(
      fact(3, Vector.empty),
      fact(1, Vector(attempt("2026-12-01T10:00:00Z", Attempt.Outcome.NoCopy))),
      fact(2, Vector.empty),
      closing
    )
    val plan = Recheck.plan(facts, asked, generation, verdicts, settings, Recheck.Count(0), now)
    assertEquals(plan.closing, Vector(closing))
    assertEquals(plan.trying.map(_.item.id), Vector(Worklist.Id(2), Worklist.Id(3)))
    assertEquals(plan.open, Recheck.Count(4))
    assertEquals(plan.due, Recheck.Count(3))
    assertEquals(plan.allowance, Recheck.Count(2))
    val spent = Recheck.plan(facts, asked, generation, verdicts, settings, Recheck.Count(4), now)
    assertEquals(spent.closing, Vector(closing))
    assertEquals(spent.trying, Vector.empty)
    val all = Recheck.plan(
      facts,
      Recheck.Asked(Recheck.Mode.DryRun, Recheck.Scope.All, None, Some(Recheck.Count(0))),
      generation,
      verdicts,
      settings,
      Recheck.Count(4),
      now
    )
    assertEquals(all.trying.map(_.item.id), Vector(Worklist.Id(2), Worklist.Id(3), Worklist.Id(1)))
    assertEquals(Recheck.preview(closing).action, Recheck.Row.Action("would-close"))
    assertEquals(Recheck.preview(facts.headOption.getOrElse(fail("fact"))).action, Recheck.Row.Action("would-try"))

  test("an id limits the plan and the UTC daily count includes only tries, including completed items' histories"):
    val rows = Vector(
      attempt("2026-12-13T00:00:00Z", Attempt.Outcome.NoCopy),
      attempt("2026-12-12T23:59:59Z", Attempt.Outcome.NoCopy),
      attempt("2026-12-13T01:00:00Z", Attempt.Outcome.Closed(Attempt.Citekey("zqa_held"))),
      attempt("2026-12-13T02:00:00Z", Attempt.Outcome.Fetched(Attempt.Provider("fixture")))
    )
    assertEquals(Recheck.triedToday(rows, now), Recheck.Count(2))
    val selected = Recheck.plan(
      Vector(fact(2, Vector(rows.headOption.getOrElse(fail("attempt")))), fact(1, Vector.empty)),
      Recheck.Asked(Recheck.Mode.DryRun, Recheck.Scope.Due, Some(Worklist.Id(2)), Some(Recheck.Count(1))),
      generation,
      verdicts,
      settings,
      Recheck.Count(4),
      now
    )
    assertEquals(selected.trying.map(_.item.id), Vector(Worklist.Id(2)))
    assertEquals(selected.open, Recheck.Count(1))
    assertEquals(selected.allowance, Recheck.Count(1))

  test("the shared allowance reserves the backlog and subtracts today's fetched copies from the share"):
    assertEquals(
      Recheck.Count.shared(
        Recheck.Count(3),
        Recheck.Count(20),
        Recheck.Count(20),
        Recheck.Count(0),
        Recheck.Count(0),
        Recheck.Percent(20)
      ),
      Recheck.Count(3)
    )
    assertEquals(
      Recheck.Count.shared(
        Recheck.Count(9),
        Recheck.Count(19),
        Recheck.Count(20),
        Recheck.Count(2),
        Recheck.Count(1),
        Recheck.Percent(20)
      ),
      Recheck.Count(3)
    )
    assertEquals(
      Recheck.Count.shared(
        Recheck.Count(9),
        Recheck.Count(3),
        Recheck.Count(20),
        Recheck.Count(2),
        Recheck.Count(0),
        Recheck.Percent(20)
      ),
      Recheck.Count(1)
    )
    assertEquals(
      Recheck.Count.shared(
        Recheck.Count(9),
        Recheck.Count(3),
        Recheck.Count(20),
        Recheck.Count(4),
        Recheck.Count(0),
        Recheck.Percent(20)
      ),
      Recheck.Count(0)
    )
    assertEquals(
      Recheck.Count.shared(
        Recheck.Count(9),
        Recheck.Count(20),
        Recheck.Count(20),
        Recheck.Count(0),
        Recheck.Count(4),
        Recheck.Percent(20)
      ),
      Recheck.Count(0)
    )

  test("a resumed job skips checks at and after its original start, even with a new generation"):
    val checkpoint = Recheck.Checkpoint(Recheck.Scope.All, Recheck.Count(0), now)
    val untouched = fact(1, Vector.empty)
    val before = fact(2, Vector(attempt("2026-12-13T09:59:59Z", Attempt.Outcome.NoCopy)))
    val during = fact(3, Vector(attempt("2026-12-13T10:00:00Z", Attempt.Outcome.NoCopy)))
    val after = fact(4, Vector(attempt("2026-12-14T10:00:00Z", Attempt.Outcome.NoCopy)))
    assertEquals(Recheck.remaining(Vector(after, untouched, during, before), checkpoint), Vector(untouched, before))
    assertEquals(Recheck.Count.remaining(Recheck.Count(3), Recheck.Count(5)), Recheck.Count(0))

  private object Count extends Newtype[Int, Pure]:
    def of(value: Int): T = carry(value)

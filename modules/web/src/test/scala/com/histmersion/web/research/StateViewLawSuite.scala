package com.histmersion
package web.research

import api.library.acquisition.{Candidate, Research as Open, Worklist}
import kernel.boundary.dom.DomValue

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class StateViewLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private def at(text: String): Worklist.At = summon[DomValue[Worklist.At]].read(text).toOption.get

  private def id(number: Int): Worklist.Id = summon[DomValue[Worklist.Id]].read(number.toString).toOption.get

  private def count(number: Int): Candidate.Count = summon[DomValue[Candidate.Count]].read(number.toString).toOption.get

  private val now: Worklist.At = at("2026-12-28T12:00:00Z")

  private val verdicts: Gen[Open.Verdict] = Gen.oneOf(
    Open.Verdict.Unchecked(at("2026-12-28T11:00:00Z")),
    Open.Verdict.Unchecked(at("2026-12-28T18:00:00Z")),
    Open.Verdict.Converting(None),
    Open.Verdict.Retrying(count(2), at("2027-01-03T00:00:00Z"), Vector.empty),
    Open.Verdict.Stuck(count(5), at("2026-12-01T00:00:00Z"), Vector.empty),
    Open.Verdict.ManualDownload(None),
    Open.Verdict.Borrow,
    Open.Verdict.NoFreeCopy(at("2026-12-29T06:00:00Z")),
    Open.Verdict.NoIdentifier
  )

  private def acquisition(number: Int, verdict: Open.Verdict): Open.Item =
    Open.Item.Acquisition(
      id(number),
      Worklist.Text("a work\nsecond line"),
      verdict,
      None,
      summon[DomValue[Worklist.Tries]].read("1").toOption.get,
      None,
      None
    )

  private def task(number: Int, actor: Open.Actor): Open.Item =
    Open.Item.Task(id(number), Worklist.Text("a task"), actor, None, None)

  private val items: Gen[Vector[Open.Item]] = Gen.choose(0, 30).flatMap { size =>
    Gen
      .listOfN(
        size,
        Gen.oneOf(
          verdicts.map(acquisition(1, _)),
          Gen.oneOf(Open.Actor.Owner, Open.Actor.Agents).map(task(2, _))
        )
      )
      .map(_.toVector.zipWithIndex.map {
        case (Open.Item.Acquisition(_, text, verdict, last, tries, creator, goal), index) =>
          Open.Item.Acquisition(id(index), text, verdict, last, tries, creator, goal)
        case (Open.Item.Task(_, text, actor, creator, goal), index) =>
          Open.Item.Task(id(index), text, actor, creator, goal)
        case (other @ (Open.Item.Decision(_, _) | Open.Item.PausedRun(_, _, _, _, _)), _) => other
      })
  }

  private def state(found: Vector[Open.Item]): Open.State =
    Open.State(Open.Totals(owner = count(0), agents = count(0)), found, now)

  test("every open item sits in exactly one group: its next step when it waits for you, its time when not"):
    holds(Prop.forAll(items) { found =>
      val grouped = StateView.owned(state(found)).flatMap(_._2) ++ StateView.handled(state(found)).flatMap(_._2)
      grouped.map(StateView.key).sorted == found.map(StateView.key).sorted
    })

  test("the groups keep the steps' and times' order and drop the empty ones"):
    holds(Prop.forAll(items) { found =>
      val steps = StateView.owned(state(found)).map(_._1)
      val times = StateView.handled(state(found)).map(_._1)
      steps == StateView.Step.values.toVector.filter(steps.contains) &&
      times == StateView.When.values.toVector.filter(times.contains) &&
      StateView.owned(state(found)).forall(_._2.nonEmpty) && StateView.handled(state(found)).forall(_._2.nonEmpty)
    })

  test("narrowing by text keeps a subset, and no text keeps everything"):
    holds(Prop.forAll(items, Gen.oneOf("", "task", "work", "zzz", "Borrow")) { (found, typed) =>
      val narrowed = StateView.narrowed(state(found), typed).items
      val keys = found.map(StateView.key)
      narrowed.map(StateView.key).forall(keys.contains) &&
      StateView.narrowed(state(found), "").items.map(StateView.key) == keys
    })

  test("a verdict waits for you exactly when it has a next step"):
    holds(Prop.forAll(verdicts) { verdict =>
      (StateView.verdictWho(verdict) == Open.Actor.Owner) == StateView.verdictStep(verdict).isDefined
    })

  test("a check due now or before is now, within a day today, later after that"):
    assertEquals(StateView.when(None, now), StateView.When.Now)
    assertEquals(StateView.when(Some(at("2026-12-28T11:00:00Z")), now), StateView.When.Now)
    assertEquals(StateView.when(Some(at("2026-12-28T18:00:00Z")), now), StateView.When.Today)
    assertEquals(StateView.when(Some(at("2027-01-03T00:00:00Z")), now), StateView.When.Later)

  test("the totals read as master's line, and an item shows its first line"):
    val found =
      Open.State(Open.Totals(owner = count(3), agents = count(4)), Vector(acquisition(1, Open.Verdict.Borrow)), now)
    assertEquals(StateView.totals(found), "3 wait for you · 4 the agents will handle")
    assertEquals(StateView.firstLine(Worklist.Text("a work\nsecond line")), "a work")
    assertEquals(StateView.shown(now), "2026-12-28 12:00")

  test("a task handed over goes to the agents, and one taken back to the person"):
    assertEquals(StateView.written(StateView.handedTo(Open.Actor.Owner)), "agents")
    assertEquals(StateView.written(StateView.handedTo(Open.Actor.Agents)), "person")

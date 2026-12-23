package com.histmersion
package domain.automation.managers.hints

import domain.automation.agents.RunSteps
import domain.automation.managers.Manager
import domain.automation.workflows.{ManagerKindDefinition, ScriptedKind}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.Instant

final class HintEffectLawSuite extends FunSuite:
  import HintEffectLawSuite.*

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(1_000), property)
    assert(result.passed, result.status.toString)

  private def refusal(found: Either[Problems, Manager.Hint.Effect]): Vector[HintEffect.Refused] =
    found.left.toOption.toVector.flatMap(_.toVector).collect { case refused: HintEffect.Refused => refused }

  private def why: Problems -> HintProposals.Why = _ => HintProposals.Why("x")

  test("a person's hint may prioritise, hold or skip, never change the settings"):
    val asked = effect("config").modify(_.config).setTo(Some(settings(Manager.Config.Count(2))))
    assertEquals(
      refusal(HintEffect.checked(asked, HintEffect.By.Person, kind, None)),
      Vector(HintEffect.Refused.ConfigByPerson)
    )
    assert(HintEffect.checked(asked, HintEffect.By.Model, kind, None).isRight)

  test("a settings change names only keys the manager's kind accepts, and at least one"):
    val foreign =
      effect("config").modify(_.config).setTo(Some(Manager.Config.empty.modify(_.sweeps).setTo(Some(Vector.empty))))
    assertEquals(
      refusal(HintEffect.checked(foreign, HintEffect.By.Model, kind, None)),
      Vector(HintEffect.Refused.Settings(kind.kind, Vector(ManagerKindDefinition.SettingKey("sweeps"))))
    )
    val empty = effect("config").modify(_.config).setTo(Some(Manager.Config.empty))
    assertEquals(
      refusal(HintEffect.checked(empty, HintEffect.By.Model, kind, None)),
      Vector(HintEffect.Refused.NoSettings)
    )

  test("an item action needs something to act on, a hold its end, a readable date and a bounded priority"):
    assertEquals(
      refusal(HintEffect.checked(effect("skip"), HintEffect.By.Person, kind, None)),
      Vector(HintEffect.Refused.NoTargets)
    )
    val hold = effect("hold", "a")
    assertEquals(
      refusal(HintEffect.checked(hold, HintEffect.By.Person, kind, None)),
      Vector(HintEffect.Refused.NoUntil)
    )
    val unreadable = hold.modify(_.until).setTo(Some(Manager.Item.Hold.Until("next week")))
    assertEquals(
      refusal(HintEffect.checked(unreadable, HintEffect.By.Person, kind, None)),
      Vector(HintEffect.Refused.Unreadable(Manager.Item.Hold.Until("next week")))
    )
    val loud = effect("prioritise", "a").modify(_.priority).setTo(Some(Manager.Item.Priority(21)))
    assertEquals(
      refusal(HintEffect.checked(loud, HintEffect.By.Person, kind, None)),
      Vector(HintEffect.Refused.PriorityOutside(Manager.Item.Priority(21)))
    )
    assert(HintEffect.checked(effect("skip"), HintEffect.By.Person, kind, Some(Manager.Item.Target("a"))).isRight)

  test("law: the checked effect names the hint's item, keeps only its verb's fields and checks again to itself"):
    holds(Prop.forAll(effects) { asked =>
      val about = Some(Manager.Item.Target("about"))
      HintEffect.checked(asked, HintEffect.By.Model, kind, about) match
        case Left(_)        => true
        case Right(checked) =>
          val config = checked.action == Manager.Hint.Effect.Verb.Config.action
          (config || checked.targets.contains(Manager.Hint.Effect.Target("about"))) &&
          HintEffect.checked(checked, HintEffect.By.Model, kind, about) == Right(checked) &&
          (checked.priority.isEmpty || checked.action == Manager.Hint.Effect.Verb.Prioritise.action) &&
          (checked.until.isEmpty || checked.action == Manager.Hint.Effect.Verb.Hold.action)
    })

  test("law: prioritise raises the matched open items to the greater priority and adds the named ones not open"):
    holds(Prop.forAll(opens, Gen.chooseNum(-20, 20)) { (open, raw) =>
      val priority = Raw.priority(raw)
      val asked = effect("prioritise", "t1", "t9").modify(_.priority).setTo(Some(priority))
      val steps = HintEffect.steps(asked, hint, open, Map.empty)
      val raised = steps.collect { case HintEffect.Step.Raise(item, to) => item -> to }
      val added = steps.collect { case HintEffect.Step.Add(target, _, _) => target }
      val named = Set(Manager.Item.Target("t1"), Manager.Item.Target("t9"))
      raised.map(_._1.target).toSet == open.map(_.target).filter(named).toSet &&
      raised.forall((item, to) => to == Manager.Item.Priority.greater(one = item.priority, other = priority)) &&
      added.toSet == named.diff(open.map(_.target).toSet)
    })

  test("law: the steps do not depend on the order the open items were read in"):
    holds(Prop.forAll(opens, Gen.oneOf("prioritise", "hold", "skip")) { (open, verb) =>
      val asked = effect(verb, "t1", "t2", "t3").modify(_.until).setTo(Some(Manager.Item.Hold.Until("2030-01-01")))
      HintEffect.steps(asked, hint, open, Map.empty) == HintEffect.steps(asked, hint, open.reverse, Map.empty)
    })

  test("law: skip settles only open items it matches and adds nothing; hold holds them with the hint's reason"):
    holds(Prop.forAll(opens) { open =>
      val skipped = HintEffect.steps(effect("skip", "t1", "t2"), hint, open, Map.empty)
      val until = effect("hold", "t1").modify(_.until).setTo(Some(Manager.Item.Hold.Until("2030-01-01")))
      val held = HintEffect.steps(until, hint, open, Map.empty)
      skipped.forall {
        case HintEffect.Step.Skip(item) =>
          Set(Manager.Item.Target("t1"), Manager.Item.Target("t2")).contains(item.target)
        case HintEffect.Step.Raise(_, _) | HintEffect.Step.Add(_, _, _) | HintEffect.Step.Hold(_, _) |
            HintEffect.Step.Configure(_) =>
          false
      } && held.forall {
        case HintEffect.Step.Hold(item, hold) => item.target == Manager.Item.Target("t1") && hold.hint.contains(hint.id)
        case HintEffect.Step.Add(target, _, hold) =>
          target == Manager.Item.Target("t1") && hold.exists(_.hint.contains(hint.id))
        case HintEffect.Step.Raise(_, _) | HintEffect.Step.Skip(_) | HintEffect.Step.Configure(_) => false
      }
    })

  test("law: a selected target's priority is the greatest of its own and its standing prioritise hints'"):
    holds(Prop.forAll(Gen.chooseNum(-20, 20), Gen.chooseNum(-20, 20)) { (rawBase, rawHinted) =>
      val base = Raw.priority(rawBase)
      val hinted = Raw.priority(rawHinted)
      val prioritise =
        hint.modify(_.effect).setTo(Some(effect("prioritise", "t1").modify(_.priority).setTo(Some(hinted))))
      val skip = hint.modify(_.effect).setTo(Some(effect("skip", "t1")))
      val target = Manager.Item.Target("t1")
      val other = Manager.Item.Target("t2")
      HintEffect.boosted(base, target, None, Vector(prioritise, skip)) ==
        Manager.Item.Priority.greater(one = base, other = hinted) &&
        HintEffect.boosted(base, other, None, Vector(prioritise)) == base &&
        HintEffect.boosted(base, target, None, Vector.empty) == base &&
        HintEffect.boosted(base, target, None, Vector(skip, prioritise)) ==
        HintEffect.boosted(base, target, None, Vector(prioritise, skip))
    })

  test("a standing prioritise hint without a priority boosts a target its facet matches to the hinted priority"):
    val tagged =
      hint.modify(_.effect).setTo(Some(effect("prioritise").modify(_.tag).setTo(Some(Manager.Hint.Effect.Tag("Myth")))))
    val facet = HintEffect.Facet(Vector(Manager.Hint.Effect.Tag("myth")), Vector.empty, Vector.empty)
    assertEquals(
      HintEffect.boosted(Manager.Item.Priority(0), Manager.Item.Target("t1"), Some(facet), Vector(tagged)),
      Manager.Item.Priority.hinted
    )
    assertEquals(
      HintEffect.boosted(Manager.Item.Priority(0), Manager.Item.Target("t1"), None, Vector(tagged)),
      Manager.Item.Priority(0)
    )

  test("a tag matches the open items whose facets carry it, ignoring case"):
    val tagged = effect("skip").modify(_.tag).setTo(Some(Manager.Hint.Effect.Tag("Myth")))
    val first = item(Raw.id(1L), Raw.target("t1"), Manager.Item.Priority(0))
    val second = item(Raw.id(2L), Raw.target("t2"), Manager.Item.Priority(0))
    val facets = Map(
      Manager.Item.Target("t2") ->
        HintEffect.Facet(Vector(Manager.Hint.Effect.Tag(" myth ")), Vector.empty, Vector.empty)
    )
    assertEquals(HintEffect.steps(tagged, hint, Vector(first, second), facets), Vector(HintEffect.Step.Skip(second)))

  test("a model's answer: none proposes nothing; an unknown target goes back until the last round"):
    assertEquals(
      HintProposals.check(answer("none"), kind, Set.empty, None, RunSteps.Round.More, why),
      Right(HintProposals.Proposed(None, HintProposals.Why(""), Vector.empty))
    )
    val unknown = answer("skip", "t1", "zz")
    val known = Set(Manager.Item.Target("t1"))
    assert(HintProposals.check(unknown, kind, known, None, RunSteps.Round.More, why).isLeft)
    val last = HintProposals.check(unknown, kind, known, None, RunSteps.Round.Last, why)
    assertEquals(last.toOption.flatMap(_.effect).map(_.targets), Some(Vector(Manager.Hint.Effect.Target("t1"))))
    assertEquals(last.toOption.map(_.dropped.size), Some(1))

  test("a model's settings are parsed and checked against the kind; a bad one goes back, then proposes nothing"):
    val asked = answer("config").modify(_.settings).setTo(Vector(Manager.Config.Spec("max-runs=3")))
    val checked = HintProposals.check(asked, kind, Set.empty, None, RunSteps.Round.More, why)
    assertEquals(
      checked.toOption.flatMap(_.effect).flatMap(_.config).flatMap(_.maxRuns),
      Some(Manager.Config.Count(3))
    )
    val bad = answer("config").modify(_.settings).setTo(Vector(Manager.Config.Spec("max-runs=many")))
    assert(HintProposals.check(bad, kind, Set.empty, None, RunSteps.Round.More, why).isLeft)
    val last = HintProposals.check(bad, kind, Set.empty, None, RunSteps.Round.Last, why)
    assertEquals(last.toOption.map(_.effect), Some(None))

object HintEffectLawSuite:
  def kind: ScriptedKind = ScriptedKind(
    ManagerKindDefinition.Kind("scripted"),
    Vector(ScriptedKind.runless(ManagerKindDefinition.Item("thing"), ManagerKindDefinition.JobType.Wire("thing"))),
    Vector(ManagerKindDefinition.SettingKey("maxRuns"), ManagerKindDefinition.SettingKey("rounds"))
  )

  def at: Manager.Time = Manager.Time.stamped(Instant.parse("2026-12-22T10:00:00Z"))

  def hint: Manager.Hint = Manager.Hint(
    id = Manager.Hint.Id(7L),
    manager = Manager.Id("m"),
    item = None,
    text = Manager.Hint.Text("do t1 first"),
    effect = None,
    author = Manager.Hint.Author("person"),
    standing = Manager.Hint.Standing.Standing,
    created = at,
    retired = None,
    creator = Creator.unrecorded
  )

  def settings(maxRuns: Manager.Config.Count): Manager.Config =
    Manager.Config.empty.modify(_.maxRuns).setTo(Some(maxRuns))

  def effect(action: String, targets: String*): Manager.Hint.Effect = Manager.Hint.Effect(
    action = Raw.action(action),
    targets = targets.toVector.map(Raw.named),
    tag = None,
    topic = None,
    goal = None,
    until = None,
    untilSource = None,
    priority = None,
    config = None
  )

  def answer(action: String, targets: String*): HintProposals.Answer = HintProposals.Answer(
    action = Raw.action(action),
    why = HintProposals.Why(""),
    targets = targets.toVector.map(Raw.named),
    tag = None,
    until = None,
    untilSource = None,
    priority = None,
    settings = Vector.empty
  )

  def item(id: Manager.Item.Id, target: Manager.Item.Target, priority: Manager.Item.Priority): Manager.Item =
    Manager.Item(
      id = id,
      manager = Manager.Id("m"),
      kind = ManagerKindDefinition.Item("thing"),
      target = target,
      status = Manager.Item.Status.Pending,
      priority = priority,
      attempts = Manager.Item.Attempts.none,
      failures = Manager.Item.Failures.none,
      run = None,
      evaluated = None,
      notBefore = None,
      hold = None,
      state = Manager.Item.State.empty,
      outcome = None,
      origin = Manager.Item.Origin.Selection,
      created = at,
      updated = at
    )

  def opens: Gen[Vector[Manager.Item]] =
    for
      size <- Gen.chooseNum(0, 6)
      priorities <- Gen.listOfN(size, Gen.chooseNum(-20, 20))
    yield priorities.zipWithIndex.toVector.map((priority, index) =>
      item(Raw.id(index.toLong + 1), Raw.target(s"t${index + 1}"), Raw.priority(priority))
    )

  def effects: Gen[Manager.Hint.Effect] =
    for
      verb <- Gen.oneOf("prioritise", "hold", "skip", "config", "none", "wat")
      targets <- Gen.listOf(Gen.oneOf("t1", "t2", " t3 ", ""))
      until <- Gen.option(Gen.oneOf("2030-01-01", "never"))
      priority <- Gen.option(Gen.chooseNum(-30, 30))
      rounds <- Gen.option(Gen.chooseNum(0, 9))
    yield effect(verb, targets*)
      .modify(_.until)
      .setTo(until.map(Raw.until))
      .modify(_.priority)
      .setTo(priority.map(Raw.priority))
      .modify(_.config)
      .setTo(rounds.map(found => Manager.Config.empty.modify(_.rounds).setTo(Some(Raw.count(found)))))

  private object Raw extends Newtype[String, Pure]:
    def action(raw: String): Manager.Hint.Effect.Action = Manager.Hint.Effect.Action.lift.carried(carry(raw))
    def named(raw: String): Manager.Hint.Effect.Target = Manager.Hint.Effect.Target.lift.carried(carry(raw))
    def target(raw: String): Manager.Item.Target = Manager.Item.Target.lift.carried(carry(raw))
    def until(raw: String): Manager.Item.Hold.Until = Manager.Item.Hold.Until.lift.carried(carry(raw))
    def priority(raw: Int): Manager.Item.Priority = Counted.priority(raw)
    def count(raw: Int): Manager.Config.Count = Counted.count(raw)
    def id(raw: Long): Manager.Item.Id = Ids.item(raw)

  private object Counted extends Newtype[Int, Pure]:
    def priority(raw: Int): Manager.Item.Priority = Manager.Item.Priority.lift.carried(carry(raw))
    def count(raw: Int): Manager.Config.Count = Manager.Config.Count.lift.carried(carry(raw))

  private object Ids extends Newtype[Long, Pure]:
    def item(raw: Long): Manager.Item.Id = Manager.Item.Id.lift.carried(carry(raw))

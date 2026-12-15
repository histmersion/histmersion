package com.histmersion
package util.data.exchange

import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.registry.{Contribution, Registry}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class MergeRuleSetSuite extends FunSuite:
  import MergePlannerSuite.*

  private def contribution(name: String): Contribution = Contribution(
    Text.owner(name),
    Vector.empty,
    carried = Vector(
      Entry(
        Text.entry(name),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(1))),
        Vector.empty
      )
    )
  )
  private def registry: Registry = Registry
    .from(Vector(contribution("first"), contribution("second"), contribution("media")))
    .fold(problem => fail(problem.toString), identity)
  private def request: MergePlanner.Request = MergePlanner.Request(manifest, Vector.empty, Vector.empty, None, settings)
  private def foundation: MergeRule.Set.Foundation = new MergeRule.Set.Foundation:
    def detached: Either[Problems, MergeRule.Set.Base] =
      val input = in(Vector.empty)
      Right(MergeRule.Set.Base(input.here, Map.empty, Map.empty, Set.empty, Set.empty, Map.empty, Vector.empty))
  private def snapshots[C^](bindings: Vector[PlanRules^{C}]): MergePlanner.Snapshots^ =
    MergeRule.Set.of[C](registry, bindings, foundation).fold(problems => fail(problems.toString), identity)
  private def bound(
      name: String,
      trace: AtomicReference[Vector[String]],
      foreign: Vector[BundlePlan.Line] = Vector.empty
  ): PlanRules = new PlanRules:
    final private case class Captured(request: MergePlanner.Request) extends PlanRules.Detached
    def owner: Contribution.Owner = contribution(name).owner
    def entries: Vector[Entry] = contribution(name).carried
    def detached(request: MergePlanner.Request): Either[Problems, PlanRules.Detached] =
      val _ = trace.updateAndGet(_ :+ ("capture " + name))
      Right(Captured(request))
    def materialized(request: MergePlanner.Request, detached: PlanRules.Detached): Either[Problems, PlanRun] =
      assertEquals(detached, Captured(request))
      val _ = trace.updateAndGet(_ :+ ("materialize " + name))
      Right(new Run(owner = owner, foreign = foreign))

  test("capture and materialization each follow owner registration order"):
    val trace = AtomicReference(Vector.empty[String])
    val rules = snapshots(Vector(bound("second", trace), bound("first", trace)))
    val result = for
      detached <- rules.detached(request)
      input <- rules.materialized(request, detached)
    yield input.runs.runs.map(_.owner)
    assertEquals(result, Right(Vector(Contribution.Owner("first"), Contribution.Owner("second"))))
    assertEquals(trace.get(), Vector("capture first", "capture second", "materialize first", "materialize second"))

  test("an absent media binding refuses media input without blocking other owners"):
    val trace = AtomicReference(Vector.empty[String])
    val rules = snapshots(Vector(bound("first", trace)))
    val other =
      request.modify(_.entries).setTo(Vector(PlanMerge.Entry(Entry.Name("first.ndjson"), Bundle.Payload("{}"))))
    assert(rules.detached(other).isRight)
    val media =
      request.modify(_.entries).setTo(Vector(PlanMerge.Entry(Entry.Name("media.ndjson"), Bundle.Payload("{}"))))
    assertEquals(
      rules.detached(media).left.toOption.map(_.toVector),
      Some(Vector(MergeRule.Set.Refused.MissingBinding(Entry.Name("media.ndjson"))))
    )

  test("detached input cannot be reused with changed resolutions or entries"):
    val rules = snapshots(Vector.empty)
    val detached = rules.detached(request).fold(problems => fail(problems.toString), identity)
    val changed = request.modify(_.editions).setTo(Some(PlanQuestions.Editions.Merge))
    assertEquals(
      rules.materialized(changed, detached).left.toOption.map(_.toVector),
      Some(Vector(MergeRule.Set.Refused.ChangedRequest))
    )

  test("a tombstone also requires the declared owning feature's snapshot"):
    val trace = AtomicReference(Vector.empty[String])
    val owner = contribution("second")
      .modify(_.mergeRules)
      .setTo(
        Vector(
          MergeRule(Kind.Source, None, MergeRule.Referable.Yes, MergeRule.Planning.Active)
        )
      )
    val declared = Registry.from(Vector(contribution("first"), owner)).fold(problem => fail(problem.toString), identity)
    val deleted = line(uid(1), PlanRelabels.Label("deleted"), BundlePlan.Rev.deleted)
      .modify(_.presence)
      .setTo(BundlePlan.Presence.Deleted)
    val rules = MergeRule.Set
      .of(declared, Vector(bound("first", trace, Vector(deleted))), foundation)
      .fold(problems => fail(problems.toString), identity)
    val result = for
      detached <- rules.detached(request)
      input <- rules.materialized(request, detached)
    yield input
    assertEquals(
      result.left.toOption.map(_.toVector),
      Some(Vector(MergeRule.Set.Refused.MissingBinding(Kind.Source.entry)))
    )

  test("duplicate bindings and foreign owner entries are rejected before capture"):
    val trace = AtomicReference(Vector.empty[String])
    val first = bound("first", trace)
    assertEquals(
      MergeRule.Set.of(registry, Vector(first, first), foundation).left.toOption.map(_.toVector),
      Some(Vector(MergeRule.Set.Refused.DuplicateOwner(first.owner)))
    )
    val unknown = bound("unknown", trace)
    assertEquals(
      MergeRule.Set.of(registry, Vector(unknown), foundation).left.toOption.map(_.toVector),
      Some(Vector(MergeRule.Set.Refused.UnknownOwner(unknown.owner)))
    )
    assertEquals(trace.get(), Vector.empty)

  test("planning binds the owner's registered entry metadata"):
    val trace = AtomicReference(Vector.empty[String])
    val first = bound("first", trace)
    val wrong = new PlanRules:
      def owner: Contribution.Owner = first.owner
      def entries: Vector[Entry] = first.entries.map(
        _.modify(_.steps)
          .setTo(Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(2))))
      )
      def detached(request: MergePlanner.Request): Either[Problems, PlanRules.Detached] = first.detached(request)
      def materialized(request: MergePlanner.Request, detached: PlanRules.Detached): Either[Problems, PlanRun] =
        first.materialized(request, detached)
    assertEquals(
      MergeRule.Set.of(registry, Vector(wrong), foundation).left.toOption.map(_.toVector),
      Some(Vector(MergeRule.Set.Refused.WrongEntry(Entry.Name("first.ndjson"))))
    )
    assertEquals(trace.get(), Vector.empty)

  private object Text extends Newtype[String, Pure]:
    def owner(name: String): Contribution.Owner = Contribution.Owner.lift.carried(carry(name))
    def entry(name: String): Entry.Name = Entry.Name.lift
      .parsed(carry(name + ".ndjson"))
      .fold(problem => fail(problem.toString), identity)

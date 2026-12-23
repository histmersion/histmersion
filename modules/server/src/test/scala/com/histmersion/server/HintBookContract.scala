package com.histmersion
package server

import domain.automation.approvals.{ApprovalService, DecisionState}
import domain.automation.managers.{Cron, Manager, ManagerService}
import domain.automation.managers.hints.{HintApproval, HintBook, HintEffect, HintStorage}
import domain.automation.subjects.{Approval, Goal}
import domain.automation.workflows.{ManagerKindDefinition, WorkflowDefinition}
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.SharedTransactor

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

abstract class HintBookContract extends FunSuite:
  import HintBookContract.*

  protected def withBook[A](use: HintBookContract.World => A): A

  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))
  private inline given granted: Granted[Permission.ResearchWrite] = Granted.ResearchWrite(Principal.Local)

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def id(added: HintBook.Added): Approval.Id = added.outcome match
    case HintBook.Effected.Proposed(found)                      => found
    case HintBook.Effected.Noted | HintBook.Effected.Applied(_) => fail("the hint opened no approval")

  private def manager(world: World): Manager =
    ok(
      world.managers.create(
        ManagerService.Created(
          Manager.Id("review"),
          Kind.kind,
          Option.empty[Goal.Slug],
          Manager.State.Active,
          Manager.PauseRuns(literal = false),
          Manager.Config.empty,
          Option.empty[Cron.Text],
          Option.empty[Cron.Time]
        )
      )
    )

  private def item(world: World, target: Manager.Item.Target, priority: Manager.Item.Priority): Manager.Item =
    ok(
      world.managers.add(
        Manager.Item.Added(
          Manager.Item.Key(Manager.Id("review"), Kind.item, target),
          priority,
          None,
          Manager.Item.State.empty,
          Manager.Item.Origin.Selection
        )
      )
    )

  private def asked(effect: Option[Manager.Hint.Effect], by: HintEffect.By): HintBook.Asked = HintBook.Asked(
    manager = Manager.Id("review"),
    text = Manager.Hint.Text("do the first one first"),
    item = None,
    effect = effect,
    standing = Manager.Hint.Standing.Standing,
    author = Manager.Hint.Author("person"),
    by = by
  )

  private def effects(world: World): ApprovalService.Effects =
    val effect = HintApproval(world.book)
    new ApprovalService.Effects:
      def validate(record: ApprovalService.Record): Either[Problems, Unit] =
        HintStorage.approvals.read(record).map(_ => ())
      def apply(
          record: ApprovalService.Record
      )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result] = effect(record)
      def failed(problems: Problems): ApprovalService.Result = ApprovalService.Result("owner refused")

  test("a person's hint applies at once: the named open item is raised and a named new target is added"):
    withBook { world =>
      val _ = manager(world)
      val low = item(world, Manager.Item.Target("a"), Manager.Item.Priority(1))
      val added = ok(world.book.add(asked(Some(prioritise("a", "b")), HintEffect.By.Person)))
      assertEquals(added.outcome, HintBook.Effected.Applied(HintBook.Count.lift.carried(Counted.of(2))))
      assertEquals(ok(world.managers.item(low.id)).priority, Manager.Item.Priority(5))
      val fresh =
        ok(world.managers.itemFor(Manager.Item.Key(Manager.Id("review"), Kind.item, Manager.Item.Target("b"))))
      assertEquals(fresh.map(_.origin), Some(Manager.Item.Origin.Hint))
      assertEquals(
        ok(world.managers.hint(added.hint.id)).effect.map(_.action),
        Some(Manager.Hint.Effect.Verb.Prioritise.action)
      )
      assert(
        ok(world.managers.events(Manager.Id("review"), None, Manager.Event.Limit(10)))
          .exists(_.kind == Manager.Event.Kind.Hinted)
      )
    }

  test("a person's hint cannot change the settings, and a refused hint writes nothing"):
    withBook { world =>
      val _ = manager(world)
      assert(world.book.add(asked(Some(configure), HintEffect.By.Person)).isLeft)
      assertEquals(ok(world.managers.hints(Manager.Id("review"), Manager.Hint.Listed.Every)), Vector.empty)
      assertEquals(ok(world.approvals.snapshot), Vector.empty)
    }

  test("a model's proposal changes nothing until a person approves it, then applies with the decision"):
    withBook { world =>
      val _ = manager(world)
      val first = item(world, Manager.Item.Target("a"), Manager.Item.Priority(0))
      val added = ok(world.book.add(asked(Some(hold("a")), HintEffect.By.Model)))
      val approval = id(added)
      assertEquals(ok(world.managers.item(first.id)).status, Manager.Item.Status.Pending)
      assertEquals(ok(world.managers.hint(added.hint.id)).effect, None)
      val decided = ok(world.approvals.decide(approval, ApprovalService.Decision.Approve, None)(effects(world)))
      assertEquals(decided.state, DecisionState.Approved)
      val held = ok(world.managers.item(first.id))
      assertEquals(held.status, Manager.Item.Status.Held)
      assertEquals(held.hold.flatMap(_.hint), Some(added.hint.id))
      assert(ok(world.managers.hint(added.hint.id)).effect.nonEmpty)
    }

  test("an approved settings proposal is checked against the manager as it is then and merged into its settings"):
    withBook { world =>
      val _ = manager(world)
      val added = ok(world.book.add(asked(Some(configure), HintEffect.By.Model)))
      val _ = ok(world.approvals.decide(id(added), ApprovalService.Decision.Approve, None)(effects(world)))
      assertEquals(ok(world.managers.found(Manager.Id("review"))).config.rounds, Some(Manager.Config.Count(3)))
    }

  test("a rejected proposal applies nothing; a proposal whose hint was retired fails and applies nothing"):
    withBook { world =>
      val _ = manager(world)
      val first = item(world, Manager.Item.Target("a"), Manager.Item.Priority(0))
      val rejected = ok(world.book.add(asked(Some(skip("a")), HintEffect.By.Model)))
      val retired = ok(world.book.add(asked(Some(skip("a")), HintEffect.By.Model)))
      val no = ok(world.approvals.decide(id(rejected), ApprovalService.Decision.Reject, None)(effects(world)))
      assertEquals(no.state, DecisionState.Rejected)
      val _ = ok(world.book.retired(Manager.Id("review"), retired.hint.id))
      val failed = ok(world.approvals.decide(id(retired), ApprovalService.Decision.Approve, None)(effects(world)))
      assertEquals(failed.state, DecisionState.Failed)
      assertEquals(ok(world.managers.item(first.id)).status, Manager.Item.Status.Pending)
      assertEquals(ok(world.managers.live(Manager.Id("review"), None)).map(_.id), Vector(rejected.hint.id))
    }

  test("a person's skip stops only the open items it names"):
    withBook { world =>
      val _ = manager(world)
      val first = item(world, Manager.Item.Target("a"), Manager.Item.Priority(0))
      val second = item(world, Manager.Item.Target("b"), Manager.Item.Priority(0))
      val _ = ok(world.book.add(asked(Some(skip("a")), HintEffect.By.Person)))
      assertEquals(ok(world.managers.item(first.id)).status, Manager.Item.Status.Stopped)
      assertEquals(ok(world.managers.item(second.id)).status, Manager.Item.Status.Pending)
    }

object HintBookContract:
  final case class World(
      managers: ManagerService,
      approvals: ApprovalService,
      book: HintBook,
      transaction: SharedTransactor
  )

  def book(managers: ManagerService, approvals: ApprovalService, transaction: SharedTransactor): HintBook =
    HintBook(managers, approvals, Vector(Kind), HintEffect.Facets.none, HintStorage.approvals, transaction)

  private def effect(action: Manager.Hint.Effect.Action, targets: Vector[Manager.Hint.Effect.Target]) =
    Manager.Hint.Effect(
      action = action,
      targets = targets,
      tag = None,
      topic = None,
      goal = None,
      until = None,
      untilSource = None,
      priority = None,
      config = None
    )

  def prioritise(targets: String*): Manager.Hint.Effect =
    effect(Manager.Hint.Effect.Action("prioritise"), targets.toVector.map(Named.target))

  def hold(targets: String*): Manager.Hint.Effect =
    effect(Manager.Hint.Effect.Action("hold"), targets.toVector.map(Named.target))
      .modify(_.until)
      .setTo(Some(Manager.Item.Hold.Until("2030-01-01")))

  def skip(targets: String*): Manager.Hint.Effect =
    effect(Manager.Hint.Effect.Action("skip"), targets.toVector.map(Named.target))

  def configure: Manager.Hint.Effect =
    effect(Manager.Hint.Effect.Action("config"), Vector.empty)
      .modify(_.config)
      .setTo(Some(Manager.Config.empty.modify(_.rounds).setTo(Some(Manager.Config.Count(3)))))

  private object Named extends Newtype[String, Pure]:
    def target(raw: String): Manager.Hint.Effect.Target = Manager.Hint.Effect.Target.lift.carried(carry(raw))

  private object Counted extends Newtype[Int, Pure]:
    def of(raw: Int): Counted.T = carry(raw)

  object Kind extends ManagerKindDefinition:
    def item: ManagerKindDefinition.Item = ManagerKindDefinition.Item("article-review")
    def kind: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("review")
    def creator: Creator = Creator.unrecorded
    def actsAs: SystemRole = SystemRole.ResearchKinds
    def items: Vector[ManagerKindDefinition.ItemKind] = Vector(
      ManagerKindDefinition.ItemKind(
        item,
        ManagerKindDefinition.Work.Pipeline(WorkflowDefinition.Id("review-article")),
        ManagerKindDefinition.JobType(
          ManagerKindDefinition.JobType.Wire("review"),
          ManagerKindDefinition.JobType.Label("review"),
          ManagerKindDefinition.JobType.Priority(0),
          ManagerKindDefinition.JobType.Weight(1)
        ),
        ManagerKindDefinition.ItemKind.Model.Uses,
        Vector.empty,
        Vector.empty
      )
    )
    def cron: Option[Cron.Text] = None
    def defaults: Manager.Config = Manager.Config.empty
    def settingsKeys: Vector[ManagerKindDefinition.SettingKey] =
      Vector(ManagerKindDefinition.SettingKey("rounds"), ManagerKindDefinition.SettingKey("maxRuns"))
    def target(item: ManagerKindDefinition.Item, asked: Manager.Item.Target): Either[Problems, Manager.Item.Target] =
      Right(asked)
    def expand(
        manager: Manager,
        item: ManagerKindDefinition.Item,
        asked: Vector[Manager.Item.Target],
        site: ManagerKindDefinition.Site
    ): Either[Problems, ManagerKindDefinition.Expansion] =
      Right(ManagerKindDefinition.Expansion(Vector.empty, Vector.empty))
    def added(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] =
      Right(())
    def fire(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
      Right(Vector.empty)
    def refill(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
      Right(Vector.empty)
    def dispatch(
        manager: Manager,
        item: Manager.Item,
        site: ManagerKindDefinition.Site
    ): Either[Problems, ManagerKindDefinition.Dispatch] =
      Right(ManagerKindDefinition.Dispatch.Wait(ManagerKindDefinition.Note("contract")))
    def evaluate(
        manager: Manager,
        item: Manager.Item,
        settled: ManagerKindDefinition.Settled,
        site: ManagerKindDefinition.Site
    ): Either[Problems, ManagerKindDefinition.Verdict] =
      Right(ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("done"), item.state))
    def afterDone(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] =
      Right(())
    def marks(item: Manager.Item): Vector[ManagerKindDefinition.Mark] = Vector.empty

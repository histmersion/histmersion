package com.histmersion
package server

import domain.automation.agents.{Checkpoint, Lease, RunService}
import domain.automation.approvals.{ApprovalRunFacts, ApprovalService, DecisionState}
import domain.automation.autopilot.{
  ApprovalOwners,
  ArticlePlanCheck,
  ArticlePublishCheck,
  AutoDecisions,
  AutopilotService,
  CheckedDecisions,
  Ruling
}
import domain.automation.managers.{Cron, Manager, ManagerService}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.workflows.{Housework, ManagerKindDefinition}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import kernel.Newtype
import operations.grant.{Authorizer, Grant}
import util.database.SharedTransactor
import util.jobs.RunJobs
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Clock

abstract class AutopilotWorkContract extends FunSuite:
  import AutopilotWorkContract.*

  protected def withWork[A](use: AutopilotWorkContract.World => A): A

  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def manager(world: World, autoApprove: Option[Manager.Config.Flag]): Manager =
    ok(
      world.managers.create(
        ManagerService.Created(
          seed,
          ManagerKindDefinition.Kind("seed"),
          Option.empty[Goal.Slug],
          Manager.State.Active,
          Manager.PauseRuns(literal = false),
          Manager.Config.empty.modify(_.autoApprove).setTo(autoApprove),
          Option.empty[Cron.Text],
          Option.empty[Cron.Time]
        )
      )
    )

  private def run(world: World, managed: Boolean): RunService.Record =
    val lease = world.storage.leases.claim(Lease.Name.agents, LeaseServiceContract.A, LeaseServiceContract.Ttl) match
      case Right(Lease.Standing.Taken(held))   => held
      case Right(Lease.Standing.Renewed(held)) => held
      case other                               => fail(other.toString)
    ok(
      world.storage.runs.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("propose-articles"),
          RunJobs.Target("goal-a"),
          RunJobs.Document("{}"),
          RunJobs.Dry.Yes,
          specification =
            if managed then RunJobs.Specification.empty.modify(_.manager).setTo(Some(RunJobs.Manager("seed:goal-a")))
            else RunJobs.Specification.empty
        )
      )
    )

  private def plan(world: World, of: RunService.Record): ApprovalService.Record =
    ok(
      world.approvals.open(
        ApprovalService.Proposed(
          CheckedDecisions.articlePlan,
          Subject("goal-a"),
          Some(ApprovalRunFacts.id(of)),
          Some(Checkpoint.Seq.first),
          ApprovalService.Payload("{}")
        )
      )
    )

  private def worker(world: World, mode: AutoDecisions.Mode, permitted: Boolean): AutoApprovals =
    val owners = ApprovalOwners(world.storage.runs, world.managers)
    val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] =
        if permitted && principal == Principal.System(SystemRole.Autopilot) then Set(Grant.ResearchWrite.name)
        else Set.empty)
    AutoApprovals(
      CheckedDecisions(
        world.transaction,
        world.approvals,
        Approving,
        CheckedDecisions.Goals.unranked,
        owners,
        Settling,
        clock
      ),
      owners,
      Some(world.managers),
      world.queues,
      authorizer,
      Live.fixed(CheckedDecisionsContract.rules(mode, perDay = 5)),
      clock
    )

  private def facts(drainage: AutoDecisions.Drainage): Housework.Facts = Housework.Facts(
    now = AutopilotService.At.now(clock),
    last = None,
    switch = AutopilotService.Switch.On,
    drainage = drainage,
    quiet = Housework.Quiet.Idle
  )

  private def approvalEvents(world: World): Vector[Manager.Event] =
    ok(world.managers.events(seed, None, Manager.Event.Limit(50))).filter(_.kind == Manager.Event.Kind.Approval)

  private def logged(world: World): Vector[String] =
    ok(world.queues.listed(QueueItem.List.Log)).map(item => Text.raw(item.text))

  test("the owner of an approval is its run's manager, with the manager's autoApprove as the mode"):
    withWork { world =>
      val _ = manager(world, Some(Manager.Config.Flag(literal = true)))
      val record = run(world, managed = true)
      val owned = ok(ApprovalOwners(world.storage.runs, world.managers).of(plan(world, record)))
      assertEquals(
        owned,
        Some(CheckedDecisions.Owner(seed, None, Some(record.row.id), Some(AutoDecisions.Mode.Automatic)))
      )
      val loose = plan(world, run(world, managed = false))
      assertEquals(ok(ApprovalOwners(world.storage.runs, world.managers).of(loose)), None)
    }

  test("a run naming a manager that no longer exists has no owner"):
    withWork { world =>
      val orphan = plan(world, run(world, managed = true))
      assertEquals(ok(ApprovalOwners(world.storage.runs, world.managers).of(orphan)), None)
    }

  test("the worker decides under System(autopilot) and writes one worklog line and one manager event per decision"):
    withWork { world =>
      val _ = manager(world, None)
      val record = run(world, managed = true)
      val open = plan(world, record)
      val done =
        ok(worker(world, AutoDecisions.Mode.Automatic, permitted = true).run(facts(AutoDecisions.Drainage.Working)))
      assertEquals(ok(world.approvals.found(open.id)).state, DecisionState.Approved)
      assert(done match
        case Housework.Done.Written(_)  => true
        case Housework.Done.Enqueued(_) => false)
      assertEquals(logged(world).count(_.startsWith("autopilot: article-plan #")), 1)
      assertEquals(
        approvalEvents(world).map(event => Text.raw(event.text).contains("approved by the autopilot's checks")),
        Vector(true)
      )
      assertEquals(approvalEvents(world).flatMap(_.run), Vector(record.row.id))
    }

  test("an approval left for a person is noted on its manager once, however many ticks pass"):
    withWork { world =>
      val _ = manager(world, None)
      val open = plan(world, run(world, managed = true))
      val held = worker(world, AutoDecisions.Mode.Manual, permitted = true)
      val _ = ok(held.run(facts(AutoDecisions.Drainage.Working)))
      val _ = ok(held.run(facts(AutoDecisions.Drainage.Working)))
      assertEquals(ok(world.approvals.found(open.id)).state, DecisionState.Open)
      assertEquals(approvalEvents(world).map(event => Text.raw(event.text).contains("left for a person")), Vector(true))
      assertEquals(logged(world), Vector.empty)
    }

  test("without the autopilot's grant the worker is refused and writes nothing; a drain makes it not due"):
    withWork { world =>
      val _ = manager(world, None)
      val open = plan(world, run(world, managed = true))
      val refused = worker(world, AutoDecisions.Mode.Automatic, permitted = false)
      assert(refused.run(facts(AutoDecisions.Drainage.Working)).isLeft)
      assertEquals(
        (ok(world.approvals.found(open.id)).state, logged(world), approvalEvents(world)),
        (DecisionState.Open, Vector.empty, Vector.empty)
      )
      assertEquals(refused.due(facts(AutoDecisions.Drainage.Draining)), Housework.Due.Later)
      assertEquals(refused.due(facts(AutoDecisions.Drainage.Working)), Housework.Due.Now)
    }

object AutopilotWorkContract:
  final case class World(
      approvals: ApprovalService,
      transaction: SharedTransactor,
      storage: RunStorage,
      managers: ManagerService,
      queues: QueueService
  )

  def clock: Clock = TestComposition.clock

  def seed: Manager.Id = Manager.Id("seed:goal-a")

  object Approving extends CheckedDecisions.Facts:
    def plan(record: ApprovalService.Record): Either[Problems, Option[ArticlePlanCheck]] =
      Right(
        Some(
          ArticlePlanCheck(
            Vector(
              ArticlePlanCheck.Article(
                Ruling.Slug("planned-article"),
                ArticlePlanCheck.Availability.Free,
                CheckedDecisionsContract.Raw.count(4)
              )
            ),
            CheckedDecisionsContract.Raw.count(2)
          )
        )
      )
    def publish(record: ApprovalService.Record): Either[Problems, Option[ArticlePublishCheck]] = Right(None)

  object Settling extends ApprovalService.Effects:
    def validate(record: ApprovalService.Record): Either[Problems, Unit] = Right(())
    def apply(
        record: ApprovalService.Record
    )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result] =
      Right(ApprovalService.Result("applied"))
    def failed(problems: Problems): ApprovalService.Result = ApprovalService.Result("failed")

  object Text extends Newtype[String, Pure]:
    def raw[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String = unwrap(lift.carried(value))

package com.histmersion
package server

import domain.automation.autopilot.{AutoDecisions, AutopilotPolicy, AutopilotService}
import domain.automation.workflows.Housework
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.grant.Granted
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import kernel.Newtype
import operations.grant.{Authorizer, Grant}
import util.data.backup.{Backup, BackupJobs, BackupService}
import util.data.checks.{Fixed, LintReport, LintService, Rule}
import util.data.exchange.Carried
import util.data.maintenance.Permit
import util.database.SharedMemory
import util.identity.Ids
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

final class HousekeepingSuite extends FunSuite:
  import HousekeepingSuite.*

  private def every: Live[Housekeeping.Every] =
    Live.fixed(Housekeeping.Every(backup = Raw.hours(24), lint = Raw.hours(12)))

  test("backup then lint, each stamped by its own cadence and due by its own period"):
    val house = Housekeeping(every)
    assertEquals(house.entries.map(_.name), Vector(Housework.Name("backup"), Housework.Name("lint")))
    assertEquals(
      house.entries.map(_.cadence),
      Vector(
        Housework.Cadence.Stamped(AutopilotService.Cadence.Backup),
        Housework.Cadence.Stamped(AutopilotService.Cadence.Lint)
      )
    )
    val stampedThirteenHoursAgo = facts(last = Some(Raw.at(Instant.parse("2026-12-19T20:00:00Z"))))
    assertEquals(
      house.entries.map(_.due(stampedThirteenHoursAgo)),
      Vector(Housework.Due.Later, Housework.Due.Now)
    )

  test("a run only enqueues its chore; until the worker has done it, the next waits as busy"):
    val house = Housekeeping(every)
    val done = house.entries.map(_.run(facts(None)))
    assertEquals(
      done,
      Vector(
        Right(Housework.Done.Enqueued(Housework.Note("backup started"))),
        Right(Housework.Done.Enqueued(Housework.Note("lint --fix started")))
      )
    )
    assertEquals(house.quiet, Housework.Quiet.Busy(Housework.Note("housekeeping is still running")))
    assertEquals(
      house.entries.map(_.due(facts(None, house.quiet))),
      Vector.fill(2)(Housework.Due.Waits(Housework.Note("housekeeping is still running")))
    )

  test("the worker does each queued chore once, in order, and is quiet once the last is done"):
    val work = Recorded()
    val house = Housekeeping(every)
    house.entries.foreach(entry => assert(entry.run(facts(None)).isRight))
    house.next(work)
    assertEquals(work.chores, Vector(Housekeeping.Chore.Backup))
    assertEquals(house.quiet, Housework.Quiet.Busy(Housework.Note("housekeeping is still running")))
    house.next(work)
    assertEquals(work.chores, Vector(Housekeeping.Chore.Backup, Housekeeping.Chore.Lint))
    assertEquals(house.quiet, Housework.Quiet.Idle)

  test("a chore that throws still frees its place"):
    val house = Housekeeping(every)
    assert(house.entries.head.run(facts(None)).isRight)
    val thrown = intercept[IllegalStateException](house.next(Throwing))
    assertEquals(thrown.getMessage, "scripted")
    assertEquals(house.quiet, Housework.Quiet.Idle)

  test("the maintenance lock makes housekeeping wait with the operation holding it"):
    val permit = Permit()
    val house = Housekeeping(every)
    val busy = Housekeeping.Maintenance(permit, house)
    assertEquals(busy.quiet, Housework.Quiet.Idle)
    val reserved = permit.reserve(Permit.Operation.Vacuum).fold(problems => fail(problems.toString), identity)
    assertEquals(busy.quiet, Housework.Quiet.Busy(Housework.Note("the maintenance lock is held by vacuum")))
    assertEquals(
      house.entries.map(_.due(facts(None, busy.quiet))),
      Vector.fill(2)(Housework.Due.Waits(Housework.Note("the maintenance lock is held by vacuum")))
    )
    reserved.cancel()
    assertEquals(busy.quiet, Housework.Quiet.Idle)
    assert(house.entries.head.run(facts(None)).isRight)
    assertEquals(busy.quiet, Housework.Quiet.Busy(Housework.Note("housekeeping is still running")))

  test(
    "M3: the lint chore needs lint.fix alone, runs under the housekeeping role and writes its outcome to the worklog"
  ):
    val world = World(Set(Grant.LintFix.name))
    world.jobs.done(Housekeeping.Chore.Lint)
    assertEquals(world.lint.principals.get(), Vector(Principal.System(SystemRole.Housekeeping)))
    assertEquals(world.lines, Vector("autopilot: lint --fix, 1 repair(s): an edge resolved"))

  test("a role without a grant refuses the chore into the worklog and never borrows another principal"):
    val world = World(
      Set(
        Grant.LibraryWrite.name,
        Grant.ResearchWrite.name,
        Grant.SettingsWrite.name,
        Grant.CatalogueWrite.name
      )
    )
    world.jobs.done(Housekeeping.Chore.Lint)
    world.jobs.done(Housekeeping.Chore.Backup)
    assertEquals(world.lint.principals.get(), Vector.empty)
    assertEquals(world.lines.size, 2)
    assert(world.lines.forall(_.contains("failed")), world.lines)
    assert(world.lines.head.contains("lint.fix"), world.lines)
    assert(world.lines(1).contains("data.backup"), world.lines)

object HousekeepingSuite:
  private def facts(
      last: Option[AutopilotService.At],
      quiet: Housework.Quiet = Housework.Quiet.Idle
  ): Housework.Facts =
    Housework.Facts(
      Raw.at(Instant.parse("2026-12-20T09:00:00Z")),
      last,
      AutopilotService.Switch.On,
      AutoDecisions.Drainage.Working,
      quiet
    )

  final class Recorded extends Housekeeping.Work:
    private val seen: AtomicReference[Vector[Housekeeping.Chore]] = AtomicReference(Vector.empty)
    def chores: Vector[Housekeeping.Chore] = seen.get()
    def done(chore: Housekeeping.Chore): Unit =
      val _ = seen.updateAndGet(_ :+ chore)

  object Throwing extends Housekeeping.Work:
    def done(chore: Housekeeping.Chore): Unit = throw IllegalStateException("scripted")

  final class ScriptedLint extends LintService:
    val principals: AtomicReference[Vector[Principal]] = AtomicReference(Vector.empty)
    def rules: Vector[Rule.Name] = Vector.empty
    def unserved: Vector[Rule.Name] = Vector.empty
    def report(requested: Vector[Rule.Name], limit: LintReport.Limit)(using
        Granted.LibraryRead,
        Granted.ResearchRead,
        Granted.CatalogueRead,
        Granted.MediaRead
    ): Either[Problems, Vector[LintReport]] = Right(Vector.empty)
    def fix(requested: Vector[Rule.Name])(using fixing: Granted.LintFix): Either[Problems, Fixed] =
      val _ = principals.updateAndGet(_ :+ fixing.principal)
      Right(Fixed(Vector(Fixed.Line("an edge resolved")), Vector.empty))

  object Refusing extends Backup.Archives:
    def prepare(now: Backup.Time, keep: Backup.Keep): Either[Problems, Backup.Prepared^] =
      Left(NonEmptyVector.one(Backup.Refused.Busy))
    def list(): Either[Problems, Vector[Backup.Info]] = Right(Vector.empty)
    def download(file: Backup.File): Either[Problems, Backup.Download^] =
      Left(NonEmptyVector.one(Backup.Refused.Busy))

  final class World(lent: Set[Grant.Name]) extends SharedCapability:
    private val memory = SharedMemory()
    private val clock = AutopilotServiceContract.Ticking()
    val lint = ScriptedLint()
    private val unrecordedChores: AtomicReference[Vector[Housekeeping.Chore]] = AtomicReference(Vector.empty)
    val queues: QueueService =
      QueueService.InMemory(
        memory.cell(Vector.empty),
        Carried.Site(clock, Ids(clock, Random(5)), TestDefaults.origin)
      )
    private val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] =
        if principal == Principal.System(SystemRole.Housekeeping) then lent else Grant.all.map(_.name).toSet)
    val jobs: Housekeeping.Work^ = Housekeeping.Jobs(
      BackupJobs(BackupService.InMemory(Refusing), clock),
      new Live[Backup.Settings]:
        def current: Backup.Settings = throw IllegalStateException("the backup settings are read only when lent")
      ,
      lint,
      authorizer,
      queues,
      clock,
      new Housekeeping.Failures:
        def unrecorded(chore: Housekeeping.Chore, problems: Problems): Unit =
          val _ = unrecordedChores.updateAndGet(_ :+ chore)
    )
    def lines: Vector[String] =
      queues.listed(QueueItem.List.Log).fold(problems => Vector(problems.toString), _.map(item => Raw.text(item.text)))

  object Raw extends Newtype[Int, Pure]:
    def hours(value: Int): AutopilotPolicy.Hours = AutopilotPolicy.Hours.lift.carried(carry(value))
    def at(instant: Instant): AutopilotService.At = AutopilotService.At.lift.carried(Instants.of(instant))
    def text(text: QueueItem.Text): String = Texts.raw(text)

  object Instants extends Newtype[Instant, Pure]:
    def of(raw: Instant): Instants.T = carry(raw)

  object Texts extends Newtype[String, Pure]:
    def raw[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String = unwrap(lift.carried(value))

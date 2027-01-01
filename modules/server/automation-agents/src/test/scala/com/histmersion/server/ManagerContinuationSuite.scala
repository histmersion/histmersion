package com.histmersion
package server

import domain.automation.agents.{Lease, LeaseService, PostgresLeaseRepository, RunService}
import domain.automation.managers.{
  Manager,
  ManagerService,
  PostgresManagerRepository,
  PostgresScheduleRepository,
  RaisedTasks,
  ScheduleService,
  Supervisor
}
import domain.automation.scheduler.Pass
import domain.automation.subjects.Approval
import domain.automation.workflows.ManagerKindDefinition
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.entity.IdSource
import kernel.Newtype
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.text.Show.shown
import util.data.exchange.Carried
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.{rows, written}
import util.identity.Ids
import util.jobs.{PostgresRunJobRepository, RunJobs}

import com.augustnagro.magnum.sql
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Duration as Span
import java.util.Random

import scala.concurrent.duration.Duration

final class ManagerContinuationSuite extends FunSuite:
  override def munitTimeout: Duration = Duration(5, "min")

  private given Creator = Creator.Automated(
    Creator.Part.Known(Creator.Plugin("engine")),
    Creator.Part.Known(Creator.Workflow("managers")),
    Creator.Part.Known(Creator.Agent.Code),
    Creator.Part.Known(Creator.Surface.Internal)
  )

  private val done = "0190f0a0-0000-7000-8000-0000000000d1"
  private val unknown = """{"kind": "unknown"}"""

  private def stored(database: Database): Unit =
    val _ = database.transactor
      .write {
        val _ = sql"SET LOCAL session_replication_role = replica".update.written
        val _ = sql"""INSERT INTO jobs (id, kind, status, creator) VALUES
          ($done, 'agent', 'done', $unknown::jsonb)""".update.written
        val _ =
          sql"""INSERT INTO agent_managers (id, kind, goal_slug, state, pause_runs, config, cron, next_tick_at, creator)
          VALUES
          ('review', 'review', NULL, 'active', false, '{}'::jsonb, NULL, NULL, $unknown::jsonb),
          ('watch:rome', 'watch', 'rome', 'paused', true, '{"sweeps": ["acquisition"]}'::jsonb, '@weekly',
            '2026-11-01T00:00:00Z', $unknown::jsonb),
          ('watch:ostia', 'watch', 'ostia', 'active', false, '{}'::jsonb, '@weekly', '2026-11-01T00:00:00Z',
            $unknown::jsonb),
          ('watch:veii', 'watch', 'veii', 'active', false, '{}'::jsonb, '@daily', NULL, $unknown::jsonb)""".update.written
        val _ = sql"""INSERT INTO manager_items (id, manager_id, kind, target, status, priority, attempts, failures,
          run_id, evaluated_run, not_before, hold, state, outcome, origin) VALUES
          (1, 'review', 'scripted-item', 'orphan', 'active', 0, 1, 0, NULL, NULL, NULL, NULL, '{}'::jsonb, NULL, 'selection'),
          (2, 'review', 'scripted-item', 'settled', 'active', 0, 1, 0, $done, NULL, NULL, NULL, '{}'::jsonb, NULL, 'selection'),
          (3, 'review', 'scripted-item', 'dated', 'held', 0, 0, 0, NULL, NULL, NULL,
            '{"until": "2026-11-01", "reason": "later"}'::jsonb, '{}'::jsonb, NULL, 'person'),
          (4, 'review', 'scripted-item', 'approved', 'held', 0, 0, 0, NULL, NULL, NULL,
            '{"untilApproval": 71, "reason": "plan"}'::jsonb, '{}'::jsonb, NULL, 'chain'),
          (5, 'review', 'scripted-item', 'waiting', 'held', 0, 0, 0, NULL, NULL, NULL,
            '{"untilApproval": 72, "reason": "plan"}'::jsonb, '{}'::jsonb, NULL, 'chain'),
          (6, 'review', 'scripted-item', 'focused', 'held', 0, 0, 0, NULL, NULL, NULL,
            '{"reason": "", "focus": "rome"}'::jsonb, '{}'::jsonb, NULL, 'selection'),
          (7, 'review', 'scripted-item', 'later', 'pending', 7, 3, 2, NULL, NULL, '2027-06-01T00:00:00Z', NULL,
            '{}'::jsonb, NULL, 'selection'),
          (8, 'review', 'scripted-item', 'sourced', 'held', 0, 0, 0, NULL, NULL, NULL,
            '{"untilSource": "10.1/x", "reason": "missing"}'::jsonb, '{}'::jsonb, NULL, 'hint'),
          (9, 'review', 'scripted-item', 'due', 'pending', 50, 0, 0, NULL, NULL, NULL, NULL, '{}'::jsonb, NULL, 'person')
          """.update.written
        val _ = sql"SELECT setval('manager_items_id_seq', 9)".query[Long].rows
        val _ =
          sql"""INSERT INTO manager_hints (id, manager_id, item_id, text, effect, author, standing, creator) VALUES
          (11, 'review', NULL, 'once: start with walls', NULL, 'owner', false, $unknown::jsonb),
          (12, 'review', NULL, 'standing: cite primary sources', NULL, 'owner', true, $unknown::jsonb)""".update.written
        val _ = sql"SELECT setval('manager_hints_id_seq', 12)".query[Long].rows
        val _ = sql"""INSERT INTO manager_events (id, manager_id, item_id, run_id, at, kind, text) VALUES
          (500, 'review', 2, $done, '2026-12-01T00:00:00Z', 'started', 'started')""".update.written
        val _ = sql"SELECT setval('manager_events_id_seq', 500)".query[Long].rows
        val _ = sql"""INSERT INTO approvals (id, kind, proposal, state, subject, creator) VALUES
          (71, 'article-plan', '{}'::jsonb, 'approved', 'rome', $unknown::jsonb),
          (72, 'hint-effect', '{}'::jsonb, 'open', 'review', $unknown::jsonb)""".update.written
        val _ = sql"""INSERT INTO goal_schedules (goal_slug, kind, cron, enabled, budget_usd, next_run_at, creator)
          VALUES ('rome', 'currency', '@daily', true, 0.5, '2026-11-02T00:00:00Z', $unknown::jsonb)""".update.written
        Right(())
      }
      .getOrElse(fail("the master-shaped rows"))

  test("one tick over master-shaped rows continues every manager, item, hold, cron, hint, schedule and event"):
    TestDatabase.scratch("m9_continuation") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m9-continuation")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        stored(database)
        val clock = TestDefaults.clock
        val leases = LeaseService(database.transactor, database.transactor, PostgresLeaseRepository(), clock)
        val lease = leases
          .takeOver(Lease.Name.agents, Lease.Owner("supervisor:1"), Lease.Ttl(300L))
          .getOrElse(fail("the lease"))
        val runs = RunService(
          RunJobs(database.transactor, PostgresRunJobRepository()),
          leases,
          clock,
          IdSource.counting(clock.instant()),
          RunServiceContract.documents
        )
        val managers = ManagerService(
          database.transactor,
          PostgresManagerRepository(),
          KnownGoals.stored(database.transactor),
          clock
        )
        val schedules =
          ScheduleService(database.transactor, database.transactor, PostgresScheduleRepository(), managers, clock)
        val queues = QueueService(
          database.transactor,
          PostgresQueueRepository(),
          Carried.Site(clock, Ids(clock, Random(61)), TestDefaults.origin)
        )
        val kinds = Vector(
          SupervisorContract.Scripted(ManagerKindDefinition.Kind("review")),
          SupervisorContract.Scripted(ManagerKindDefinition.Kind("enrich")),
          SupervisorContract.Scripted(ManagerKindDefinition.Kind("watch"))
        )
        val decisions: Supervisor.Approvals = id =>
          database.transactor
            .read(sql"SELECT state FROM approvals WHERE id = $id".query[String].rows)
            .map(found =>
              found.headOption match
                case Some("approved") => ManagerKindDefinition.Decided.Approved
                case Some("rejected") => ManagerKindDefinition.Decided.Rejected
                case Some("failed")   => ManagerKindDefinition.Decided.Failed
                case _                => ManagerKindDefinition.Decided.Open
            )
        val supervisor = Supervisor(
          managers,
          runs,
          SupervisorContract.starts(runs, leases, kinds),
          leases,
          schedules,
          kinds,
          decisions,
          RaisedTasks(queues, summon[Creator]),
          SchedulerFixture.service(
            managers,
            runs,
            kinds,
            SchedulerFixture.settings(maxRuns = Pass.Places(1), managerRuns = Pass.Places(1))
          ),
          Supervisor.Settings(
            Manager.Retries(
              base = Manager.Config.Minutes(5),
              cap = Manager.Config.Minutes(60),
              maxFailures = Manager.Config.Count(3)
            ),
            keepEvents = Span.ofDays(30)
          ),
          SupervisorContract.caps,
          clock,
          Supervisor.Sources.none
        )
        val ensured = Supervisor.ensured(managers, kinds).fold(_ => fail("ensure"), identity)
        val report = supervisor.tick(lease).getOrElse(fail("the tick"))
        assertEquals(report.failures, Vector.empty)

        val all = managers.listed.getOrElse(fail("managers")).map(manager => manager.id -> manager).toMap
        assertEquals(ensured.map(_.id).toSet, Set(Manager.Id("review"), Manager.Id("enrich")))
        assertEquals(all(Manager.Id("review")).state, Manager.State.Active)
        assertEquals(all(Manager.Id("enrich")).state, Manager.State.Paused)
        assertEquals(
          (all(Manager.Id("watch:rome")).state, all(Manager.Id("watch:rome")).pauseRuns),
          (Manager.State.Paused, Manager.PauseRuns(literal = true))
        )

        def item(id: Long): Manager.Item =
          managers.item(ManagerContinuationSuite.Rows.item(id)).getOrElse(fail(s"item $id"))
        assertEquals(report.evaluated.toSet, Set(Manager.Item.Id(1L), Manager.Item.Id(2L)))
        assertEquals((item(2).status, item(2).evaluated.map(_.shown)), (Manager.Item.Status.Done, Some(done)))
        assertNotEquals(item(1).status, Manager.Item.Status.Held)
        assert(item(1).status != Manager.Item.Status.Active || item(1).run.nonEmpty, item(1).toString)
        assertEquals(item(3).hold, None)
        assertEquals(item(4).status, Manager.Item.Status.Done)
        assertEquals(
          (item(5).status, item(5).hold.flatMap(_.untilApproval)),
          (Manager.Item.Status.Held, Some(Approval.Id(72L)))
        )
        assertEquals(item(6).hold, None)
        val later = item(7)
        assertEquals(
          (later.status, later.priority, later.attempts, later.failures, later.notBefore.map(_.shown)),
          (
            Manager.Item.Status.Pending,
            Manager.Item.Priority(7),
            Manager.Item.Attempts(3),
            Manager.Item.Failures(2),
            Some("2027-06-01T00:00:00Z")
          )
        )
        assertEquals(item(8).status, Manager.Item.Status.Held)

        assertEquals(report.started, Vector(Manager.Item.Id(9L)))
        val dispatched = item(9).run.getOrElse(fail("item 9 has no run"))
        assertEquals(
          database.transactor.read(
            sql"SELECT hint_id FROM manager_hint_uses WHERE run_id = ${dispatched.shown} ORDER BY hint_id"
              .query[Long]
              .rows
          ),
          Right(Vector(11L, 12L))
        )
        assertEquals(
          managers.live(Manager.Id("review"), None).map(_.map(_.id)),
          Right(Vector(Manager.Hint.Id(12L)))
        )

        assertEquals(report.fired, Vector(Manager.Id("watch:ostia")))
        assert(
          all(Manager.Id("watch:ostia")).nextTick.exists(_.shown > "2026-12-05"),
          all(Manager.Id("watch:ostia")).toString
        )
        assert(all(Manager.Id("watch:veii")).nextTick.nonEmpty)
        assertEquals(
          all(Manager.Id("watch:rome")).config.sweeps.map(_.toSet),
          Some(Set(Manager.Config.Sweep("acquisition"), Manager.Config.Sweep("currency")))
        )
        assertEquals(report.converted, Vector(Manager.Id("watch:rome")))
        assertEquals(
          database.transactor.read(sql"SELECT count(*) FROM goal_schedules".query[Long].rows),
          Right(Vector(0L))
        )

        val events =
          managers.events(Manager.Id("review"), None, Manager.Event.Limit(50)).fold(_ => fail("events"), identity)
        assert(
          events
            .filterNot(_.id == Manager.Event.Id(500L))
            .forall(event => summon[Ordering[Manager.Event.Id]].gt(event.id, Manager.Event.Id(500L)))
        )
        assertEquals(
          database.transactor.read(sql"SELECT state FROM approvals WHERE id = 72".query[String].rows),
          Right(Vector("open"))
        )
      }
    }

object ManagerContinuationSuite:
  object Rows extends Newtype[Long, Pure]:
    def item(id: Long): Manager.Item.Id = Manager.Item.Id.lift.carried(carry(id))

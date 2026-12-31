package com.histmersion
package server

import domain.automation.agents.{
  DurableWorker,
  Engine,
  Lease,
  LeaseService,
  RunService,
  RunState,
  RunSteps,
  RunWatchdog,
  StepJournal
}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.database.SharedMemory
import util.jobs.RunJobs
import util.jobs.stored.StoredEntry
import util.runtime.Scope

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonValueCodec}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*

import java.time.Duration

abstract class RunReplayContract extends RunStepErrorsContract:
  test("an applied fetched fold resumes its cursor and commits one final checkpoint"):
    withJournal((runs, leases, journal, clock) => RunFoldReplay.replay(runs, leases, journal, clock, RunJobs.Dry.No))

  test("a dry fetched fold retains projections over replacement-holder resume without publishing owner writes"):
    withJournal((runs, leases, journal, clock) => RunFoldReplay.replay(runs, leases, journal, clock, RunJobs.Dry.Yes))

  test("a fetched fold rolls back a failed owner publication together with its cursor"):
    withJournal(RunFoldReplay.rollback)

  test("a refused final checkpoint retains completed fold progress without repeating its reads"):
    withJournal(RunFoldReplay.checkpoint)

  test("post-publication delivery resumes before another fold read and precedes its final checkpoint"):
    withJournal(RunFoldReplay.delivery)

  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)
  private def keys = Vector(
    "pipeline",
    "pipeline_version",
    "target_id",
    "target_kind",
    "citekey",
    "model",
    "budget_usd",
    "budget_tokens",
    "params",
    "dry_run",
    "origin",
    "goal_slug",
    "parent_job",
    "acquire_item",
    "manager_id",
    "manager_item",
    "status",
    "error",
    "progress",
    "warnings",
    "result",
    "resume_at",
    "heartbeat_at"
  )

  private def json[A: JsonValueCodec](value: A): Json = DataOracle.json(writeToString(value))
  private def optional[A: JsonValueCodec](value: Option[A]): Json = value.fold[Json](Json.Null)(json(_))
  private def minutes(text: String): String = text.replaceAll("(for )\\d+( min)", "$1N$2")
  private def amount(value: Json): Json = value match
    case Json.Null => Json.Null
    case number    =>
      val decimal = number.asNumber.flatMap(_.toBigDecimal).getOrElse(fail("the replay budget is not decimal"))
      Json.fromBigDecimal(BigDecimal(decimal.bigDecimal.stripTrailingZeros()))
  private def error(document: Json): Json = document match
    case Json.Null => Json.Null
    case entries   =>
      val written = minutes(writeToString(entries))
      Json.fromString(StoredEntry.canonical(written).getOrElse(fail("the replay error is not an entry document")).shown)

  private def expected(heading: String): Vector[Map[String, Json]] =
    val block = AutomationLedger
      .blocks(DataOracle.resource("m9/frozen/automation/runs/AgentEngineSuite.txt"))
      .find(_._1 == heading)
      .getOrElse(fail("missing frozen engine block"))
      ._2
    block.linesIterator
      .filter(_.startsWith("jobs "))
      .map { line =>
        val row = DataOracle.json(line.drop(5))
        keys.map { key =>
          val entry = DataOracle.field(row, key)
          key -> (if key == "error" then error(entry) else if key == "budget_usd" then amount(entry) else entry)
        }.toMap
      }
      .toVector
      .sortBy(row => row("origin").asString)

  private def actual(record: RunService.Record): Map[String, Json] =
    val row = record.row
    val context = row.specification
    val observed = row.observed
    Map(
      "pipeline" -> json(row.pipeline),
      "pipeline_version" -> optional(context.version),
      "target_id" -> json(row.target),
      "target_kind" -> optional(context.targetKind),
      "citekey" -> optional(context.citekey),
      "model" -> optional(context.model),
      "budget_usd" -> amount(optional(context.budgetUsd)),
      "budget_tokens" -> optional(context.budgetTokens),
      "params" -> DataOracle.json(row.params.shown),
      "dry_run" -> Json.fromBoolean(row.dry == RunJobs.Dry.Yes),
      "origin" -> optional(context.origin),
      "goal_slug" -> optional(context.goal),
      "parent_job" -> optional(context.parent),
      "acquire_item" -> optional(context.acquireItem),
      "manager_id" -> optional(context.manager),
      "manager_item" -> optional(context.managerItem),
      "status" -> json(row.status),
      "error" -> error(observed.error.fold[Json](Json.Null)(entry => DataOracle.json(entry.shown))),
      "progress" -> optional(observed.progress),
      "warnings" -> Json.fromValues(observed.warnings.map(warning => Json.fromString(minutes(warning.shown)))),
      "result" -> observed.result.fold[Json](Json.Null)(result => DataOracle.json(result.shown)),
      "resume_at" -> observed.resumeAt.fold[Json](Json.Null)(_ => Json.fromString("TS")),
      "heartbeat_at" -> observed.heartbeat.fold[Json](Json.Null)(_ => Json.fromString("TS"))
    )

  private def request(
      origin: RunJobs.Origin,
      usd: RunJobs.BudgetUsd,
      tokens: RunJobs.BudgetTokens
  ): RunService.Request =
    RunService.Request(
      RunJobs.Pipeline("enrich-source"),
      RunJobs.Target("zzagent2019_tin"),
      RunJobs.Document("{}"),
      RunJobs.Dry.No,
      specification = RunJobs.Specification.empty
        .modify(_.version)
        .setTo(Some(RunJobs.Version(2)))
        .modify(_.targetKind)
        .setTo(Some(RunJobs.TargetKind("source")))
        .modify(_.citekey)
        .setTo(Some(RunJobs.Citekey("zzagent2019_tin")))
        .modify(_.origin)
        .setTo(Some(origin))
        .modify(_.budgetUsd)
        .setTo(Some(usd))
        .modify(_.budgetTokens)
        .setTo(Some(tokens))
    )

  private def person: RunService.Request =
    request(RunJobs.Origin("person"), readFromString[RunJobs.BudgetUsd]("2"), RunJobs.BudgetTokens(400000L))
  private def unattended(origin: RunJobs.Origin): RunService.Request =
    request(origin, readFromString[RunJobs.BudgetUsd]("1"), RunJobs.BudgetTokens(1000L))

  private def engine(
      runs: RunService,
      leases: LeaseService,
      journal: StepJournal,
      clock: LeaseServiceContract.Moving
  ): Engine =
    val programs = new Engine.Workflows:
      def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("enrich-source"))
      override def version(pipeline: RunJobs.Pipeline): Option[RunJobs.Version] = Some(RunJobs.Version(2))
      def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
        throw AssertionError("this control replay must not execute a library workflow")
    Engine(
      runs,
      journal,
      leases,
      programs,
      clock,
      SharedMemory(),
      RunErrors(ServerAnswers(), RunServiceContract.ids(clock), RunErrors.Wording.none),
      RunSupervisorFixture.watchdog
    )

  test("frozen engine projection: cancelling a queued run leaves a terminal run and no attempts"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("replay:1"), Lease.Ttl(300L)))
      val executing = engine(runs, leases, journal, clock)
      val queued = value(executing.start(lease, person))
      val cancelled = value(executing.control(lease, queued.row.id, Engine.Action.Cancel, Engine.Budget.unchanged))
      assert(executing.execute(lease, queued.row.id).isLeft)
      assert(executing.control(lease, queued.row.id, Engine.Action.Resume, Engine.Budget.unchanged).isLeft)
      assert(executing.control(lease, queued.row.id, Engine.Action.Cancel, Engine.Budget.unchanged).isLeft)
      assertEquals(
        Vector(actual(cancelled)),
        expected("cancel a queued run; a finished run cannot be resumed or cancelled")
      )
      assertEquals(value(runs.found(queued.row.id)), cancelled)
      assertEquals(journal.attempts(queued.row.id), Right(Vector.empty))
    }

  test("frozen engine projection: a replacement holder reconciles a person's running run as interrupted"):
    withJournal { (runs, leases, journal, clock) =>
      val first = value(leases.takeOver(Lease.Name.agents, Lease.Owner("replay:1"), Lease.Ttl(300L)))
      val queued = value(engine(runs, leases, journal, clock).start(first, person))
      val _ = value(runs.transition(first, queued.row.id, expected = RunState.Queued, to = RunState.Running))
      val second = value(leases.takeOver(Lease.Name.agents, Lease.Owner("replay:2"), Lease.Ttl(300L)))
      val _ = value(engine(runs, leases, journal, clock).reconcile(second))
      assertEquals(
        Vector(actual(value(runs.found(queued.row.id)))),
        expected("restart: a running agent run is paused as interrupted, and the OCR reconciliation leaves it alone")
      )
      assertEquals(journal.attempts(queued.row.id), Right(Vector.empty))
    }

  test("frozen engine projection: unattended runs requeue after recovery while a person's run stays paused"):
    withJournal { (runs, leases, journal, clock) =>
      val first = value(leases.takeOver(Lease.Name.agents, Lease.Owner("replay:1"), Lease.Ttl(1000L)))
      val initial = engine(runs, leases, journal, clock)
      val started = Vector(person, unattended(RunJobs.Origin("scheduler")), unattended(RunJobs.Origin("manager")))
        .map(request => value(initial.start(first, request)))
      started.foreach(record =>
        value(runs.transition(first, record.row.id, expected = RunState.Queued, to = RunState.Running))
      )
      val second = value(leases.takeOver(Lease.Name.agents, Lease.Owner("replay:2"), Lease.Ttl(1000L)))
      val replacement = engine(runs, leases, journal, clock)
      val _ = value(replacement.reconcile(second))
      assert(started.forall(record => value(runs.found(record.row.id)).state == RunState.Paused))
      clock.advance(121L)
      val _ = value(replacement.resumeDue(second))
      started.drop(1).foreach { record =>
        assertEquals(value(runs.found(record.row.id)).state, RunState.Queued)
        val _ = value(replacement.control(second, record.row.id, Engine.Action.Cancel, Engine.Budget.unchanged))
      }
      val records = started
        .map(record => actual(value(runs.found(record.row.id))))
        .sortBy(row => row("origin").asString)
      assertEquals(
        records,
        expected("restart: an interrupted run nobody watches resumes by itself; a person's run waits for them")
      )
    }

  private def stalled(times: Int, state: RunState, heading: String): Unit =
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("replay:watchdog"), Lease.Ttl(1000000L)))
      val context = RunWatchdogFixture(
        runs,
        leases,
        journal,
        clock,
        lease,
        pipeline = RunJobs.Pipeline("enrich-source")
      )
      context.policy.set(
        context.policy
          .get()
          .modify(_.stall)
          .setTo(Duration.ofMinutes(35))
          .modify(_.resume)
          .setTo(Duration.ofMinutes(1))
          .modify(_.maximum)
          .setTo(RunWatchdog.Maximum(3))
      )
      val queued = value(context.engine.start(lease, unattended(RunJobs.Origin("manager"))))
      Scope.supervised {
        val worker = DurableWorker(
          context.engine,
          summon[Scope],
          context.held,
          context.revocation,
          context.reporter,
          context.grace
        )
        worker.tick()
        (0 until times).foreach { index =>
          assert(context.processes(index).began())
          clock.advance(2160L)
          worker.tick()
          assert(context.processes(index).dead())
          assertEquals(journal.attempts(queued.row.id), Right(Vector.empty))
          if index + 1 < times then
            clock.advance(61L)
            worker.tick()
        }
        val finished = value(runs.found(queued.row.id))
        assertEquals(finished.state, state)
        assertEquals(Vector(actual(finished)), expected(heading))
        assertEquals(context.calls, times)
        value(worker.stop(context.grace.current))
        assertEquals(context.reported.get(), Vector.empty)
      }
    }

  test("frozen engine projection: two stalled steps leave no checkpoint and preserve the resumable cause"):
    stalled(
      2,
      RunState.Paused,
      "watchdog: a step that comes back from a stalled run is not checkpointed; the resumed run does it again"
    )

  test("frozen engine projection: the third stopped process fails the run with its complete stall history"):
    stalled(
      3,
      RunState.Failed,
      "watchdog: a run with no sign of life has its process tree killed and is paused stalled; the third stall fails it"
    )

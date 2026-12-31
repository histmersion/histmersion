package com.histmersion
package server

import config.automation.RunDocumentConfig
import domain.automation.agents.{Lease, LeaseService, RunDocuments, RunService, RunState}
import domain.kernel.creator.Creator
import domain.kernel.entity.IdSource
import domain.kernel.principal.{Principal, User}
import domain.kernel.problem.Problems
import kernel.boundary.config.NewtypeConfig.given
import kernel.boundary.text.Show.shown
import util.jobs.RunJobs
import util.jobs.stored.StoredEntry
import util.runtime.{Live, Scope}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import hearth.kindlings.sconfigderivation.ConfigReader
import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.Duration

import scala.annotation.tailrec

abstract class RunServiceContract extends FunSuite:
  protected def withRuns[A](use: (RunService, LeaseService, LeaseServiceContract.Moving) => A): A

  private given Creator = Creator.unrecorded
  private def request: RunService.Request =
    RunService.Request(RunJobs.Pipeline("scripted"), RunJobs.Target("fixture"), RunJobs.Document("{}"), RunJobs.Dry.Yes)

  private def held(leases: LeaseService): Lease =
    leases.claim(Lease.Name.agents, LeaseServiceContract.A, LeaseServiceContract.Ttl) match
      case Right(Lease.Standing.Taken(lease))   => lease
      case Right(Lease.Standing.Renewed(lease)) => lease
      case other                                => fail(other.toString)

  private def value[A](result: Either[Problems, A]): A = result.fold(p => fail(p.toString), identity)

  private def continuation: RunJobs.Continuation = RunJobs.Continuation(
    RunJobs.Continuation.Seq(3),
    RunJobs.Continuation.Name("ingest"),
    RunJobs.Document("{\"completed\":1}"),
    Vector(RunJobs.Document("{\"doi\":\"10.5555/zq.first\"}"))
  )

  private def normalizedContinuation: RunJobs.Continuation = continuation
    .modify(_.output)
    .setTo(RunJobs.Document("{\"completed\": 1}"))
    .modify(_.writes)
    .setTo(Vector(RunJobs.Document("{\"doi\": \"10.5555/zq.first\"}")))

  test("a previous applied run ignores newer dry, failed, cancelled and unrelated runs while retaining done"):
    withRuns { (runs, leases, clock) =>
      val lease = held(leases)
      val applied = request.modify(_.dry).setTo(RunJobs.Dry.No)
      assertEquals(runs.previous(applied.pipeline, applied.target), Right(None))
      val queued = value(runs.start(lease, applied))
      val _ = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
      val done = value(runs.transition(lease, queued.row.id, expected = RunState.Running, to = RunState.Done))
      Vector(RunState.Failed, RunState.Cancelled).foreach { state =>
        clock.advance(1L)
        val next = value(runs.start(lease, applied))
        val _ = value(runs.transition(lease, next.row.id, expected = RunState.Queued, to = RunState.Running))
        val _ = value(runs.transition(lease, next.row.id, expected = RunState.Running, to = state))
      }
      clock.advance(1L)
      val _ = value(runs.start(lease, applied.modify(_.dry).setTo(RunJobs.Dry.Yes)))
      val _ = value(runs.start(lease, applied.modify(_.pipeline).setTo(RunJobs.Pipeline("other"))))
      val _ = value(runs.start(lease, applied.modify(_.target).setTo(RunJobs.Target("fixture😀"))))
      assertEquals(runs.previous(applied.pipeline, applied.target), Right(Some(done)))
    }

  test("previous runs include every live state and use descending id to break tied creation clocks"):
    withRuns { (runs, leases, clock) =>
      val lease = held(leases)
      val applied = request.modify(_.dry).setTo(RunJobs.Dry.No)
      Vector(RunState.Queued, RunState.Running, RunState.Paused, RunState.Waiting, RunState.Done).foreach { state =>
        clock.advance(1L)
        val queued = value(runs.start(lease, applied))
        val current = if state == RunState.Queued then queued
        else
          val running = value(
            runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running)
          )
          if state == RunState.Running then running
          else value(runs.transition(lease, queued.row.id, expected = RunState.Running, to = state))
        assertEquals(runs.previous(applied.pipeline, applied.target), Right(Some(current)))
      }
      clock.advance(1L)
      val first = value(runs.start(lease, applied))
      val second = value(runs.start(lease, applied))
      val winner = if first.row.id.precedes(second.row.id) then second else first
      assertEquals(runs.previous(applied.pipeline, applied.target), Right(Some(winner)))
    }

  test("a private continuation round trips without replacing a run's starter, result or observations"):
    withRuns { (runs, leases, _) =>
      val lease = held(leases)
      Vector[Option[Principal]](None, Some(Principal.Local)).foreach { starter =>
        val queued = value(runs.start(lease, request.modify(_.starter).setTo(starter)))
        val running = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
        val saved = value(runs.observed(lease, running.row.id)(_.modify(_.continuation).setTo(Some(continuation))))
        assertEquals(saved.row.starter, starter)
        assertEquals(saved.row.creator, running.row.creator)
        assertEquals(saved.row.observed.result, running.row.observed.result)
        assertEquals(saved.row.observed.warnings, running.row.observed.warnings)
        assertEquals(saved.row.observed.continuation, Some(normalizedContinuation))
        assertEquals(runs.found(saved.row.id), Right(saved))
        val cleared = value(runs.observed(lease, saved.row.id)(_.modify(_.continuation).setTo(None)))
        assertEquals(cleared.row.starter, starter)
        assertEquals(cleared.row.observed, running.row.observed)
        assertEquals(runs.found(cleared.row.id), Right(cleared))
      }
    }

  test("an expired holder cannot replace a continuation and reconciliation preserves it for its successor"):
    withRuns { (runs, leases, clock) =>
      val lease = held(leases)
      val queued = value(runs.start(lease, request.modify(_.starter).setTo(Some(Principal.Local))))
      val _ = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
      val saved = value(runs.observed(lease, queued.row.id)(_.modify(_.continuation).setTo(Some(continuation))))
      clock.advance(31L)
      val next = value(leases.takeOver(Lease.Name.agents, LeaseServiceContract.B, LeaseServiceContract.Ttl))
      assert(runs.observed(lease, queued.row.id)(_.modify(_.continuation).setTo(None)).isLeft)
      assertEquals(runs.found(queued.row.id), Right(saved))
      val paused = value(runs.reconcile(next))
      assertEquals(paused.map(_.row.observed.continuation), Vector(saved.row.observed.continuation))
      val resumed = value(runs.transition(next, queued.row.id, expected = RunState.Paused, to = RunState.Queued))
      assertEquals(resumed.row.observed.continuation, saved.row.observed.continuation)
      assertEquals(resumed.row.starter, Some(Principal.Local))
    }

  test("invalid continuation state or write JSON changes neither the cursor nor the rest of the run"):
    withRuns { (runs, leases, _) =>
      val lease = held(leases)
      val queued = value(runs.start(lease, request))
      val _ = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
      val saved = value(runs.observed(lease, queued.row.id)(_.modify(_.continuation).setTo(Some(continuation))))
      Vector(
        continuation.modify(_.output).setTo(RunJobs.Document("not JSON")),
        continuation.modify(_.writes).setTo(Vector(RunJobs.Document("not JSON")))
      ).foreach(frame =>
        assert(runs.observed(lease, queued.row.id)(_.modify(_.continuation).setTo(Some(frame))).isLeft)
        assertEquals(runs.found(queued.row.id), Right(saved))
      )
    }

  test("a run starts queued and keeps its dry gate and creator through pause and resume"):
    withRuns { (runs, leases, _) =>
      val lease = held(leases)
      val created = value(runs.start(lease, request))
      assertEquals(created.state, RunState.Queued)
      val running = value(runs.transition(lease, created.row.id, expected = RunState.Queued, to = RunState.Running))
      val paused = value(runs.transition(lease, created.row.id, expected = RunState.Running, to = RunState.Paused))
      val resumed = value(runs.transition(lease, created.row.id, expected = RunState.Paused, to = RunState.Queued))
      Vector(created, running, paused, resumed).foreach { record =>
        assertEquals(record.row.dry, RunJobs.Dry.Yes)
        assertEquals(record.row.creator, summon[Creator])
        assertEquals(record.row.params, request.params)
      }
      assertEquals(runs.found(created.row.id), Right(resumed))
    }

  test("law: every actual transition is exactly the verified run table"):
    withRuns { (runs, leases, _) =>
      val lease = held(leases)
      RunState.values.foreach { from =>
        RunState.values.foreach { to =>
          val initial = value(runs.start(lease, request))
          val path = from match
            case RunState.Queued                                    => Vector.empty
            case RunState.Running                                   => Vector(RunState.Running)
            case RunState.Paused | RunState.Cancelled               => Vector(from)
            case RunState.Waiting | RunState.Done | RunState.Failed => Vector(RunState.Running, from)
          @tailrec def followed(record: RunService.Record, pending: List[RunState]): RunService.Record = pending match
            case Nil          => record
            case next :: rest =>
              followed(value(runs.transition(lease, record.row.id, expected = record.state, to = next)), rest)
          val current = followed(initial, path.toList)
          val result = runs.transition(lease, current.row.id, expected = from, to = to)
          assertEquals(
            result.isRight,
            RunState.moved(current = from, expected = from, to = to).isDefined,
            s"${from.wire.shown} -> ${to.wire.shown}"
          )
          if result.isLeft then assertEquals(runs.found(current.row.id), Right(current))
        }
      }
    }

  test("a lifecycle CAS publishes budgets and observations together and a refused move changes neither"):
    withRuns { (runs, leases, _) =>
      val lease = held(leases)
      val queued = value(runs.start(lease, request.modify(_.starter).setTo(Some(Principal.Local))))
      val specification = queued.row.specification.modify(_.budgetTokens).setTo(Some(RunJobs.BudgetTokens(7000L)))
      val observed = queued.row.observed
        .modify(_.progress)
        .setTo(Some(RunJobs.Progress("held")))
        .modify(_.warnings)
        .setTo(Vector(RunJobs.Warning("kept")))
      val change = RunService.Change(specification = Some(specification), observed = Some(observed))
      val paused = value(
        runs.moved(lease, queued.row.id, expected = RunState.Queued, to = RunState.Paused, change)
      )
      assertEquals(paused.row.specification, specification)
      assertEquals(paused.row.observed, observed)
      assertEquals(paused.row.dry, RunJobs.Dry.Yes)
      assertEquals(paused.row.starter, Some(Principal.Local))
      assertEquals(paused.row.creator, queued.row.creator)
      val stale = RunService.Change(
        specification = Some(specification.modify(_.budgetTokens).setTo(Some(RunJobs.BudgetTokens(9000L)))),
        observed = Some(observed.modify(_.warnings).setTo(Vector.empty))
      )
      assert(runs.moved(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running, stale).isLeft)
      assertEquals(runs.found(queued.row.id), Right(paused))
      val resumed = value(
        runs.moved(lease, queued.row.id, expected = RunState.Paused, to = RunState.Queued, stale)
      )
      assertEquals(resumed.row.specification, stale.specification.getOrElse(fail("no budget change")))
      assertEquals(resumed.row.observed, stale.observed.getOrElse(fail("no note change")))
    }

  test("the adopted specification and supervision columns survive lifecycle changes independently"):
    withRuns { (runs, leases, clock) =>
      val lease = held(leases)
      val parent = value(runs.start(lease, request))
      val specification = RunJobs.Specification(
        version = Some(RunJobs.Version(17)),
        targetKind = Some(RunJobs.TargetKind("article")),
        citekey = Some(RunJobs.Citekey("Zé😀")),
        model = Some(RunJobs.Model("provider:configured")),
        budgetUsd = Some(
          ConfigReader[RunJobs.BudgetUsd]
            .from(ConfigFactory.parseString("amount = 12.345678").getValue("amount"))
            .fold(reason => fail(reason.toString), identity)
        ),
        budgetTokens = Some(RunJobs.BudgetTokens(7654321L)),
        acquireItem = Some(RunJobs.AcquireItem(43)),
        goal = Some(RunJobs.Goal("topic")),
        parent = Some(parent.row.id),
        origin = Some(RunJobs.Origin("run")),
        manager = Some(RunJobs.Manager("fixture-manager")),
        managerItem = Some(RunJobs.ManagerItem(79L))
      )
      val queued = value(runs.start(lease, request.modify(_.specification).setTo(specification)))
      val _ = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
      clock.advance(1L)
      val stamp = RunJobs.Stamp.now(clock)
      val observation = RunJobs.Observed(
        progress = Some(RunJobs.Progress("model step 4")),
        error = None,
        warnings = Vector(RunJobs.Warning("first: Zé😀"), RunJobs.Warning("second")),
        result = Some(RunJobs.Document("{\"result\": true}")),
        resumeAt = Some(RunJobs.Stamp.after(stamp, Duration.ofMinutes(5))),
        heartbeat = Some(stamp)
      )
      val noted = value(runs.observed(lease, queued.row.id)(_ => observation))
      assertEquals(noted.row.specification, specification)
      assertEquals(noted.row.observed, observation)
      val paused = value(runs.transition(lease, queued.row.id, expected = RunState.Running, to = RunState.Paused))
      val resumed = value(runs.transition(lease, queued.row.id, expected = RunState.Paused, to = RunState.Queued))
      assertEquals(paused.row.specification, specification)
      assertEquals(paused.row.observed, observation)
      assertEquals(resumed.row.specification, specification)
      assertEquals(resumed.row.observed, observation)
      assertEquals(runs.found(queued.row.id), Right(resumed))
      clock.advance(31L)
      assert(runs.observed(lease, queued.row.id)(_.modify(_.progress).setTo(None)).isLeft)
      assertEquals(runs.found(queued.row.id), Right(resumed))
    }

  test("concurrent supervision notes retain both warnings under the lease fence"):
    withRuns { (runs, leases, _) =>
      val lease = held(leases)
      val run = value(runs.start(lease, request))
      val _ = Scope.supervised {
        Vector(RunJobs.Warning("one"), RunJobs.Warning("two"))
          .map { warning =>
            Scope.fork(runs.observed(lease, run.row.id)(_.modify(_.warnings).using(_ :+ warning)))
          }
          .map(fork => value(fork.join()))
      }
      assertEquals(
        value(runs.found(run.row.id)).row.observed.warnings.toSet,
        Set(RunJobs.Warning("one"), RunJobs.Warning("two"))
      )
    }

  test("every former run problem in the frozen engine fixture retains its complete structured entry"):
    val former = DataOracle
      .resource("m9/frozen/automation/runs/AgentEngineSuite.txt")
      .linesIterator
      .filter(_.startsWith("jobs "))
      .flatMap(line => DataOracle.field(DataOracle.json(line.stripPrefix("jobs ")), "error").asArray.filter(_.nonEmpty))
      .map(entries => writeToString(Json.fromValues(entries)))
      .toVector
      .distinct
    assert(former.nonEmpty, "the frozen engine fixture contained no former run problem")
    withRuns { (runs, leases, _) =>
      val lease = held(leases)
      former.foreach { document =>
        val error = StoredEntry.canonical(document).getOrElse(fail(s"the former run problem was refused: $document"))
        val run = value(runs.start(lease, request))
        val _ = value(runs.transition(lease, run.row.id, expected = RunState.Queued, to = RunState.Paused))
        val noted = value(runs.observed(lease, run.row.id)(_.modify(_.error).setTo(Some(error))))
        assertEquals(noted.row.observed.error, Some(error))
        assertEquals(value(runs.found(run.row.id)).row.observed.error, Some(error))
      }
    }

  test("the authenticated starter survives reconciliation independently of the run's creator"):
    withRuns { (runs, leases, clock) =>
      val lease = held(leases)
      val person = Principal.Person(IdSource.counting(clock.instant()).next[User]())
      Vector(Principal.Local, person, Principal.Anonymous).foreach { principal =>
        val queued = value(runs.start(lease, request.modify(_.starter).setTo(Some(principal))))
        assertEquals(value(runs.found(queued.row.id)).row.starter, Some(principal))
        assertEquals(queued.row.creator, Creator.unrecorded)
        val _ = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
        val _ = value(runs.reconcile(lease))
        assertEquals(value(runs.found(queued.row.id)).row.starter, Some(principal))
      }
      assertEquals(value(runs.start(lease, request)).row.starter, None)
    }

  test("compare-and-set admits one of two concurrent workers"):
    withRuns { (runs, leases, _) =>
      val lease = held(leases)
      val initial = value(runs.start(lease, request))
      val results = Scope.supervised {
        Vector
          .fill(2)(
            Scope.fork(runs.transition(lease, initial.row.id, expected = RunState.Queued, to = RunState.Running))
          )
          .map(_.join())
      }
      assertEquals(results.count(_.isRight), 1)
      assertEquals(value(runs.found(initial.row.id)).state, RunState.Running)
    }

  test("Q3: an expired holder cannot admit or publish; its successor reconciles before resuming"):
    withRuns { (runs, leases, clock) =>
      val old = held(leases)
      val initial = value(runs.start(old, request))
      val running = value(runs.transition(old, initial.row.id, expected = RunState.Queued, to = RunState.Running))
      clock.advance(31L)
      val next = value(leases.takeOver(Lease.Name.agents, LeaseServiceContract.B, LeaseServiceContract.Ttl))
      assert(runs.start(old, request).isLeft)
      assert(runs.transition(old, initial.row.id, expected = RunState.Running, to = RunState.Done).isLeft)
      assertEquals(runs.found(initial.row.id), Right(running))
      val reconciled = value(runs.reconcile(next))
      assertEquals(reconciled.map(_.state), Vector(RunState.Paused))
      assertEquals(runs.reconcile(next), Right(Vector.empty))
      val resumed = value(runs.transition(next, initial.row.id, expected = RunState.Paused, to = RunState.Queued))
      assertEquals(resumed.row.dry, RunJobs.Dry.Yes)
    }

  test("law: tied creation times have one total newest-first order on every read"):
    withRuns { (runs, leases, _) =>
      val lease = held(leases)
      val created = Vector.fill(12)(value(runs.start(lease, request)))
      assertEquals(runs.listed, Right(created.reverse))
    }

  test("the worker's bounded queue is oldest first and skips rows that have moved on"):
    withRuns { (runs, leases, _) =>
      val lease = held(leases)
      val created = Vector.fill(12)(value(runs.start(lease, request)))
      assertEquals(runs.queued(RunJobs.Limit(3)), Right(created.take(3)))
      created.headOption.foreach { first =>
        val _ = value(runs.transition(lease, first.row.id, expected = RunState.Queued, to = RunState.Paused))
      }
      assertEquals(runs.queued(RunJobs.Limit(3)), Right(created.drop(1).take(3)))
    }

  test("a bounded worker queue selects only registered pipelines before applying its limit"):
    withRuns { (runs, leases, _) =>
      val lease = held(leases)
      val _ = value(runs.start(lease, request.modify(_.pipeline).setTo(RunJobs.Pipeline("unimplemented"))))
      val created = Vector.fill(4)(value(runs.start(lease, request)))
      assertEquals(runs.queued(Set(RunJobs.Pipeline("scripted")), RunJobs.Limit(3)), Right(created.take(3)))
      assertEquals(runs.queued(Set.empty, RunJobs.Limit(3)), Right(Vector.empty))
    }

object RunServiceContract:
  def documents: RunService.Documents = RunDocuments(
    Live.fixed(
      RunDocumentConfig
        .settings(ConfigFactory.parseString(LibraryOracleServer.bundled).resolve())
        .fold(error => throw AssertionError(error.toString), identity)
    )
  )
  def ids(clock: LeaseServiceContract.Moving): IdSource = IdSource.counting(clock.instant())

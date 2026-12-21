package com.histmersion
package server

import domain.automation.agents.{Lease, LeaseService, RunService, RunState}
import domain.kernel.creator.Creator
import domain.kernel.entity.IdSource
import domain.kernel.principal.{Principal, User}
import domain.kernel.problem.Problems
import kernel.boundary.text.Show.shown
import util.jobs.RunJobs
import util.runtime.Scope

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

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
  def ids(clock: LeaseServiceContract.Moving): IdSource = IdSource.counting(clock.instant())

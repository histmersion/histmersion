package com.histmersion
package server

import domain.automation.agents.{Checkpoint, Lease, RunControllers, RunService, RunState, StepAttempt, StepState}
import domain.automation.models.{Price, Usage}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.jobs.RunJobs
import util.jobs.stored.StoredEntry

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

abstract class RunStepErrorsContract extends RunRetryContract:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private object Document extends Newtype[String, Pure]:
    def entries(text: String): RunJobs.Entries = RunJobs.Entries.lift.carried(carry(text))

  private def running(runs: RunService, lease: Lease): RunService.Record =
    val queued = value(
      runs.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("scripted"),
          RunJobs.Target("errors"),
          RunJobs.Document("{}"),
          RunJobs.Dry.No
        )
      )
    )
    value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))

  private def attempt(run: RunService.Record, clock: LeaseServiceContract.Moving): StepAttempt = StepAttempt(
    run = run.row.id,
    checkpoint =
      Checkpoint(Checkpoint.Seq.first, Checkpoint.Name("error"), StepState.Failed, Checkpoint.Output("null")),
    attempt = StepState.Attempt(1),
    kind = StepAttempt.Kind.Model,
    model = None,
    actualModel = None,
    usage = Usage.none,
    cost = Price.Usd.none,
    error = None,
    started = RunJobs.Stamp.now(clock),
    finished = RunJobs.Stamp.now(clock),
    wouldWrite = None,
    firstCallTokens = None,
    turns = None,
    trace = Vector.empty
  )

  test("every complete step error from the frozen engine retains its group, case, data and text"):
    val documents = DataOracle
      .resource("m9/frozen/automation/runs/AgentEngineSuite.txt")
      .linesIterator
      .filter(_.startsWith("agent_steps "))
      .flatMap(line =>
        DataOracle.field(DataOracle.json(line.stripPrefix("agent_steps ")), "error").asArray.filter(_.nonEmpty)
      )
      .map(entries =>
        StoredEntry.canonical(writeToString(Json.fromValues(entries))).getOrElse(fail("invalid frozen entry"))
      )
      .toVector
      .distinct
    assert(documents.nonEmpty)
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("errors:1"), Lease.Ttl(300L)))
      documents.foreach { document =>
        val run = running(runs, lease)
        val requested = attempt(run, clock).modify(_.errorEntries).setTo(Some(document))
        val saved = value(journal.record(lease, requested))
        assertEquals(saved.errorEntries.flatMap(entries => StoredEntry.canonical(entries.shown)), Some(document))
        val words = DataOracle
          .json(document.shown)
          .asArray
          .getOrElse(fail("entry array"))
          .map(entry => DataOracle.text(entry, "text"))
          .mkString("\n")
        assertEquals(saved.error.map(_.shown), Some(words))
        assertEquals(journal.attempts(run.row.id), Right(Vector(saved)))
        assertEquals(RunControllers.step(saved).errorEntries.map(_.shown), saved.errorEntries.map(_.shown))
      }
    }

  test("structured entries are authoritative and plain errors acquire the established entry format"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("errors:1"), Lease.Ttl(300L)))
      val document = RunJobs.Entries(
        """[{"group":"Future","case":"Opaque","data":{"n":1.2300,"é":[null,"𝄞"]},"text":"first"},{"group":"Run","case":"Other","data":null,"text":"second"}]"""
      )
      val run = running(runs, lease)
      val requested = attempt(run, clock)
        .modify(_.error)
        .setTo(Some(StepAttempt.Error("fallback")))
        .modify(_.errorEntries)
        .setTo(Some(document))
      val saved = value(journal.record(lease, requested))
      assertEquals(
        saved.errorEntries,
        Some(
          RunJobs.Entries(
            """[{"case": "Opaque", "data": {"n": 1.2300, "é": [null, "𝄞"]}, "text": "first", "group": "Future"}, {"case": "Other", "data": null, "text": "second", "group": "Run"}]"""
          )
        )
      )
      assertEquals(saved.error, Some(StepAttempt.Error("first\nsecond")))
      assertEquals(journal.attempts(run.row.id), Right(Vector(saved)))
      val other = running(runs, lease)
      val plain = value(
        journal.record(lease, attempt(other, clock).modify(_.error).setTo(Some(StepAttempt.Error("plain failure"))))
      )
      assertEquals(
        plain.errorEntries,
        Some(
          RunJobs.Entries(
            """[{"case": "Unrecognised", "data": {"text": "plain failure"}, "text": "plain failure", "group": "Stored"}]"""
          )
        )
      )
      assertEquals(journal.attempts(other.row.id), Right(Vector(plain)))
    }

  test("malformed structured entries are refused without an attempt or observation update"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("errors:1"), Lease.Ttl(300L)))
      val run = running(runs, lease)
      Vector(
        "[]",
        "{}",
        "[",
        """[{"group":"Run","case":"Bad","data":{},"text":null}]""",
        """[{"group":"Run","case":"Bad","data":{}}]"""
      ).foreach { invalid =>
        assert(
          journal
            .record(lease, attempt(run, clock).modify(_.errorEntries).setTo(Some(Document.entries(invalid))))
            .isLeft
        )
        assertEquals(journal.attempts(run.row.id), Right(Vector.empty))
        assertEquals(runs.found(run.row.id), Right(run))
      }
    }

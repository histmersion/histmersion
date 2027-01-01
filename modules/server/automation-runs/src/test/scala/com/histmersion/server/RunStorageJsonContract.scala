package com.histmersion
package server

import api.automation.models.{QuotaGuardInfo, QuotaInfo}
import domain.automation.agents.{Checkpoint, JsonCheckpoint, Lease, RunService, RunState, StepAttempt, StepState}
import domain.automation.models.{PlanReading, Price, Usage}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import kernel.Newtype
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.util.Random

abstract class RunStorageJsonContract extends RunReadContract:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private object Text extends Newtype[String, Pure]:
    def document(text: String): RunJobs.Document = RunJobs.Document.lift.carried(carry(text))
    def output(text: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(text))

  private def request(document: RunJobs.Document): RunService.Request =
    RunService.Request(RunJobs.Pipeline("scripted"), RunJobs.Target("json"), document, RunJobs.Dry.Yes)

  private def attempt(
      run: RunService.Record,
      output: Checkpoint.Output,
      clock: LeaseServiceContract.Moving
  ): StepAttempt =
    StepAttempt(
      run = run.row.id,
      checkpoint = Checkpoint(Checkpoint.Seq.first, Checkpoint.Name("json"), StepState.Done, output),
      attempt = StepState.Attempt(1),
      kind = StepAttempt.Kind.Code,
      model = None,
      actualModel = None,
      usage = Usage.none,
      cost = Price.Usd.none,
      error = None,
      started = RunJobs.Stamp.now(clock),
      finished = RunJobs.Stamp.now(clock),
      wouldWrite = Some(output),
      firstCallTokens = None,
      turns = None,
      trace = Vector.empty
    )

  test("parameters, checkpoints, dry writes and results share canonical JSON on both stores"):
    val examples = Vector(
      """ { "zz": [ true,null,1e3], "a": -0, "zz": [false,1.2300,"𝄞\n"] } """ ->
        """{"a": 0, "zz": [false, 1.2300, "𝄞\n"]}""",
      """{"𝄞":1,"é":2,"ab":3,"a":4}""" -> """{"a": 4, "ab": 3, "é": 2, "𝄞": 1}""",
      """["\/", "\u0001", {"x":1e-4}, 9007199254740993001]""" ->
        """["/", "\u0001", {"x": 0.0001}, 9007199254740993001]""",
      "null" -> "null"
    )
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("json:1"), Lease.Ttl(300L)))
      examples.foreach { (input, expected) =>
        val document = Text.document(input)
        val queued = value(runs.start(lease, request(document)))
        assertEquals(queued.row.params, Text.document(expected))
        assertEquals(value(runs.found(queued.row.id)).row.params, Text.document(expected))
        val running = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
        val written = value(journal.record(lease, attempt(running, Text.output(input), clock)))
        assertEquals(written.checkpoint.output, Text.output(expected))
        assertEquals(written.wouldWrite, Some(Text.output(expected)))
        assertEquals(journal.attempts(running.row.id), Right(Vector(written)))
        val result = value(runs.observed(lease, running.row.id)(_.modify(_.result).setTo(Some(document))))
        assertEquals(result.row.observed.result, Some(Text.document(expected)))
        assertEquals(runs.found(running.row.id), Right(result))
      }
    }

  test("malformed or unstorable JSON is refused without a row, attempt or observation update"):
    val invalid = Vector("[", "\"\\u0000\"", "{\"\\u0000\":1}", "1e1000000000", "1e-16384")
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("json:1"), Lease.Ttl(300L)))
      invalid.foreach(input => assert(runs.start(lease, request(Text.document(input))).isLeft))
      assertEquals(runs.listed, Right(Vector.empty))
      val queued = value(runs.start(lease, request(RunJobs.Document("{}"))))
      val running = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
      invalid.foreach { input =>
        val document = Text.document(input)
        assert(journal.record(lease, attempt(running, Text.output(input), clock)).isLeft)
        assert(
          journal
            .record(
              lease,
              attempt(running, Checkpoint.Output("null"), clock).modify(_.wouldWrite).setTo(Some(Text.output(input)))
            )
            .isLeft
        )
        assert(runs.observed(lease, running.row.id)(_.modify(_.result).setTo(Some(document))).isLeft)
        assertEquals(runs.found(running.row.id), Right(running))
        assertEquals(journal.attempts(running.row.id), Right(Vector.empty))
      }
    }

  test("typed nested checkpoint values read back exactly across canonical storage"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("json:1"), Lease.Ttl(300L)))
      val random = Random(3907L)
      val codec = JsonCheckpoint.of[QuotaGuardInfo]
      (0 until 40).foreach { _ =>
        val payload = QuotaGuardInfo(
          QuotaGuardInfo.Source("mod"),
          Vector.fill(4)(
            QuotaGuardInfo.Window(
              QuotaInfo.Kind("quoted \"𝄞\"\n"),
              QuotaInfo.Percent.lift.carried(
                PlanReading.Percent.of(
                  BigDecimal(BigDecimal(random.nextLong()).bigDecimal.movePointLeft(random.nextInt(8)))
                )
              ),
              None
            )
          )
        )
        val queued = value(runs.start(lease, request(RunJobs.Document("{}"))))
        val running = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
        val _ = value(journal.record(lease, attempt(running, codec.write(payload), clock)))
        val stored = value(journal.attempts(running.row.id)).head
        assertEquals(codec.read(stored.checkpoint.output), Right(payload))
      }
    }

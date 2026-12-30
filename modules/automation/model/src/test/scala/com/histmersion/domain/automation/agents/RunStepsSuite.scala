package com.histmersion
package domain.automation.agents

import domain.automation.models.{ModelClient, ModelRef, Price, Spending, Usage}
import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.{SharedMemory, SharedState}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicInteger

import scala.caps.SharedCapability

final class RunStepsSuite extends FunSuite:
  private given Creator = Creator.unrecorded
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
  private def value[A](result: Either[Problems, A]): A = result.fold(p => fail(p.toString), identity)
  private def errors: RunSteps.Errors = new RunSteps.Errors:
    def failed(problems: Problems): StepAttempt.Error = StepAttempt.Error("the code step failed")
    def entries(problems: Problems): RunJobs.Entries =
      problems.head match
        case RunSteps.Refused.Invalid(_, why) => RunJobs.Entries.lift.carried(why)
        case _                                => RunJobs.Entries.lift.carried(StepAttempt.Error("the code step failed"))
    def unexpected(failure: Throwable): Problems = NonEmptyVector.one(Engine.Refused.Interrupted)

  private def failureDocuments: StepJournal.Failures = new StepJournal.Failures:
    def written(error: StepAttempt.Error): RunJobs.Entries = RunJobs.Entries.lift.carried(error)
    def read(document: RunJobs.Entries): Option[StepAttempt.Error] = Some(StepAttempt.Error.lift.carried(document))

  private object Text extends Newtype[String, Pure]:
    def output(number: Int): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(number.toString))
    def integer(output: Checkpoint.Output): Either[RunSteps.Feedback, Int] =
      unwrap(lift.carried(output)).toIntOption.toRight(RunSteps.Feedback("expected an integer at $.value"))

  private def codec: RunSteps.Codec[Int] = new RunSteps.Codec[Int]:
    def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Int] = Text.integer(output)
    def write(value: Int): Checkpoint.Output = Text.output(value)

  final private class Fixture(dry: RunJobs.Dry):
    private val documents: RunService.Documents = new RunService.Documents:
      def canonical(document: RunJobs.Document): Either[Problems, RunJobs.Document] = Right(document)
    val memory = SharedMemory()
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("holder:1"), Lease.Ttl(300L)))
    val runs =
      RunService.InMemory(
        RunJobs.InMemory(memory.cell(Map.empty)),
        leases,
        clock,
        IdSource.counting(clock.instant()),
        documents
      )
    private val queued = value(
      runs.start(
        lease,
        RunService.Request(RunJobs.Pipeline("scripted"), RunJobs.Target("fixture"), RunJobs.Document("{}"), dry)
      )
    )
    val run = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
    val journal = StepJournal.InMemory(memory.cell(Vector.empty), runs, failures = failureDocuments, leases = leases)
    def steps: RunSteps =
      stepsUsing(journal)
    def stepsUsing(history: StepJournal): RunSteps =
      stepsOn(lease, Engine.Control(), history)
    def stepsOn(holder: Lease, control: Engine.Control, history: StepJournal): RunSteps =
      RunSteps(
        run,
        holder,
        runs,
        history,
        leases,
        clock,
        memory.cell(Checkpoint.Seq.first),
        errors = errors,
        control = control
      )
    def attempts: Vector[StepAttempt] = value(journal.attempts(run.row.id))

  final private class MovingClock(current: SharedState[Instant], zone: ZoneId) extends Clock:
    override def getZone: ZoneId = zone
    override def withZone(next: ZoneId): Clock = MovingClock(current, next)
    override def instant(): Instant = current.get()
    def advance(duration: Duration): Unit =
      val _ = current.updateAndGet(_.plus(duration))

  test("run progress measures successful, refused and thrown calls through its owned clock"):
    val fixture = Fixture(RunJobs.Dry.No)
    val moving = MovingClock(fixture.memory.cell(clock.instant()), ZoneOffset.UTC)
    val steps = RunSteps(
      fixture.run,
      fixture.lease,
      fixture.runs,
      fixture.journal,
      fixture.leases,
      moving,
      fixture.memory.cell(Checkpoint.Seq.first),
      errors
    )
    val progress = steps.progress
    assertEquals(
      progress.measured(ModelClient.Cycle.Turn) {
        moving.advance(Duration.ofMillis(25))
        Right(7)
      },
      Right(7)
    )
    val refused: Either[Problems, Unit] = Left(NonEmptyVector.one(Engine.Refused.Interrupted))
    assertEquals(
      progress.measured(ModelClient.Cycle.Step) {
        moving.advance(Duration.ofMillis(10))
        refused
      },
      refused
    )
    val failure = intercept[IllegalStateException] {
      progress.measured(ModelClient.Cycle.Turn) {
        moving.advance(Duration.ofMillis(5))
        throw IllegalStateException("unexpected provider failure")
      }
    }
    assertEquals(failure.getMessage, "unexpected provider failure")
    assertEquals(
      progress.spans,
      Vector(
        ModelClient.Span(ModelClient.Cycle.Turn, Duration.ofMillis(25)),
        ModelClient.Span(ModelClient.Cycle.Step, Duration.ofMillis(10)),
        ModelClient.Span(ModelClient.Cycle.Turn, Duration.ofMillis(5))
      )
    )

  test("trace latency conversion is bounded and retains subsecond milliseconds"):
    assertEquals(StepAttempt.Message.Latency.of(Duration.ofMillis(25)), StepAttempt.Message.Latency(25))
    assertEquals(StepAttempt.Message.Latency.of(Duration.ofMillis(-1)), StepAttempt.Message.Latency(0))
    assertEquals(
      StepAttempt.Message.Latency.of(Duration.ofSeconds(Long.MaxValue)),
      StepAttempt.Message.Latency(2147483647)
    )

  private def details: RunSteps.Details = RunSteps.Details(
    model = None,
    actualModel = None,
    usage = Usage.none,
    cost = Price.Usd.none,
    firstCallTokens = None,
    turns = None,
    trace = Vector.empty
  )

  private def sumFold(choose: Int -> RunSteps.Fold.Decision): RunSteps.Fold[Int, Int, Int] =
    new RunSteps.Fold[Int, Int, Int]:
      def inputs: Vector[Int] = Vector(1, 2, 3)
      def initial: Int = 0
      def state: RunSteps.Codec[Int] = codec
      def result: RunSteps.Codec[Int] = codec
      def decision(value: Int): RunSteps.Fold.Decision = choose(value)
      def finish(value: Int): Int = value

  Vector(RunJobs.Dry.No, RunJobs.Dry.Yes).foreach { dry =>
    val label = if dry == RunJobs.Dry.Yes then "dry" else "applied"
    test(s"a $label fetched fold resumes its cursor under a replacement holder and publishes one checkpoint"):
      val fixture = Fixture(dry)
      val owned = fixture.memory.cell(Vector.empty[Int])
      val reads = fixture.memory.cell(Vector.empty[Int])
      val control = Engine.Control()
      val fold = sumFold(_ => RunSteps.Fold.Decision.More)
      val interrupted = fixture
        .stepsOn(fixture.lease, control, fixture.journal)
        .folded(Checkpoint.Name("ingest"), fold)(input =>
          reads.set(reads.get() :+ input)
          if input == 2 then control.request(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)), None)
          Right(input)
        ) { (before, input, read, writes) =>
          writes
            .write(Text.output(input)) {
              owned.set(owned.get() :+ read)
              Right(())
            }(())
            .map(_ => before + read)
        }
      assert(interrupted.isLeft)
      assertEquals(reads.get(), Vector(1, 2))
      assertEquals(owned.get(), if dry == RunJobs.Dry.Yes then Vector.empty else Vector(1))
      val saved = value(fixture.runs.found(fixture.run.row.id)).row.observed.continuation.getOrElse(fail("cursor"))
      assertEquals(saved.output, RunJobs.Document("1"))
      assertEquals(saved.offset, RunJobs.Continuation.Offset(1))
      assertEquals(saved.writes, if dry == RunJobs.Dry.Yes then Vector(RunJobs.Document("1")) else Vector.empty)
      assertEquals(fixture.attempts, Vector.empty)
      val next = value(fixture.leases.takeOver(Lease.Name.agents, Lease.Owner("fold:2"), Lease.Ttl(300L)))
      val _ = value(fixture.runs.reconcile(next))
      val _ = value(fixture.runs.transition(next, fixture.run.row.id, expected = RunState.Paused, to = RunState.Queued))
      val _ =
        value(fixture.runs.transition(next, fixture.run.row.id, expected = RunState.Queued, to = RunState.Running))
      def resumed: Either[RunSteps.Halt, Int] = fixture
        .stepsOn(next, Engine.Control(), fixture.journal)
        .folded(Checkpoint.Name("ingest"), fold)(input =>
          reads.set(reads.get() :+ input)
          Right(input)
        ) { (before, input, read, writes) =>
          writes
            .write(Text.output(input)) {
              owned.set(owned.get() :+ read)
              Right(())
            }(())
            .map(_ => before + read)
        }
      assertEquals(resumed, Right(6))
      assertEquals(resumed, Right(6))
      assertEquals(reads.get(), Vector(1, 2, 2, 3))
      assertEquals(owned.get(), if dry == RunJobs.Dry.Yes then Vector.empty else Vector(1, 2, 3))
      assertEquals(value(fixture.runs.found(fixture.run.row.id)).row.observed.continuation, None)
      assertEquals(fixture.attempts.map(_.checkpoint.name), Vector(Checkpoint.Name("ingest")))
      assertEquals(fixture.attempts.map(_.checkpoint.output), Vector(Checkpoint.Output("6")))
      assertEquals(
        fixture.attempts.flatMap(_.wouldWrite),
        if dry == RunJobs.Dry.Yes then Vector(Checkpoint.Output("[1,2,3]")) else Vector.empty
      )
  }

  test("a fetched fold resumes delivery after commit before reading again or recording its final checkpoint"):
    val fixture = Fixture(RunJobs.Dry.No)
    val owned = fixture.memory.cell(Vector.empty[Int])
    val reads = fixture.memory.cell(Vector.empty[Int])
    val deliveries = fixture.memory.cell(Vector.empty[Int])
    val pending = fixture.memory.cell(initial = true)
    val after = (total: Int) =>
      assert(value(fixture.runs.found(fixture.run.row.id)).row.observed.continuation.nonEmpty)
      assertEquals(owned.get().sum, total)
      deliveries.set(deliveries.get() :+ total)
      if pending.get() then
        pending.set(value = false)
        Left(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)))
      else Right(())
    def execute: Either[RunSteps.Halt, Int] = fixture.steps.folded(
      Checkpoint.Name("ingest"),
      sumFold(_ => RunSteps.Fold.Decision.More),
      Some(after)
    )(input =>
      reads.set(reads.get() :+ input)
      Right(input)
    ) { (before, _, read, _) =>
      owned.set(owned.get() :+ read)
      Right(before + read)
    }
    assert(execute.isLeft)
    assertEquals(reads.get(), Vector(1))
    assertEquals(owned.get(), Vector(1))
    assertEquals(fixture.attempts, Vector.empty)
    assertEquals(execute, Right(6))
    assertEquals(deliveries.get(), Vector(1, 1, 3, 6))
    assertEquals(reads.get(), Vector(1, 2, 3))
    assertEquals(owned.get(), Vector(1, 2, 3))
    assertEquals(execute, Right(6))
    assertEquals(deliveries.get(), Vector(1, 1, 3, 6))
    assertEquals(fixture.attempts.size, 1)

  test("a fetched fold stops before another read once its accepted successes fill the allowance"):
    val fixture = Fixture(RunJobs.Dry.No)
    val reads = fixture.memory.cell(Vector.empty[Int])
    val fold = sumFold(value => if value >= 3 then RunSteps.Fold.Decision.Done else RunSteps.Fold.Decision.More)
    val result = fixture.steps.folded(Checkpoint.Name("ingest"), fold)(input =>
      reads.set(reads.get() :+ input)
      Right(input)
    )((before, _, read, _) => Right(before + read))
    assertEquals(result, Right(3))
    assertEquals(reads.get(), Vector(1, 2))
    assertEquals(value(fixture.runs.found(fixture.run.row.id)).row.observed.continuation, None)

  test("a fetched fold remains bounded even if its publication callback leaves the aggregate unchanged"):
    val fixture = Fixture(RunJobs.Dry.No)
    val reads = fixture.memory.cell(Vector.empty[Int])
    val result = fixture.steps.folded(Checkpoint.Name("ingest"), sumFold(_ => RunSteps.Fold.Decision.More))(input =>
      reads.set(reads.get() :+ input)
      Right(input)
    )((before, _, _, _) => Right(before))
    assertEquals(result, Right(0))
    assertEquals(reads.get(), Vector(1, 2, 3))

  test("a failed fold publication rolls back its owner write and resumes after the prior committed item"):
    val fixture = Fixture(RunJobs.Dry.No)
    val owned = fixture.memory.cell(Vector.empty[Int])
    val reads = fixture.memory.cell(Vector.empty[Int])
    val failure: Problems = NonEmptyVector.one(Engine.Refused.Interrupted)
    val fold = sumFold(_ => RunSteps.Fold.Decision.More)
    val failed = fixture.steps.folded(Checkpoint.Name("ingest"), fold)(input =>
      reads.set(reads.get() :+ input)
      Right(input)
    ) { (before, _, read, _) =>
      owned.set(owned.get() :+ read)
      if read == 2 then Left(failure) else Right(before + read)
    }
    assertEquals(failed, Left(RunSteps.Halt.Fail(failure)))
    assertEquals(reads.get(), Vector(1, 2))
    assertEquals(owned.get(), Vector(1))
    assertEquals(
      value(fixture.runs.found(fixture.run.row.id)).row.observed.continuation.map(_.offset),
      Some(RunJobs.Continuation.Offset(1))
    )
    val resumed = fixture.steps.folded(Checkpoint.Name("ingest"), fold)(input =>
      reads.set(reads.get() :+ input)
      Right(input)
    ) { (before, _, read, _) =>
      owned.set(owned.get() :+ read)
      Right(before + read)
    }
    assertEquals(resumed, Right(6))
    assertEquals(owned.get(), Vector(1, 2, 3))
    assertEquals(reads.get(), Vector(1, 2, 2, 3))
    assertEquals(fixture.attempts.map(_.checkpoint.state), Vector(StepState.Failed, StepState.Done))

  test("malformed fold state, a different step or an offset past its inputs refuses before fetching"):
    val original = RunJobs.Continuation(
      RunJobs.Continuation.Seq(1),
      RunJobs.Continuation.Name("ingest"),
      RunJobs.Document("1"),
      Vector.empty,
      RunJobs.Continuation.Offset(1)
    )
    Vector(
      original.modify(_.output).setTo(RunJobs.Document("\"invalid\"")),
      original.modify(_.name).setTo(RunJobs.Continuation.Name("other")),
      original.modify(_.offset).setTo(RunJobs.Continuation.Offset(4))
    ).foreach { frame =>
      val fixture = Fixture(RunJobs.Dry.No)
      val _ =
        value(fixture.runs.observed(fixture.lease, fixture.run.row.id)(_.modify(_.continuation).setTo(Some(frame))))
      val calls = AtomicInteger(0)
      val result = fixture.steps.folded(Checkpoint.Name("ingest"), sumFold(_ => RunSteps.Fold.Decision.More))(input =>
        val _ = calls.incrementAndGet()
        Right(input)
      )((before, _, read, _) => Right(before + read))
      assert(result.isLeft)
      assertEquals(calls.get(), 0)
      assertEquals(value(fixture.runs.found(fixture.run.row.id)).row.observed.continuation, Some(frame))
      assertEquals(fixture.attempts, Vector.empty)
    }

  test("losing the lease after a fold fetch publishes no owner value or progress"):
    val fixture = Fixture(RunJobs.Dry.No)
    val owned = fixture.memory.cell(0)
    val result = fixture.steps.folded(Checkpoint.Name("ingest"), sumFold(_ => RunSteps.Fold.Decision.More))(input =>
      fixture.leases.takeOver(Lease.Name.agents, Lease.Owner("fold:lost"), Lease.Ttl(300L)).map(_ => input)
    ) { (before, _, read, _) =>
      owned.set(read)
      Right(before + read)
    }
    assert(result.isLeft)
    assertEquals(owned.get(), 0)
    assertEquals(value(fixture.runs.found(fixture.run.row.id)).row.observed.continuation, None)
    assertEquals(fixture.attempts, Vector.empty)

  test("accepted warnings commit with the model checkpoint and survive replay without changing its shape"):
    val fixture = Fixture(RunJobs.Dry.No)
    val checks = AtomicInteger(0)
    val notice = RunJobs.Warning("rank: dropped an unlisted DOI")
    val accepted = new RunSteps.Codec[Int]:
      def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Int] = codec.read(output)
      def write(value: Int): Checkpoint.Output = codec.write(value)
      override def warnings(value: Int): Vector[RunJobs.Warning] =
        val _ = checks.incrementAndGet()
        Vector(notice, notice)
    assertEquals(
      fixture.steps.model(Checkpoint.Name("rank"), accepted, StepState.MaxRetries(0)) { _ =>
        Right(RunSteps.Answered(Right(7), details))
      },
      Right(7)
    )
    assertEquals(fixture.attempts.map(_.checkpoint.output), Vector(Checkpoint.Output("7")))
    assertEquals(value(fixture.runs.found(fixture.run.row.id)).row.observed.warnings, Vector(notice))
    assertEquals(
      fixture.steps.model(Checkpoint.Name("rank"), accepted, StepState.MaxRetries(0)) { _ =>
        throw AssertionError("the accepted model checkpoint must replay")
      },
      Right(7)
    )
    assertEquals(checks.get(), 1)
    assertEquals(value(fixture.runs.found(fixture.run.row.id)).row.observed.warnings, Vector(notice))

  test("a rejected model checkpoint rolls back its accepted warnings"):
    val fixture = Fixture(RunJobs.Dry.No)
    val rejected = new StepJournal:
      def attempts(run: Id[RunJobs.Row]): Either[Problems, Vector[StepAttempt]] = fixture.journal.attempts(run)
      def spending(run: Id[RunJobs.Row]): Either[Problems, Vector[Spending.Step]] = fixture.journal.spending(run)
      def prune(lease: Lease, before: RunJobs.Stamp)(using Creator): Either[Problems, StepJournal.Pruned] =
        fixture.journal.prune(lease, before)
      def summaries(runs: Vector[Id[RunJobs.Row]]): Either[Problems, Map[Id[RunJobs.Row], StepSummary]] =
        fixture.journal.summaries(runs)
      def managed(
          managers: Set[RunJobs.Manager],
          since: RunJobs.Stamp
      ): Either[Problems, Map[RunJobs.Manager, StepJournal.Spent]] = fixture.journal.managed(managers, since)
      def record(lease: Lease, attempt: StepAttempt)(using Creator): Either[Problems, StepAttempt] =
        Left(NonEmptyVector.one(StepJournal.Refused.Concurrent(attempt.run, attempt.checkpoint.seq)))
    val accepted = new RunSteps.Codec[Int]:
      def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Int] = codec.read(output)
      def write(value: Int): Checkpoint.Output = codec.write(value)
      override def warnings(value: Int): Vector[RunJobs.Warning] = Vector(RunJobs.Warning("a pending accepted warning"))
    val result = fixture.stepsUsing(rejected).model(Checkpoint.Name("rank"), accepted, StepState.MaxRetries(0)) { _ =>
      Right(RunSteps.Answered(Right(7), details))
    }
    assert(result.isLeft)
    assertEquals(fixture.attempts, Vector.empty)
    assertEquals(value(fixture.runs.found(fixture.run.row.id)).row.observed.warnings, Vector.empty)

  test("answer attribution survives replay and names the accepted attempt's selected model"):
    val fixture = Fixture(RunJobs.Dry.No)
    val name = Checkpoint.Name("propose")
    val definition = AgentDefinition.GoalPlanner.name
    val workflow = Creator.Workflow("plan-goal")
    val plugin = Creator.Plugin("engine")
    val first = fixture.steps
    val calls = AtomicInteger(0)
    assertEquals(
      first.model(name, codec, StepState.MaxRetries(1)) { _ =>
        val attempted = calls.incrementAndGet()
        Right(
          RunSteps.Answered(
            if attempted == 1 then Left(RunSteps.Feedback("retry")) else Right(7),
            details
              .modify(_.model)
              .setTo(Some(if attempted == 1 then ModelRef.Wire("mock:first") else ModelRef.Wire("mock:accepted")))
              .modify(_.actualModel)
              .setTo(Some(ModelRef.Wire("mock:served")))
          )
        )
      },
      Right(7)
    )
    val expected = Creator.Automated(
      plugin = Creator.Part.Known(Creator.Plugin("engine")),
      workflow = Creator.Part.Known(workflow),
      agent = Creator.Part.Known(
        Creator.Agent
          .Model(Creator.Definition("goal-planner"), Creator.Provider("mock"), Creator.LanguageModel("accepted"))
      ),
      surface = Creator.Part.Known(Creator.Surface.Internal)
    )
    assertEquals(first.answered(name, definition, plugin, workflow), Right(expected))
    val resumed = fixture.steps
    assertEquals(resumed.model(name, codec, StepState.MaxRetries(1))(_ => fail("replayed model")), Right(7))
    assertEquals(resumed.answered(name, definition, plugin, workflow), Right(expected))
    assertEquals(calls.get(), 2)
    val fallback = Creator.Automated(
      plugin = Creator.Part.Known(plugin),
      workflow = Creator.Part.Known(workflow),
      agent = Creator.Part.Known(Creator.Agent.RunModels(Some(Creator.Definition("goal-planner")))),
      surface = Creator.Part.Known(Creator.Surface.Internal)
    )
    assertEquals(
      resumed.answered(Checkpoint.Name("missing"), definition, plugin, workflow),
      Right(fallback)
    )

  test("law: a crash and resume reuse every completed step without repeating its body"):
    (1 to 40).foreach { size =>
      val fixture = Fixture(RunJobs.Dry.No)
      val calls = AtomicInteger(0)
      val first = fixture.steps
      val cut = size / 2
      (1 to cut).foreach { n =>
        assertEquals(first.code(Checkpoint.Name("code"), codec)(_ => Right(calls.incrementAndGet())), Right(n))
      }
      val resumed = fixture.steps
      (1 to size).foreach { n =>
        assertEquals(resumed.code(Checkpoint.Name("code"), codec)(_ => Right(calls.incrementAndGet())), Right(n))
      }
      assertEquals(calls.get(), size)
      assertEquals(fixture.attempts.size, size)
    }

  test("a validation failure records an attempt and the retry gets the validation's exact words"):
    val fixture = Fixture(RunJobs.Dry.No)
    val calls = AtomicInteger(0)
    val why = RunSteps.Feedback("expected an integer at $.value")
    val result = fixture.steps.model(Checkpoint.Name("model"), codec, StepState.MaxRetries(2)) { feedback =>
      if calls.incrementAndGet() == 1 then
        assertEquals(feedback, RunSteps.Feedback.empty)
        Right(RunSteps.Answered(Left(why), details))
      else
        assertEquals(feedback, why)
        Right(RunSteps.Answered(Right(7), details))
    }
    assertEquals(result, Right(7))
    assertEquals(fixture.attempts.map(_.checkpoint.state), Vector(StepState.Failed, StepState.Done))
    assertEquals(
      fixture.steps.model(Checkpoint.Name("model"), codec, StepState.MaxRetries(2)) { _ =>
        val _ = calls.incrementAndGet()
        Right(RunSteps.Answered(Right(9), details))
      },
      Right(7)
    )
    assertEquals(calls.get(), 2)

  test("structured model rejections survive journal publication and exhausted retries"):
    val fixture = Fixture(RunJobs.Dry.No)
    val why = RunSteps.Feedback("copy the quote exactly")
    val problems = NonEmptyVector.one(
      RunSteps.Refused.Declined(
        Checkpoint.Name("checked"),
        why,
        NonEmptyVector.one(Engine.Refused.Interrupted)
      )
    )
    val result = fixture.steps.model(Checkpoint.Name("checked"), codec, StepState.MaxRetries(0)) { _ =>
      Right(RunSteps.Answered(Left(why), details, problems = Some(problems)))
    }
    assertEquals(result, Left(RunSteps.Halt.Fail(problems)))
    val attempts = fixture.attempts
    assertEquals(attempts.map(_.error), Vector(Some(StepAttempt.Error("the code step failed"))))
    assertEquals(attempts.map(_.errorEntries), Vector(Some(errors.entries(problems))))

  test("validation sees the final persisted attempt and replay never validates again"):
    val fixture = Fixture(RunJobs.Dry.No)
    val rounds = fixture.memory.cell(Vector.empty[RunSteps.Round])
    def execute: Either[RunSteps.Halt, Int] =
      fixture.steps.modelWithRound(Checkpoint.Name("checked"), codec, StepState.MaxRetries(2)) { (_, round) =>
        val _ = rounds.updateAndGet(_ :+ round)
        Right(
          RunSteps.Answered(
            if round == RunSteps.Round.Last then Right(7) else Left(RunSteps.Feedback("ask again")),
            details
          )
        )
      }
    assertEquals(execute, Right(7))
    assertEquals(rounds.get(), Vector(RunSteps.Round.More, RunSteps.Round.More, RunSteps.Round.Last))
    assertEquals(execute, Right(7))
    assertEquals(rounds.get().size, 3)
    val once = Fixture(RunJobs.Dry.No)
    assertEquals(
      once.steps.modelWithRound(Checkpoint.Name("once"), codec, StepState.MaxRetries(0)) { (_, round) =>
        assertEquals(round, RunSteps.Round.Last)
        Right(RunSteps.Answered(Right(9), details))
      },
      Right(9)
    )

  test("resuming a paused model starts fresh feedback and preserves the remaining validation attempts"):
    val fixture = Fixture(RunJobs.Dry.No)
    val why = RunSteps.Feedback("copy the quote exactly")
    val halt = RunSteps.Halt.Pause(NonEmptyVector.one(RunSteps.Refused.Invalid(Checkpoint.Name("checked"), why)))
    assertEquals(
      fixture.steps.modelWithRound(Checkpoint.Name("checked"), codec, StepState.MaxRetries(2)) { (_, round) =>
        assertEquals(round, RunSteps.Round.More)
        Right(RunSteps.Answered(Left(why), details, Some(halt)))
      },
      Left(halt)
    )
    val rounds = fixture.memory.cell(Vector.empty[RunSteps.Round])
    assertEquals(
      fixture.steps.modelWithRound(Checkpoint.Name("checked"), codec, StepState.MaxRetries(2)) { (feedback, round) =>
        assertEquals(feedback, if rounds.get().isEmpty then RunSteps.Feedback.empty else why)
        val _ = rounds.updateAndGet(_ :+ round)
        Right(RunSteps.Answered(if round == RunSteps.Round.Last then Right(7) else Left(why), details))
      },
      Right(7)
    )
    assertEquals(rounds.get(), Vector(RunSteps.Round.More, RunSteps.Round.Last))

  test("a dry run records skipped writes, stays dry across resume, and replay does not run them"):
    val fixture = Fixture(RunJobs.Dry.Yes)
    val written = AtomicInteger(0)
    val name = Checkpoint.Name("write")
    val result = fixture.steps.code(name, codec) { writes =>
      writes.write(Checkpoint.Output("{\"what\":\"patch\"}"))(Right(written.incrementAndGet()))(7)
    }
    assertEquals(result, Right(7))
    assertEquals(written.get(), 0)
    assertEquals(fixture.attempts.flatMap(_.wouldWrite), Vector(Checkpoint.Output("[{\"what\":\"patch\"}]")))
    assertEquals(fixture.steps.code(name, codec)(_ => Right(written.incrementAndGet())), Right(7))
    assertEquals(written.get(), 0)

  test("an output-limit halt records its failed attempt and pauses without spending a retry"):
    val fixture = Fixture(RunJobs.Dry.No)
    val calls = AtomicInteger(0)
    val problem = RunSteps.Refused.Invalid(Checkpoint.Name("model"), RunSteps.Feedback("output limit"))
    val halt = RunSteps.Halt.Pause(NonEmptyVector.one(problem))
    val result = fixture.steps.model(Checkpoint.Name("model"), codec, StepState.MaxRetries(3)) { _ =>
      val _ = calls.incrementAndGet()
      Right(RunSteps.Answered(Left(RunSteps.Feedback("output limit")), details, Some(halt)))
    }
    assertEquals(result, Left(halt))
    assertEquals(calls.get(), 1)
    assertEquals(fixture.attempts.map(_.checkpoint.state), Vector(StepState.Failed))
    assertEquals(fixture.attempts.flatMap(_.error), Vector(StepAttempt.Error("output limit")))

  test("model handoffs retain spending and feedback without consuming judged answer rounds"):
    val fixture = Fixture(RunJobs.Dry.No)
    val calls = fixture.memory.cell(Vector.empty[(RunSteps.Feedback, RunSteps.Round)])
    val why = NonEmptyVector.one(Engine.Refused.Interrupted)
    val usage = Usage.none.modify(_.input).setTo(Usage.Tokens(11L))
    val price = value(Price.Spec.prices(Price.Spec("fixture=1/2"))).getOrElse(ModelRef.Model("fixture"), fail("price"))
    val trace = Vector(
      StepAttempt.Message(
        StepAttempt.Message.Number(1),
        StepAttempt.Message.Role("user"),
        content = Some(StepAttempt.Message.Text("request")),
        tool = None,
        input = None,
        result = None,
        latency = Some(StepAttempt.Message.Latency(3))
      )
    )
    val metered = details
      .modify(_.usage)
      .setTo(usage)
      .modify(_.cost)
      .setTo(price.cost(usage))
      .modify(_.trace)
      .setTo(trace)
    val name = Checkpoint.Name("handoff")
    val result = fixture.steps.modelWithFallback(name, codec, StepState.MaxRetries(1)) { (feedback, round) =>
      val seen = calls.updateAndGet(_ :+ (feedback -> round))
      Right(seen.size match
        case 1 | 2 | 4 => RunSteps.ModelAnswer.Limited(metered, why)
        case 3         => RunSteps.ModelAnswer.Judged(RunSteps.Answered(Left(RunSteps.Feedback("amend")), metered))
        case _         => RunSteps.ModelAnswer.Judged(RunSteps.Answered(Right(7), metered)))
    }
    assertEquals(result, Right(7))
    assertEquals(
      calls.get().map(_._2),
      Vector(RunSteps.Round.More, RunSteps.Round.More, RunSteps.Round.More, RunSteps.Round.Last, RunSteps.Round.Last)
    )
    assertEquals(
      calls.get().map(_._1),
      Vector.fill(3)(RunSteps.Feedback.empty) ++ Vector.fill(2)(RunSteps.Feedback("amend"))
    )
    assertEquals(
      fixture.attempts.map(_.attempt),
      Vector.iterate(StepState.Attempt.next(StepState.Attempt.none), 5)(StepState.Attempt.next)
    )
    assertEquals(fixture.attempts.map(_.checkpoint.state), Vector.fill(4)(StepState.Failed) :+ StepState.Done)
    assertEquals(fixture.attempts.map(_.usage.input), Vector.fill(5)(Usage.Tokens(11L)))
    assert(metered.cost != Price.Usd.none)
    assertEquals(fixture.attempts.map(_.cost), Vector.fill(5)(metered.cost))
    assertEquals(fixture.attempts.map(_.trace), Vector.fill(5)(trace))
    assertEquals(
      fixture.steps.modelWithFallback(name, codec, StepState.MaxRetries(1)) { (_, _) =>
        fail("an accepted checkpoint must not select or call another model")
      },
      Right(7)
    )

  test("zero validation retries still permits model handoff before the one judged answer"):
    val fixture = Fixture(RunJobs.Dry.Yes)
    val calls = AtomicInteger(0)
    val result = fixture.steps.modelWithFallback(Checkpoint.Name("handoff"), codec, StepState.MaxRetries(0)) {
      (_, round) =>
        assertEquals(round, RunSteps.Round.Last)
        Right(if calls.incrementAndGet() <= 2 then
          RunSteps.ModelAnswer.Limited(details, NonEmptyVector.one(Engine.Refused.Interrupted))
        else RunSteps.ModelAnswer.Judged(RunSteps.Answered(Right(7), details)))
    }
    assertEquals(result, Right(7))
    assertEquals(calls.get(), 3)
    assertEquals(fixture.attempts.map(_.checkpoint.state), Vector(StepState.Failed, StepState.Failed, StepState.Done))

  test("a paused zero-retry step can resume with one last judged answer"):
    val fixture = Fixture(RunJobs.Dry.No)
    val name = Checkpoint.Name("paused")
    val halt = RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Interrupted))
    val paused = fixture.steps.modelWithRound(name, codec, StepState.MaxRetries(0)) { (_, round) =>
      assertEquals(round, RunSteps.Round.Last)
      Right(RunSteps.Answered(Left(RunSteps.Feedback("provider stopped")), details, Some(halt)))
    }
    assertEquals(paused, Left(halt))
    assertEquals(
      fixture.steps.modelWithRound(name, codec, StepState.MaxRetries(0)) { (_, round) =>
        assertEquals(round, RunSteps.Round.Last)
        Right(RunSteps.Answered(Right(7), details))
      },
      Right(7)
    )
    assertEquals(fixture.attempts.map(_.checkpoint.state), Vector(StepState.Failed, StepState.Done))

  test("an unsettled model chain stops at the original call allowance plus eight handoffs"):
    val fixture = Fixture(RunJobs.Dry.No)
    val calls = AtomicInteger(0)
    val name = Checkpoint.Name("unsettled")
    val result = fixture.steps.modelWithFallback(name, codec, StepState.MaxRetries(0)) { (_, _) =>
      val _ = calls.incrementAndGet()
      Right(RunSteps.ModelAnswer.Limited(details, NonEmptyVector.one(Engine.Refused.Interrupted)))
    }
    assertEquals(result, Left(RunSteps.Halt.Fail(NonEmptyVector.one(RunSteps.Refused.Unsettled(name)))))
    assertEquals(calls.get(), 9)
    assertEquals(fixture.attempts.size, 9)

  test("the model call range refuses repeated or wrapped attempt ordinals"):
    assert(
      !StepState.Attempt.modelCallAllowed(
        attempt = StepState.Attempt(1),
        recorded = StepState.Attempt(1),
        StepState.MaxRetries(0)
      )
    )
    assert(
      !StepState.Attempt.modelCallAllowed(
        attempt = StepState.Attempt(-2147483648),
        recorded = StepState.Attempt(2147483647),
        StepState.MaxRetries(0)
      )
    )

  test("a code step's owner write rolls back if it crashes before its checkpoint"):
    val fixture = Fixture(RunJobs.Dry.No)
    val owned = fixture.memory.cell(0)
    val result = fixture.steps.code(Checkpoint.Name("code"), codec) { _ =>
      owned.set(1)
      throw IllegalStateException("before the checkpoint")
    }
    assert(result.isLeft)
    assertEquals(owned.get(), 0)
    assertEquals(fixture.attempts.map(_.checkpoint.state), Vector(StepState.Failed))
    assertEquals(fixture.attempts.flatMap(_.error), Vector(StepAttempt.Error("the code step failed")))

  test("parallel numbering follows declaration order and every finished branch replays"):
    val fixture = Fixture(RunJobs.Dry.No)
    val calls = AtomicInteger(0)
    def parallel(steps: RunSteps): Either[RunSteps.Halt, Vector[Int]] = steps.parallel(
      Vector(1, 2, 3).map(n =>
        steps.codeBranch(Checkpoint.Name("parallel"), codec) { _ =>
          val _ = calls.incrementAndGet()
          Right(n)
        }
      )
    )
    assertEquals(parallel(fixture.steps), Right(Vector(1, 2, 3)))
    assertEquals(parallel(fixture.steps), Right(Vector(1, 2, 3)))
    assertEquals(calls.get(), 3)
    assertEquals(
      fixture.attempts.map(_.checkpoint.seq),
      Vector(Checkpoint.Seq(1), Checkpoint.Seq(2), Checkpoint.Seq(3))
    )

  test("an upstream read stays outside the owner transaction and a failed publication can retry"):
    val fixture = Fixture(RunJobs.Dry.No)
    val reads = fixture.memory.cell(0)
    val owned = fixture.memory.cell(0)
    val failure = NonEmptyVector.one(Engine.Refused.Interrupted)
    def fetched: Either[Problems, Int] =
      Right(reads.updateAndGet(_ + 1))
    val failed = fixture.steps.fetched(Checkpoint.Name("upstream"), codec)(_ => fetched) { (_, _) =>
      owned.set(1)
      Left(failure)
    }
    assertEquals(failed, Left(RunSteps.Halt.Fail(failure)))
    assertEquals(reads.get(), 1)
    assertEquals(owned.get(), 0)
    assertEquals(fixture.attempts.map(_.checkpoint.state), Vector(StepState.Failed))
    val retried = fixture.steps.fetched(Checkpoint.Name("upstream"), codec)(_ => fetched) { (read, _) =>
      owned.set(read)
      Right(read)
    }
    assertEquals(retried, Right(2))
    assertEquals(owned.get(), 2)
    assertEquals(fixture.attempts.map(_.checkpoint.state), Vector(StepState.Failed, StepState.Done))
    assertEquals(
      fixture.steps.fetched(Checkpoint.Name("upstream"), codec)(_ => fetched)((read, _) => Right(read)),
      Right(2)
    )
    assertEquals(reads.get(), 2)

  test("losing the lease during an upstream read publishes no owner writes or checkpoint"):
    val fixture = Fixture(RunJobs.Dry.No)
    val owned = fixture.memory.cell(0)
    val result = fixture.steps.fetched(Checkpoint.Name("upstream"), codec)(_ =>
      fixture.leases.takeOver(Lease.Name.agents, Lease.Owner("holder:2"), Lease.Ttl(300L)).map(_ => 7)
    ) { (read, _) =>
      owned.set(read)
      Right(read)
    }
    assert(result.isLeft)
    assertEquals(owned.get(), 0)
    assertEquals(fixture.attempts, Vector.empty)

  test("workflow warnings and the final result publish with a checkpoint, roll back and replay without duplication"):
    val fixture = Fixture(RunJobs.Dry.No)
    val failure = NonEmptyVector.one(Engine.Refused.Interrupted)
    val warning = RunJobs.Warning("a source is retracted")
    val progress = RunJobs.Progress("currency checked")
    val result = RunJobs.Document("{\"checked\":1}")
    val first = fixture.steps
    val observations = first.observations
    assertEquals(
      first.code(Checkpoint.Name("close"), codec) { _ =>
        for
          _ <- observations.warning(warning)
          _ <- observations.finished(progress, Some(result))
          value <- Left(failure)
        yield value
      },
      Left(RunSteps.Halt.Fail(failure))
    )
    assertEquals(value(fixture.runs.found(fixture.run.row.id)).row.observed, RunJobs.Observed.empty)
    val retried = fixture.steps
    val published = retried.observations
    assertEquals(
      retried.code(Checkpoint.Name("close"), codec) { _ =>
        for
          _ <- published.warning(warning)
          _ <- published.warning(warning)
          _ <- published.finished(progress, Some(result))
        yield 7
      },
      Right(7)
    )
    val observed = value(fixture.runs.found(fixture.run.row.id)).row.observed
    assertEquals(observed.warnings, Vector(warning))
    assertEquals(observed.progress, Some(progress))
    assertEquals(observed.result, Some(result))
    assertEquals(fixture.steps.code(Checkpoint.Name("close"), codec)(_ => fail("replayed")), Right(7))
    assertEquals(value(fixture.runs.found(fixture.run.row.id)).row.observed, observed)

  test("workflow observations refuse a stale lease and a cancelled run"):
    Vector(RunState.Running, RunState.Cancelled).foreach { state =>
      val fixture = Fixture(RunJobs.Dry.No)
      val observations = fixture.steps.observations
      if state == RunState.Running then
        val _ = value(fixture.leases.takeOver(Lease.Name.agents, Lease.Owner("holder:2"), Lease.Ttl(300L)))
      else
        val _ =
          value(fixture.runs.transition(fixture.lease, fixture.run.row.id, expected = RunState.Running, to = state))
      assert(observations.warning(RunJobs.Warning("stale")).isLeft)
      assert(observations.finished(RunJobs.Progress("stale"), None).isLeft)
      assertEquals(value(fixture.runs.found(fixture.run.row.id)).row.observed, RunJobs.Observed.empty)
    }

  test("a dry upstream checkpoint reads once and records its skipped owner write"):
    val fixture = Fixture(RunJobs.Dry.Yes)
    val reads = AtomicInteger(0)
    val owned = fixture.memory.cell(0)
    def execute: Either[RunSteps.Halt, Int] =
      fixture.steps.fetched(Checkpoint.Name("upstream"), codec)(_ => Right(reads.incrementAndGet())) { (read, writes) =>
        writes.write(Checkpoint.Output("{\"what\":\"upstream\"}")) {
          owned.set(read)
          Right(read)
        }(7)
      }
    assertEquals(execute, Right(7))
    assertEquals(execute, Right(7))
    assertEquals(reads.get(), 1)
    assertEquals(owned.get(), 0)
    assertEquals(fixture.attempts.flatMap(_.wouldWrite), Vector(Checkpoint.Output("[{\"what\":\"upstream\"}]")))

  test("a reordered checkpoint is refused before running a different step"):
    val fixture = Fixture(RunJobs.Dry.No)
    assertEquals(fixture.steps.code(Checkpoint.Name("first"), codec)(_ => Right(1)), Right(1))
    val calls = AtomicInteger(0)
    assert(fixture.steps.code(Checkpoint.Name("changed"), codec)(_ => Right(calls.incrementAndGet())).isLeft)
    assertEquals(calls.get(), 0)

  test("parallel model branches retain their client capture until every branch joins and then replay"):
    val fixture = Fixture(RunJobs.Dry.No)
    val calls = AtomicInteger(0)
    val client = new RunStepsSuite.Client:
      def answer: RunSteps.Answered[Int] =
        val _ = calls.incrementAndGet()
        RunSteps.Answered(Right(7), details)
    def execute: Either[RunSteps.Halt, Vector[Int]] =
      val steps = fixture.steps
      val branches = Vector.fill(3)(
        steps.modelBranch(Checkpoint.Name("parallel-model"), codec, StepState.MaxRetries(0))(_ => Right(client.answer))
      )
      steps.parallel(branches)
    assertEquals(execute, Right(Vector(7, 7, 7)))
    assertEquals(execute, Right(Vector(7, 7, 7)))
    assertEquals(calls.get(), 3)
    assertEquals(
      fixture.attempts.map(_.checkpoint.seq),
      Vector(Checkpoint.Seq(1), Checkpoint.Seq(2), Checkpoint.Seq(3))
    )

object RunStepsSuite:
  private trait Client extends SharedCapability:
    def answer: RunSteps.Answered[Int]

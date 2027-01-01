package com.histmersion
package server

import domain.automation.agents.{
  Checkpoint,
  Engine,
  Lease,
  LeaseService,
  RunRetention,
  RunService,
  RunState,
  RunSteps,
  StepAttempt,
  StepJournal,
  StepState,
  ToolName
}
import domain.automation.models.{
  Admissions,
  Answer,
  Budgets,
  Measure,
  Message,
  ModelClient,
  ModelClients,
  ModelRef,
  ModelTurn,
  PlanPool,
  Price,
  ReservingClient,
  ReservingClients,
  Spend,
  Spending,
  ToolLoop,
  Usage
}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import util.database.SharedMemory
import util.jobs.RunJobs
import util.runtime.{Live, Scope}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

abstract class StepJournalContract extends FunSuite:
  protected def withJournal[A](use: (RunService, LeaseService, StepJournal, LeaseServiceContract.Moving) => A): A

  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(p => fail(p.toString), identity)

  private def started(runs: RunService, leases: LeaseService): (Lease, RunService.Record) =
    val lease = value(leases.takeOver(Lease.Name.agents, LeaseServiceContract.A, LeaseServiceContract.Ttl))
    val queued = value(
      runs.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("scripted"),
          RunJobs.Target("fixture"),
          RunJobs.Document("{}"),
          RunJobs.Dry.Yes
        )
      )
    )
    (lease, value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running)))

  private def attempt(run: RunService.Record, clock: LeaseServiceContract.Moving): StepAttempt =
    StepAttempt(
      run = run.row.id,
      checkpoint =
        Checkpoint(Checkpoint.Seq.first, Checkpoint.Name("code"), StepState.Done, Checkpoint.Output("\"ok\"")),
      attempt = StepState.Attempt(1),
      kind = StepAttempt.Kind.Code,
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
      trace = Vector(
        StepAttempt.Message(
          StepAttempt.Message.Number(1),
          StepAttempt.Message.Role("user"),
          content = Some(StepAttempt.Message.Text("prompt")),
          tool = None,
          input = None,
          result = None,
          latency = None
        )
      )
    )

  test("an attempt and every trace message publish together and read back unchanged"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val record = attempt(run, clock)
      assertEquals(journal.record(lease, record), Right(record))
      assertEquals(journal.attempts(run.row.id), Right(Vector(record)))
      assert(journal.record(lease, record).isLeft)
      assertEquals(journal.attempts(run.row.id), Right(Vector(record)))
    }

  test("trace retention deletes only messages strictly before its cutoff and preserves every checkpoint"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val old = attempt(run, clock)
      val _ = value(journal.record(lease, old))
      clock.advance(1L)
      val cutoff = RunJobs.Stamp.now(clock)
      val atCutoff = attempt(run, clock).modify(_.checkpoint.seq).setTo(Checkpoint.Seq(2))
      val _ = value(journal.record(lease, atCutoff))
      clock.advance(1L)
      val recent = attempt(run, clock).modify(_.checkpoint.seq).setTo(Checkpoint.Seq(3))
      val _ = value(journal.record(lease, recent))
      val summaries = value(journal.summaries(Vector(run.row.id)))
      assertEquals(journal.prune(lease, cutoff), Right(StepJournal.Pruned(1)))
      assertEquals(
        journal.attempts(run.row.id),
        Right(Vector(old.modify(_.trace).setTo(Vector.empty), atCutoff, recent))
      )
      assertEquals(journal.summaries(Vector(run.row.id)), Right(summaries))
      assertEquals(journal.prune(lease, cutoff), Right(StepJournal.Pruned(0)))
    }

  test("a stale holder cannot prune traces after takeover"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val record = attempt(run, clock)
      val _ = value(journal.record(lease, record))
      val replacement = value(leases.takeOver(Lease.Name.agents, Lease.Owner("trace:2"), Lease.Ttl(300L)))
      val cutoff = RunJobs.Stamp.after(RunJobs.Stamp.now(clock), Duration.ofSeconds(1L))
      assert(journal.prune(lease, cutoff).isLeft)
      assertEquals(journal.attempts(run.row.id), Right(Vector(record)))
      assertEquals(journal.prune(replacement, cutoff), Right(StepJournal.Pruned(1)))
      assertEquals(journal.attempts(run.row.id), Right(Vector(record.modify(_.trace).setTo(Vector.empty))))
    }

  test("the engine prunes on reconciliation and after runs with a live policy and an injected-clock interval"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, oldRun) = started(runs, leases)
      val old = attempt(oldRun, clock)
      val _ = value(journal.record(lease, old))
      val _ = value(runs.transition(lease, oldRun.row.id, expected = RunState.Running, to = RunState.Done))
      val current = value(leases.takeOver(Lease.Name.agents, Lease.Owner("trace:engine"), Lease.Ttl(3000000L)))
      clock.advance(86401L)
      val policy = SharedMemory().cell(Option(RunRetention(keep = Duration.ofDays(1), every = Duration.ofHours(1))))
      val live = new Live[Option[RunRetention]]:
        def current: Option[RunRetention] = policy.get()
      val workflows = new Engine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] = Right(())
      val engine = Engine(
        runs,
        journal,
        leases,
        workflows,
        clock,
        SharedMemory(),
        RunErrors(AgentsAnswers(), RunServiceContract.ids(clock), RunErrors.Wording.none),
        RunSupervisorFixture.watchdog,
        live
      )
      val _ = value(engine.reconcile(current))
      assertEquals(journal.attempts(oldRun.row.id), Right(Vector(old.modify(_.trace).setTo(Vector.empty))))
      val request = RunService.Request(
        RunJobs.Pipeline("scripted"),
        RunJobs.Target("trace"),
        RunJobs.Document("{}"),
        RunJobs.Dry.No
      )
      val queued = value(runs.start(current, request))
      val running = value(runs.transition(current, queued.row.id, expected = RunState.Queued, to = RunState.Running))
      val recent = attempt(running, clock)
      val _ = value(journal.record(current, recent))
      val _ = value(runs.transition(current, running.row.id, expected = RunState.Running, to = RunState.Done))
      policy.set(Some(RunRetention(keep = Duration.ofSeconds(1), every = Duration.ofHours(1))))
      def runOne(): Unit =
        val next = value(engine.start(current, request))
        assertEquals(value(engine.execute(current, next.row.id)).state, RunState.Done)
      clock.advance(2L)
      runOne()
      assertEquals(journal.attempts(running.row.id), Right(Vector(recent)))
      clock.advance(3600L)
      runOne()
      assertEquals(journal.attempts(running.row.id), Right(Vector(recent.modify(_.trace).setTo(Vector.empty))))
      assertEquals(value(runs.found(oldRun.row.id)).state, RunState.Done)
      assertEquals(value(runs.found(running.row.id)).state, RunState.Done)
    }

  test("a manager's spend since a moment sums its runs' attempts finished since then, USD and tokens in and out"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, LeaseServiceContract.A, LeaseServiceContract.Ttl))
      def managedRun(manager: Option[RunJobs.Manager]): RunService.Record =
        val queued = value(
          runs.start(
            lease,
            RunService.Request(
              RunJobs.Pipeline("scripted"),
              RunJobs.Target("fixture"),
              RunJobs.Document("{}"),
              RunJobs.Dry.Yes,
              specification = RunJobs.Specification.empty.modify(_.manager).setTo(manager)
            )
          )
        )
        value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
      val watch = RunJobs.Manager("watch:bronze-age")
      val review = RunJobs.Manager("review:main")
      val watching = managedRun(Some(watch))
      val reviewing = managedRun(Some(review))
      val unmanaged = managedRun(None)
      val used = Usage(
        input = Usage.Tokens(100L),
        output = Usage.Tokens(20L),
        cacheRead = Usage.Tokens(7L),
        cacheWrite = Usage.Tokens.none,
        reasoning = Usage.Tokens.none
      )
      val price = value(Price.Spec.prices(Price.Spec("fixture=2/3/5/7"))).values.head
      def spent(run: RunService.Record, seq: Checkpoint.Seq): StepAttempt =
        attempt(run, clock)
          .modify(_.checkpoint.seq)
          .setTo(seq)
          .modify(_.usage)
          .setTo(used)
          .modify(_.cost)
          .setTo(price.cost(used))
      val _ = value(journal.record(lease, spent(watching, Checkpoint.Seq(1))))
      clock.advance(1L)
      val since = RunJobs.Stamp.now(clock)
      Vector(
        watching -> Checkpoint.Seq(2),
        watching -> Checkpoint.Seq(3),
        reviewing -> Checkpoint.Seq(1),
        unmanaged -> Checkpoint.Seq(1)
      ).foreach { (run, seq) =>
        val _ = value(journal.record(lease, spent(run, seq)))
      }
      val one = StepJournal.Spent(usd = price.cost(used), tokens = Usage.Tokens(120L))
      val two = StepJournal.Spent(
        usd = Price.Usd.total(Vector(price.cost(used), price.cost(used))),
        tokens = Usage.Tokens(240L)
      )
      assertEquals(journal.managed(Set(watch, review), since), Right(Map(watch -> two, review -> one)))
      assertEquals(journal.managed(Set(review), since), Right(Map(review -> one)))
      assertEquals(journal.managed(Set.empty, since), Right(Map.empty))
      clock.advance(1L)
      assertEquals(journal.managed(Set(watch, review), RunJobs.Stamp.now(clock)), Right(Map.empty))
    }

  test("run spending reads every model attempt in checkpoint order with its configured model and excludes code"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      assertEquals(journal.spending(run.row.id), Right(Vector.empty))
      val used = Usage(
        input = Usage.Tokens(101L),
        output = Usage.Tokens(17L),
        cacheRead = Usage.Tokens(23L),
        cacheWrite = Usage.Tokens(31L),
        reasoning = Usage.Tokens.none
      )
      val price = value(Price.Spec.prices(Price.Spec("fixture=2/3/5/7"))).values.head
      val failed = attempt(run, clock)
        .modify(_.kind)
        .setTo(StepAttempt.Kind.Model)
        .modify(_.checkpoint.state)
        .setTo(StepState.Failed)
        .modify(_.model)
        .setTo(Some(ModelRef.Wire("local:fixture")))
        .modify(_.actualModel)
        .setTo(Some(ModelRef.Wire("served")))
        .modify(_.usage)
        .setTo(used)
        .modify(_.cost)
        .setTo(price.cost(used))
      val _ = value(journal.record(lease, failed))
      clock.advance(1L)
      val done = failed
        .modify(_.attempt)
        .setTo(StepState.Attempt(2))
        .modify(_.checkpoint.state)
        .setTo(StepState.Done)
        .modify(_.finished)
        .setTo(RunJobs.Stamp.now(clock))
      val _ = value(journal.record(lease, done))
      val code = attempt(run, clock)
        .modify(_.checkpoint.seq)
        .setTo(Checkpoint.Seq(2))
        .modify(_.usage)
        .setTo(used)
        .modify(_.cost)
        .setTo(price.cost(used))
      val _ = value(journal.record(lease, code))
      assertEquals(
        journal.spending(run.row.id),
        Right(
          Vector(failed, done).map(attempt =>
            Spending.Step(
              ModelRef.Wire("local:fixture"),
              Spend.At.lift.carried(attempt.finished),
              used,
              price.cost(used)
            )
          )
        )
      )
    }

  test("model spending without a configured model is refused without guessing from the served model"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val record = attempt(run, clock)
        .modify(_.kind)
        .setTo(StepAttempt.Kind.Model)
        .modify(_.actualModel)
        .setTo(Some(ModelRef.Wire("served")))
      val _ = value(journal.record(lease, record))
      assert(
        journal
          .spending(run.row.id)
          .left
          .toOption
          .exists(_.toVector.contains(StepJournal.Refused.ModelMissing(run.row.id)))
      )
      assertEquals(journal.attempts(run.row.id), Right(Vector(record)))
    }

  test("run client recovery restores failed and successful metered usage once and honors raised budgets"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val ref = ModelRef(ModelRef.Provider("local"), ModelRef.Model("fixture"))
      val used = Usage(
        input = Usage.Tokens(50000L),
        output = Usage.Tokens.none,
        cacheRead = Usage.Tokens.none,
        cacheWrite = Usage.Tokens.none,
        reasoning = Usage.Tokens.none
      )
      val failed = attempt(run, clock)
        .modify(_.kind)
        .setTo(StepAttempt.Kind.Model)
        .modify(_.checkpoint.state)
        .setTo(StepState.Failed)
        .modify(_.model)
        .setTo(Some(ref.wire))
        .modify(_.usage)
        .setTo(used)
      val _ = value(journal.record(lease, failed))
      val _ = value(
        journal.record(
          lease,
          failed
            .modify(_.attempt)
            .setTo(StepState.Attempt(2))
            .modify(_.checkpoint.state)
            .setTo(StepState.Done)
        )
      )
      val limited = run.modify(_.row.specification.budgetTokens).setTo(Some(RunJobs.BudgetTokens(100000L)))
      val prices = value(Price.Spec.prices(Price.Spec("fixture=0/0")))
      val pricing = Spending(
        Budgets(
          Budgets.Usd.lift.carried(Price.Usd.none),
          Budgets.Usd.lift.carried(Price.Usd.none),
          Budgets.PerRun(Budgets.Usd.lift.carried(Price.Usd.none), Usage.Tokens.none),
          ReservingClient.Weight.lift.carried(Price.Usd.none),
          Usage.Tokens.none
        ),
        Vector.empty,
        Vector.empty,
        prices,
        PlanPool.Logins.plans
      )
      val settings = new ReservingClients.Settings:
        def spending: Either[Problems, Spending] = Right(pricing)
      val calls = AtomicInteger(0)
      val raw = new ModelClients:
        def client(model: ModelRef): Either[Problems, ModelClient] = Right(new ModelClient:
          def ref: ModelRef = model
          def features: Set[ModelClient.Feature] = Set.empty
          def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
            val _ = calls.incrementAndGet()
            Right(
              ModelTurn(
                Some(Message.Text("7")),
                Vector.empty,
                ModelTurn.Stop.EndTurn,
                Some(Usage.none),
                ModelTurn.ServedBy("served")
              )
            ))
        def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
        def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector.empty)
        def doctor(model: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
          Right(ModelClients.Doctor(model, Vector.empty, Vector.empty))
      val request = ModelTurn.Request(
        ToolLoop.System("SYSTEM"),
        Vector(Message.User(Message.Text("answer seven"))),
        Vector.empty,
        Answer.Shape(Answer.Schema("{}"), None),
        ToolLoop.MaxTokens(1),
        ToolLoop.Iteration(1),
        ToolLoop.Iteration(1)
      )
      val admissions = Admissions.of(Vector.empty, Vector.empty)
      val factory = RunBudgetClients(raw, admissions, settings, clock, journal)
      val first = value(factory.forRun(limited))
      assert(first.client(ref).flatMap(_.turn(request)).isLeft)
      val repeated = value(factory.forRun(limited))
      assert(repeated.client(ref).flatMap(_.turn(request)).isLeft)
      assertEquals(calls.get(), 0)
      assertEquals(
        admissions.standing(Spend.At.now(clock)).filter(_.cap.measure == Measure.Tokens).map(_.settled),
        Vector(Admissions.Units.tokens(Usage.Tokens(100000L)))
      )
      val raised = limited.modify(_.row.specification.budgetTokens).setTo(Some(RunJobs.BudgetTokens(200000L)))
      assert(value(factory.forRun(raised)).client(ref).flatMap(_.turn(request)).isRight)
      assertEquals(calls.get(), 1)
      val restarted = RunBudgetClients(raw, Admissions.of(Vector.empty, Vector.empty), settings, clock, journal)
      assert(value(restarted.forRun(limited)).client(ref).flatMap(_.turn(request)).isLeft)
      assertEquals(calls.get(), 1)
    }

  test("a failed attempt may be retried, a completed checkpoint may never be replaced"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val done = attempt(run, clock)
      val failed = done
        .modify(_.checkpoint.state)
        .setTo(StepState.Failed)
        .modify(_.error)
        .setTo(Some(StepAttempt.Error("validation's words")))
        .modify(_.errorEntries)
        .setTo(
          Some(
            RunJobs.Entries(
              """[{"case": "Unrecognised", "data": {"text": "validation's words"}, "text": "validation's words", "group": "Stored"}]"""
            )
          )
        )
      assertEquals(journal.record(lease, failed), Right(failed))
      val retried = done.modify(_.attempt).setTo(StepState.Attempt(2))
      assertEquals(journal.record(lease, retried), Right(retried))
      assert(journal.record(lease, done.modify(_.attempt).setTo(StepState.Attempt(3))).isLeft)
      assertEquals(journal.attempts(run.row.id), Right(Vector(failed, retried)))
    }

  test("every attempt column and nullable trace column retains its position"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val base = attempt(run, clock)
      clock.advance(1L)
      val usage = Usage(
        input = Usage.Tokens(101L),
        output = Usage.Tokens(17L),
        cacheRead = Usage.Tokens(23L),
        cacheWrite = Usage.Tokens(31L),
        reasoning = Usage.Tokens.none
      )
      val price = value(Price.Spec.prices(Price.Spec("fixture=2/3/5/7"))).values.head
      val record = base
        .modify(_.kind)
        .setTo(StepAttempt.Kind.Model)
        .modify(_.checkpoint.state)
        .setTo(StepState.Failed)
        .modify(_.model)
        .setTo(Some(ModelRef.Wire("configured")))
        .modify(_.actualModel)
        .setTo(Some(ModelRef.Wire("served")))
        .modify(_.usage)
        .setTo(usage)
        .modify(_.cost)
        .setTo(price.cost(usage))
        .modify(_.error)
        .setTo(Some(StepAttempt.Error("decode: $.answer")))
        .modify(_.errorEntries)
        .setTo(
          Some(
            RunJobs.Entries(
              """[{"case": "Unrecognised", "data": {"text": "decode: $.answer"}, "text": "decode: $.answer", "group": "Stored"}]"""
            )
          )
        )
        .modify(_.finished)
        .setTo(RunJobs.Stamp.now(clock))
        .modify(_.wouldWrite)
        .setTo(Some(Checkpoint.Output("{\"change\": true}")))
        .modify(_.firstCallTokens)
        .setTo(Some(Usage.Tokens(43L)))
        .modify(_.turns)
        .setTo(Some(StepAttempt.Turns(3)))
        .modify(_.promptHash)
        .setTo(Some(StepAttempt.PromptHash("d621c1a7169f2ca51bc8674da52e9572178a66a1dde88da24da78fe4951703f9")))
        .modify(_.trace)
        .setTo(
          Vector(
            StepAttempt.Message(
              StepAttempt.Message.Number(2),
              StepAttempt.Message.Role("tool"),
              content = None,
              tool = Some(ToolName("library_get")),
              input = Some(StepAttempt.Message.Text("{\"id\":\"Aé😀\"}")),
              result = Some(StepAttempt.Message.Text("found")),
              latency = Some(StepAttempt.Message.Latency(47))
            ),
            base.trace.head
          )
        )
      val ordered = StepAttempt.orderedTrace(record)
      assertEquals(journal.record(lease, record), Right(ordered))
      assertEquals(journal.attempts(run.row.id), Right(Vector(ordered)))
    }

  test("attempts and trace messages use the same total order on both twins"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val base = attempt(run, clock)
      val inserted = Vector(Checkpoint.Seq(3), Checkpoint.Seq.first, Checkpoint.Seq(2)).map { seq =>
        val record = base.modify(_.checkpoint.seq).setTo(seq)
        value(journal.record(lease, record))
      }
      assertEquals(journal.attempts(run.row.id), Right(StepAttempt.ordered(inserted)))
    }

  test("law: two concurrent publications of an attempt leave one complete trace"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val record = attempt(run, clock)
      val results = Scope.supervised {
        Vector.fill(2)(Scope.fork(journal.record(lease, record))).map(_.join())
      }
      assertEquals(results.count(_.isRight), 1)
      assertEquals(journal.attempts(run.row.id), Right(Vector(record)))
    }

  test("an expired holder's late result records neither an attempt nor a trace"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      clock.advance(31L)
      val _ = value(leases.takeOver(Lease.Name.agents, LeaseServiceContract.B, LeaseServiceContract.Ttl))
      assert(journal.record(lease, attempt(run, clock)).isLeft)
      assertEquals(journal.attempts(run.row.id), Right(Vector.empty))
    }

  test("pending steps and duplicate trace numbers publish nothing"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val record = attempt(run, clock)
      assert(journal.record(lease, record.modify(_.checkpoint.state).setTo(StepState.Pending)).isLeft)
      assert(journal.record(lease, record.modify(_.trace).using(messages => messages ++ messages)).isLeft)
      assertEquals(journal.attempts(run.row.id), Right(Vector.empty))
    }

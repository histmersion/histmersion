package com.histmersion
package server

import api.library.acquisition.Rechecked
import domain.automation.subjects.{Autopilot, SubjectService, SubjectState}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.library.acquisition.*
import plugin.api.UpstreamBudget
import util.database.SharedState
import util.jobs.{Job, JobsControllers}
import util.jobs.verified.Stage
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

final class RecheckManagementSuite extends FunSuite:

  private def clock: Clock = Clock.fixed(TestLibraryDefaults.clock.instant().plusNanos(789L), ZoneOffset.UTC)
  private def drain(state: SharedState[SubjectState], value: Autopilot.Draining): Unit =
    val current: SubjectState = state.get()
    state.set(current.modify(_.autopilot.draining).setTo(value))
  private def schedule: Recheck.Schedule = Recheck.Schedule(
    enabled = Autopilot.Enabled(literal = true),
    managers = Autopilot.Enabled(literal = true),
    every = Duration.ofMinutes(10),
    share = Recheck.Percent(20),
    ingestCap = Autopilot.Count(20),
    backlogShare = Autopilot.Share(0.0),
    ingestCeiling = Autopilot.Count(100)
  )

  private def seed(composition: LibraryComposition)(using Granted.LibraryWrite): Unit =
    Vector(Worklist.Text("Get 10.5555/zq.ref1"), Worklist.Text("Get 10.5555/zq.closed")).foreach(text =>
      val _ = composition.worklist
        .add(
          Worklist.Added(
            text,
            None,
            Worklist.Status.Open,
            None,
            None,
            None,
            None,
            Creator.Manual(Creator.Part.Unrecorded)
          )
        )
        .getOrElse(fail("item"))
    )

  private def runner(
      c: LibraryComposition,
      subjects: SubjectService,
      time: Clock,
      active: Live[Recheck.Schedule]
  ): Rechecking =
    Rechecking(
      c.sources,
      c.worklist,
      c.attempts,
      c.fetching,
      c.acquiring,
      c.jobs,
      time,
      c.verdictSettings,
      c.recheckSettings,
      active,
      subjects
    )

  test("a running recheck resumes from persisted detail and attempts after a drain and restart"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    val fixture = AcquireReplayFixture()
    val state = SharedState(SubjectState.empty)
    val subjects = SubjectService.InMemory(state)
    val calls = AtomicInteger(0)
    val delegate = fixture.fetching(UpstreamBudget.Lender.withheld)
    val fetching = new Fetching:
      def generation: Attempt.Generation = delegate.generation
      def fetch(wanted: Fetching.Wanted, path: Fetching.Path): Fetching.Fetched =
        assertEquals(path, Fetching.Path.LegalOnly)
        val answer = delegate.fetch(wanted, path)
        if calls.incrementAndGet() == 1 then drain(state, Autopilot.Draining(literal = true))
        answer
    val c = TestLibraryComposition
      .Boot(
        fixture.reference,
        Vector.empty,
        TestLibraryDefaults.owner,
        subjects = subjects,
        upstreams = fixture.http,
        fetching = fetching
      )
      .composition
    seed(c)
    val first = runner(c, subjects, clock, Live.fixed(schedule))
    val controllers = RecheckControllers(first, clock, JobsControllers.info)
    val started = controllers
      .run(
        Rechecked.Asked(None, Some(Rechecked.All(literal = true)), None, None, None),
        Creator.Unattributed(Creator.Surface.Rest)
      )
      .getOrElse(fail("start"))
    val job = started.job.getOrElse(fail("job"))
    assertEquals(first.drain(), Right(()))
    assertEquals(calls.get(), 1)
    val pending = c.jobs.pending(Job.Kind("acquire_recheck")).fold(_ => fail("pending"), identity)
    assertEquals(pending.size, 1)
    assert(pending.forall(j => Stage.same(one = j.stage, other = Stage.Running)))
    drain(state, Autopilot.Draining(literal = false))
    val restarted = runner(c, subjects, clock, Live.fixed(schedule))
    assertEquals(RecheckControllers(restarted, clock, JobsControllers.info).recover(), Right(Job.Count(1)))
    assertEquals(restarted.tick(), Right(()))
    assertEquals(calls.get(), 2)
    assertEquals(c.jobs.pending(Job.Kind("acquire_recheck")), Right(Vector.empty))
    val histories = c.attempts.of(Vector(Worklist.Id(1), Worklist.Id(2))).fold(_ => fail("histories"), identity)
    assertEquals(histories.values.toVector.map(_.size), Vector(1, 1))
    assertEquals(c.jobs.findWritten(Job.Written.lift.carried(job.id)).map(_.stage), Right(Stage.Done))
    assertEquals(
      c.jobs.findWritten(Job.Written.lift.carried(job.id)).map(_.progress),
      Right(Some(Job.Progress("2/2 items · 0 closed · 0 fetched · 2 no legal copy · 0 failed")))
    )

  test("a recheck job pauses between items, resumes over what it had not checked and refuses a stop once ended"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    val fixture = AcquireReplayFixture()
    val state = SharedState(SubjectState.empty)
    val subjects = SubjectService.InMemory(state)
    val calls = AtomicInteger(0)
    val pausing = AtomicReference[Runnable](() => ())
    val delegate = fixture.fetching(UpstreamBudget.Lender.withheld)
    val fetching = new Fetching:
      def generation: Attempt.Generation = delegate.generation
      def fetch(wanted: Fetching.Wanted, path: Fetching.Path): Fetching.Fetched =
        val answer = delegate.fetch(wanted, path)
        if calls.incrementAndGet() == 1 then pausing.get().run()
        answer
    val c = TestLibraryComposition
      .Boot(
        fixture.reference,
        Vector.empty,
        TestLibraryDefaults.owner,
        subjects = subjects,
        upstreams = fixture.http,
        fetching = fetching
      )
      .composition
    seed(c)
    val rechecking = runner(c, subjects, clock, Live.fixed(schedule))
    val control = rechecking.control
    assertEquals(control.definition, Rechecking.entry)
    val started = RecheckControllers(rechecking, clock, JobsControllers.info)
      .run(
        Rechecked.Asked(None, Some(Rechecked.All(literal = true)), None, None, None),
        Creator.Unattributed(Creator.Surface.Rest)
      )
      .getOrElse(fail("start"))
    val written = Job.Written.lift.carried(started.job.getOrElse(fail("job")).id)
    pausing.set { () =>
      val asked = c.jobs.findWritten(written).flatMap(job => control.control(job, Job.Control.Action.Pause))
      assert(asked.isRight, asked.toString)
    }
    assertEquals(rechecking.drain(), Right(()))
    assertEquals(calls.get(), 1)
    val paused = c.jobs.findWritten(written).getOrElse(fail("paused"))
    assertEquals(paused.stage, Stage.Paused)
    assertEquals(control.control(paused, Job.Control.Action.Resume).map(_.stage), Right(Stage.Running))
    assertEquals(rechecking.drain(), Right(()))
    assertEquals(calls.get(), 2)
    val ended = c.jobs.findWritten(written).getOrElse(fail("ended"))
    assertEquals(ended.stage, Stage.Done)
    val histories = c.attempts.of(Vector(Worklist.Id(1), Worklist.Id(2))).fold(_ => fail("histories"), identity)
    assertEquals(histories.values.toVector.map(_.size), Vector(1, 1))
    assertEquals(
      control.control(ended, Job.Control.Action.Pause).left.map(_.toVector),
      Left(Vector(Job.Control.Problem.Refused(ended.id, Job.Control.Action.Pause, Job.Control.Refusal.Ended)))
    )

  test("scheduled passes respect the live switch, drain, interval and shared daily share"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    val fixture = AcquireReplayFixture()
    val state = SharedState(SubjectState.empty.modify(_.autopilot.enabled).setTo(Autopilot.Enabled(literal = true)))
    val subjects = SubjectService.InMemory(state)
    val c = TestLibraryComposition
      .Boot(
        fixture.reference,
        Vector.empty,
        TestLibraryDefaults.owner,
        subjects = subjects,
        upstreams = fixture.http,
        fetching = fixture.fetching(UpstreamBudget.Lender.withheld)
      )
      .composition
    seed(c)
    val taskTime = AtomicReference(clock.instant())
    val changing = new Clock:
      def getZone: ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(taskTime.get(), zone)
      def instant(): Instant = taskTime.get()
    val active = AtomicReference(schedule.modify(_.share).setTo(Recheck.Percent(0)))
    val live = new Live[Recheck.Schedule]:
      def current: Recheck.Schedule = active.get()
    val rechecking = runner(c, subjects, changing, live)
    assertEquals(rechecking.tick(), Right(()))
    assertEquals(c.attempts.of(Vector(Worklist.Id(1), Worklist.Id(2))), Right(Map.empty))
    active.set(schedule)
    taskTime.set(taskTime.get().plus(Duration.ofMinutes(9)))
    assertEquals(rechecking.tick(), Right(()))
    assertEquals(c.attempts.of(Vector(Worklist.Id(1), Worklist.Id(2))), Right(Map.empty))
    drain(state, Autopilot.Draining(literal = true))
    taskTime.set(taskTime.get().plus(Duration.ofMinutes(1)))
    assertEquals(rechecking.tick(), Right(()))
    assertEquals(c.attempts.of(Vector(Worklist.Id(1), Worklist.Id(2))), Right(Map.empty))
    drain(state, Autopilot.Draining(literal = false))
    assertEquals(rechecking.tick(), Right(()))
    assertEquals(
      c.attempts.of(Vector(Worklist.Id(1), Worklist.Id(2))).map(_.values.toVector.map(_.size)),
      Right(Vector(1, 1))
    )

package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.rights.Licence
import domain.media.assets.{Asset, PictureTarget}
import domain.media.imports.{
  CollectionImport,
  ImportCheck,
  ImportTarget,
  LicencePolicy,
  MediaImporter,
  MediaJobRunner,
  MediaJobs,
  MediaRecord,
  MediaStore
}
import operations.registry.Answers
import plugin.api.{MediaEvent, WikidataId}
import util.database.Writes
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.runtime.Scope

import munit.{Assertions, FunSuite}

import java.util.concurrent.{CountDownLatch, LinkedBlockingQueue, TimeUnit}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

import scala.caps.SharedCapability

object MediaJobsContract extends Assertions:
  private def loaded[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  final private class Control(after: Option[Int], action: MediaJobs.Stop) extends MediaJobs.Control:
    private val requested = AtomicReference(Option.empty[MediaJobs.Stop])
    def stop: Option[MediaJobs.Stop] = requested.get()
    def progress(report: MediaJobs.Report): Either[Problems, Unit] =
      if after.exists(_ <= report.parts.size) then requested.set(Some(action))
      Right(())

  final private class Rig(
      world: MediaStoreContract.Fixture,
      assembled: Option[MediaJobRunner] = None,
      admission: Writes.Admission = Writes.open
  ) extends SharedCapability:
    private val asked = AtomicReference(Vector.empty[PictureTarget])
    private val armed = AtomicBoolean(false)
    private val fault = AtomicBoolean(false)
    private val entered = CountDownLatch(1)
    private val released = CountDownLatch(1)
    def blockNext(): Unit = armed.set(true)
    def faultNext(): Unit = fault.set(true)
    def awaiting: Boolean = entered.await(10, TimeUnit.SECONDS)
    def await(): Unit = assert(awaiting)
    def release(): Unit = released.countDown()
    def searched: Vector[PictureTarget] = asked.get()
    def checks: Vector[ImportCheck] = loaded(world.imports.checks(MediaStoreContract.provider))
    private val candidates = (1 to 300).toVector.map { n =>
      ImportTarget(
        PictureTarget.Event(PictureTarget.Id.lift.carried(MediaEvent.Id.of(f"event-$n%03d"))),
        Some(ImportCheck.Qid.lift.carried(WikidataId.of(s"Q$n"))),
        ImportTarget.Count(0),
        ImportTarget.Count(0),
        ImportTarget.Preference.Other,
        ImportTarget.Mapped.Yes,
        Set.empty
      )
    }
    private val context = CollectionImport.Context(Map.empty, Map.empty, Map.empty)
    private val collection = new CollectionImport.Collection:
      def search(targets: Vector[ImportTarget]): Either[Problems, CollectionImport.Found] =
        if fault.getAndSet(false) then throw IllegalStateException("synthetic media fault")
        if armed.getAndSet(false) then
          entered.countDown()
          if !released.await(10, TimeUnit.SECONDS) then throw AssertionError("the import fixture was not released")
        val _ = asked.updateAndGet(_ ++ targets.map(_.target))
        Right(
          CollectionImport.Found(
            Vector.empty,
            targets.map(target => MediaStore.Check(target.target, target.qid)),
            Vector.empty
          )
        )
      def complete(records: Vector[MediaRecord]): Either[Problems, CollectionImport.Completed] =
        Right(CollectionImport.Completed(Map.empty, Vector.empty))
      def download(record: MediaRecord): Either[Problems, CollectionImport.Downloaded] =
        Right(CollectionImport.Downloaded(MediaStoreContract.picture.figure, None))
    private val importer =
      MediaImporter(MediaImporter.Rule.Own, LicencePolicy.of(Licence.AllowList("cc0")), MediaImporter.Limit(3), None)
    private val importing =
      CollectionImport(
        importer,
        collection,
        world.store,
        provider = MediaStoreContract.provider,
        checkProvider = MediaStoreContract.provider
      )
    private val collections = new MediaJobs.Collections:
      def part(
          provider: Asset.Provider,
          targets: Vector[ImportTarget],
          context: CollectionImport.Context,
          dryRun: CollectionImport.DryRun,
          refresh: ImportTarget.Refresh,
          creator: Creator
      )(using Granted.MediaWrite): Either[Problems, CollectionImport.Report] =
        importing.run(targets, context, dryRun, refresh, creator)
    private val targets = new MediaJobs.Targets:
      def snapshot(query: ImportTarget.Query): Either[Problems, MediaJobs.Snapshot] = Right(
        MediaJobs.Snapshot(candidates, context)
      )
    val jobs: MediaJobs^ = MediaJobs(world.imports, collections, targets)
    val service = world.jobs
    private val presentation = new MediaJobRunner.Presentation:
      def detail(request: MediaJobs.Request, report: Option[MediaJobs.Report]): Job.Detail =
        Job.Detail("{\"media\":\"fixture\"}")
      def progress(report: MediaJobs.Report): Job.Progress = Job.Progress("completed media import parts")
      def failure: Job.Progress = Job.Progress("media import failed")
    private val answers = new Answers:
      def wire(problem: KernelProblem): api.kernel.problem.Problem =
        api.kernel.problem.Problem(
          api.kernel.problem.Problem.Group("media"),
          api.kernel.problem.Problem.Case("fixture"),
          api.kernel.problem.Problem.Text("fixture problem")
        )
    val runner: MediaJobRunner^ = assembled match
      case Some(runner) => runner
      case None         => MediaJobRunner(service, presentation, answers, admission)
    def start(): Either[Problems, Job] =
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      runner.start(request, jobs)
    def drain(): Either[Problems, Unit] =
      runner.drain()
    def next(): Either[Problems, Unit] =
      runner.next()
    def direct(): Either[Problems, MediaJobs.Outcome] =
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      runner.exclusive(jobs.run(request, Control(None, MediaJobs.Stop.Pause)))
    def request: MediaJobs.Request = MediaJobs.Request(
      ImportTarget.Query(
        MediaStoreContract.provider,
        ImportTarget.Selection.Events,
        None,
        ImportTarget.Limit(300),
        ImportTarget.Refresh.Reuse,
        None
      ),
      MediaJobs.Batch(40),
      CollectionImport.DryRun.Apply,
      creator = Creator.unrecorded,
      requester = Creator.unrecorded
    )

  enum Held extends KernelProblem derives CanEqual:
    case Maintenance
    def outcome: Outcome = Outcome.Unavailable

  final private class Gate(open: Boolean) extends Writes.Admission:
    private val held = AtomicReference(Vector.empty[String])
    def leases: Vector[String] = held.get()
    def lease(): Either[Problems, Writes.Lease] =
      if !open then Left(NonEmptyVector.one(Held.Maintenance))
      else
        Right(new Writes.Lease:
          def apply[A](work: => A): Either[Problems, A] =
            val _ = held.updateAndGet(_ :+ "entered")
            val done = work
            val _ = held.updateAndGet(_ :+ "left")
            Right(done))

  final private class Workers(world: MediaStoreContract.Fixture) extends SharedCapability:
    val original = Rig(world)
    val retained = Rig(world)

  final private class Production(world: MediaStoreContract.Fixture) extends SharedCapability:
    private val completedJobs = LinkedBlockingQueue[Job]()
    private val jobs = new JobService:
      export world.jobs.{
        completed,
        counts,
        create,
        detail,
        find,
        finished,
        interrupted,
        kinds,
        output,
        page,
        pending,
        progress,
        stop,
        transition
      }
      def failed(id: Id[Job], summary: Job.Progress, problems: NonEmptyVector[Job.Entry]): Either[Problems, Job] =
        world.jobs.failed(id, summary, problems).map { job =>
          val _ = completedJobs.add(job)
          job
        }
      def done(id: Id[Job], summary: Job.Progress): Either[Problems, Job] =
        world.jobs.done(id, summary).map { job =>
          val _ = completedJobs.add(job)
          job
        }
    val composition = TestComposition(
      LibraryOracleServer.bundled,
      Vector.empty,
      TestComposition.owner,
      jobService = Some(jobs)
    ).composition
    val rig = Rig(world, Some(composition.mediaRunner))
    def completed: Option[Job] = Option(completedJobs.poll(10L, TimeUnit.SECONDS))

abstract class MediaJobsContract extends FunSuite:
  import MediaJobsContract.*

  protected def fixture[A](use: MediaStoreContract.Fixture => A): A

  private def admitted[A](use: (Rig^, Granted.MediaWrite^) => A): A =
    fixture { world =>
      use(Rig(world), Granted.MediaWrite(Principal.Local))
    }

  test("production startup registers, recovers and executes retained media work in its scope"):
    fixture { world =>
      val production = Production(world)
      val old = loaded(world.jobs.create(MediaJobRunner.imports.kind, Creator.unrecorded, None))
      val (registered, recovered, started, completed) = Scope.supervisedWith(production) {
        loaded(production.composition.startWorkers())
        val registered = production.composition.jobKinds.entries.count(_.kind == MediaJobRunner.imports.kind)
        val recovered = loaded(production.rig.service.find(old.id))
        val started = loaded(production.rig.start())
        (registered, recovered, started, production.completed)
      }
      assertEquals(registered, 1)
      assertEquals(recovered.stage, Stage.Failed)
      assertEquals(completed.map(_.id), Some(started.id))
      assertEquals(completed.map(_.stage), Some(Stage.Done))
      assertEquals(production.rig.checks.size, 300)
      assertEquals(production.rig.searched.distinct.size, 300)
    }

  test("the worker imports under a write lease, and maintenance refusing it fails the job without imports"):
    fixture { world =>
      val open = Gate(open = true)
      val leased = Rig(world, admission = open)
      val done = loaded(leased.start())
      loaded(leased.drain())
      assertEquals(loaded(leased.service.find(done.id)).stage, Stage.Done)
      assertEquals(open.leases, Vector("entered", "left"))
      assertEquals(leased.checks.size, 300)
      val closed = Gate(open = false)
      val refused = Rig(world, admission = closed)
      val held = loaded(refused.start())
      loaded(refused.drain())
      assertEquals(loaded(refused.service.find(held.id)).stage, Stage.Failed)
      assertEquals(closed.leases, Vector.empty)
      assertEquals(refused.searched, Vector.empty)
    }

  test("a waiting worker consumes an admitted import without polling or draining the queue"):
    admitted { (rig, _) =>
      val (started, completed) = Scope.supervisedWith(rig) {
        val running = Scope.fork(rig.next())
        val started = loaded(rig.start())
        loaded(running.join())
        (started, loaded(rig.service.find(started.id)))
      }
      assertEquals(completed.id, started.id)
      assertEquals(completed.stage, Stage.Done)
      assertEquals(rig.checks.size, 300)
      assertEquals(rig.searched.distinct.size, 300)
      assertEquals(rig.searched.size, 300)
    }

  test("the production worker records a provider fault and continues with the next admitted job"):
    fixture { world =>
      val production = Production(world)
      val (first, failed, second, completed) = Scope.supervisedWith(production) {
        loaded(production.composition.startWorkers())
        production.rig.faultNext()
        val first = loaded(production.rig.start())
        val failed = production.completed
        val second = loaded(production.rig.start())
        (first, failed, second, production.completed)
      }
      assertEquals(failed.map(_.id), Some(first.id))
      assertEquals(failed.map(_.stage), Some(Stage.Failed))
      assertEquals(completed.map(_.id), Some(second.id))
      assertEquals(completed.map(_.stage), Some(Stage.Done))
      assertEquals(production.rig.checks.size, 300)
      assertEquals(production.rig.searched.distinct.size, 300)
    }

  test("a queued import and its resumed cursor use the worker retained at admission"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val workers = Workers(world)
      val started = loaded(workers.original.runner.start(workers.retained.request, workers.retained.jobs))
      workers.retained.blockNext()
      Scope.supervisedWith(workers) {
        val running = Scope.fork(workers.original.next())
        try
          workers.retained.await()
          val _ = loaded(workers.original.runner.control.control(started, Job.Control.Action.Pause))
        finally workers.retained.release()
        loaded(running.join())
      }
      val original = workers.original
      val retained = workers.retained
      val paused = loaded(original.service.find(started.id))
      assertEquals(paused.stage, Stage.Paused)
      assertEquals(retained.searched.size, 40)
      val _ = loaded(original.runner.control.control(paused, Job.Control.Action.Resume))
      loaded(original.next())
      assertEquals(original.searched, Vector.empty)
      assertEquals(retained.searched.size, 300)
      assertEquals(loaded(original.service.find(started.id)).stage, Stage.Done)
    }

  test("a 300-event import commits eight parts and checkpoints every answered event"):
    admitted { (rig, grant) =>
      given Granted.MediaWrite = grant
      loaded(rig.jobs.run(rig.request, Control(None, MediaJobs.Stop.Pause))) match
        case MediaJobs.Outcome.Finished(report)                           => assertEquals(report.parts.size, 8)
        case MediaJobs.Outcome.Paused(_) | MediaJobs.Outcome.Cancelled(_) => fail("unexpected stop")
      assertEquals(rig.checks.size, 300)
      assertEquals(rig.searched.distinct.size, 300)
      assertEquals(rig.searched.size, 300)
    }

  test("covers share admission and queued cancellation with imports, and resume their retained work once"):
    admitted { (rig, grant) =>
      given Granted.MediaWrite = grant
      val passes = AtomicReference(0)
      val work = new MediaJobRunner.Work:
        def detail: Job.Detail = Job.Detail("{\"media\":\"covers fixture\"}")
        def failure: Job.Progress = Job.Progress("covers fixture failed")
        def execute(control: MediaJobRunner.Steering)(using
            Granted.MediaWrite
        ): Either[Problems, MediaJobRunner.Result] =
          val n = passes.updateAndGet(_ + 1)
          val progress = Job.Progress("covers fixture progress")
          control.progress(progress).map { _ =>
            if n == 1 then MediaJobRunner.Result.Paused(detail, progress)
            else MediaJobRunner.Result.Finished(detail, progress)
          }
      val cancelled = loaded(rig.runner.startCovers(Creator.unrecorded, work))
      assertEquals(cancelled.kind, MediaJobRunner.covers.kind)
      assert(rig.start().isLeft)
      val _ = loaded(rig.runner.coverControl.control(cancelled, Job.Control.Action.Cancel))
      loaded(rig.drain())
      assertEquals(passes.get(), 0)
      val started = loaded(rig.runner.startCovers(Creator.unrecorded, work))
      loaded(rig.drain())
      val paused = loaded(rig.service.find(started.id))
      assertEquals(paused.stage, Stage.Paused)
      assert(paused.progress.nonEmpty)
      val importJob = loaded(rig.start())
      assert(rig.runner.coverControl.control(paused, Job.Control.Action.Resume).isLeft)
      val _ = loaded(rig.runner.control.control(importJob, Job.Control.Action.Cancel))
      val _ = loaded(rig.runner.coverControl.control(paused, Job.Control.Action.Resume))
      loaded(rig.drain())
      assertEquals(loaded(rig.service.find(started.id)).stage, Stage.Done)
      assertEquals(passes.get(), 2)
      assertEquals(rig.checks.size, 0)
    }

  test("pause takes effect after a complete part and resume retains the exact remaining targets"):
    admitted { (rig, grant) =>
      given Granted.MediaWrite = grant
      loaded(rig.jobs.run(rig.request, Control(Some(2), MediaJobs.Stop.Pause))) match
        case MediaJobs.Outcome.Paused(cursor) =>
          assertEquals(cursor.remaining.size, 220)
          assertEquals(cursor.parts.size, 2)
          assertEquals(rig.checks.size, 80)
          loaded(rig.jobs.resume(cursor, Control(None, MediaJobs.Stop.Pause))) match
            case MediaJobs.Outcome.Finished(report)                           => assertEquals(report.parts.size, 8)
            case MediaJobs.Outcome.Paused(_) | MediaJobs.Outcome.Cancelled(_) => fail("unexpected resumed stop")
        case MediaJobs.Outcome.Finished(_) | MediaJobs.Outcome.Cancelled(_) => fail("expected pause")
      assertEquals(rig.checks.size, 300)
      assertEquals(rig.searched.size, 300)
      assertEquals(rig.searched.distinct.size, 300)
    }

  test("the job runner admits one media run and queued cancellation performs no import work"):
    admitted { (rig, _) =>
      val started = loaded(rig.start())
      assertEquals(started.stage, Stage.Queued)
      assert(rig.start().isLeft)
      assertEquals(loaded(rig.service.pending(MediaJobRunner.imports.kind)).size, 1)
      val cancelled = loaded(rig.runner.control.control(started, Job.Control.Action.Cancel))
      assertEquals(cancelled.stage, Stage.Cancelled)
      loaded(rig.drain())
      assertEquals(rig.searched, Vector.empty)
      assertEquals(rig.checks, Vector.empty)
    }

  test("a synchronous import refuses competing jobs without holding the admission lock during work"):
    admitted { (rig, _) =>
      rig.blockNext()
      val (competing, direct, outcome) = Scope.supervisedWith(rig) {
        val running = Scope.fork(rig.direct())
        val refused = try
          rig.await()
          (rig.start(), rig.direct())
        finally rig.release()
        (refused._1, refused._2, loaded(running.join()))
      }
      assertEquals(competing.left.map(_.toVector), Left(Vector(MediaJobRunner.Problem.Busy)))
      assertEquals(direct.left.map(_.toVector), Left(Vector(MediaJobRunner.Problem.Busy)))
      outcome match
        case MediaJobs.Outcome.Finished(report)                           => assertEquals(report.parts.size, 8)
        case MediaJobs.Outcome.Paused(_) | MediaJobs.Outcome.Cancelled(_) => fail("the synchronous run stopped")
      assertEquals(rig.checks.size, 300)
      assert(rig.start().isRight)
    }

  test("the job runner pauses after the current part, preserves progress and resumes once"):
    admitted { (rig, _) =>
      val started = loaded(rig.start())
      rig.blockNext()
      Scope.supervisedWith(rig) {
        val running = Scope.fork(rig.drain())
        try
          rig.await()
          val _ = loaded(rig.runner.control.control(started, Job.Control.Action.Pause))
        finally rig.release()
        loaded(running.join())
      }
      val paused = loaded(rig.service.find(started.id))
      assertEquals(paused.stage, Stage.Paused)
      assert(paused.progress.nonEmpty)
      assertEquals(rig.checks.size, 40)
      val queued = loaded(rig.start())
      assertEquals(
        rig.runner.control.control(paused, Job.Control.Action.Resume).left.map(_.toVector),
        Left(Vector(Job.Control.Problem.Refused(paused.id, Job.Control.Action.Resume, Job.Control.Refusal.Busy)))
      )
      assertEquals(loaded(rig.service.find(paused.id)).stage, Stage.Paused)
      val _ = loaded(rig.runner.control.control(queued, Job.Control.Action.Cancel))
      val covers = loaded(rig.service.create(Job.Kind("media-covers"), Creator.unrecorded, None))
      assert(rig.runner.control.control(paused, Job.Control.Action.Resume).isLeft)
      val _ = loaded(rig.service.stop(covers.id, expected = Stage.Queued, stop = Job.Stop.Cancel))
      val resumed = loaded(rig.runner.control.control(paused, Job.Control.Action.Resume))
      assertEquals(resumed.stage, Stage.Running)
      assert(rig.runner.control.control(resumed, Job.Control.Action.Resume).isLeft)
      loaded(rig.drain())
      assertEquals(loaded(rig.service.find(started.id)).stage, Stage.Done)
      assertEquals(rig.checks.size, 300)
      assertEquals(rig.searched.size, 300)
    }

  test("running cancellation retains its part and a later job imports only remaining events"):
    admitted { (rig, _) =>
      val started = loaded(rig.start())
      rig.blockNext()
      Scope.supervisedWith(rig) {
        val running = Scope.fork(rig.drain())
        try
          rig.await()
          val _ = loaded(rig.runner.control.control(started, Job.Control.Action.Cancel))
        finally rig.release()
        loaded(running.join())
      }
      assertEquals(loaded(rig.service.find(started.id)).stage, Stage.Cancelled)
      assertEquals(rig.checks.size, 40)
      val restarted = loaded(rig.start())
      loaded(rig.drain())
      assertEquals(loaded(rig.service.find(restarted.id)).stage, Stage.Done)
      assertEquals(rig.checks.size, 300)
      assertEquals(rig.searched.size, 300)
    }

  test("a persisted pause from another runner cannot resume and a covers job blocks import admission"):
    admitted { (rig, _) =>
      val job = loaded(rig.service.create(MediaJobRunner.imports.kind, Creator.unrecorded, None))
      val _ = loaded(rig.service.transition(job.id, expected = Stage.Queued, to = Stage.Running))
      val paused = loaded(rig.service.stop(job.id, expected = Stage.Running, stop = Job.Stop.Pause))
      assert(rig.runner.control.control(paused, Job.Control.Action.Resume).isLeft)
      val _ = loaded(rig.runner.control.control(paused, Job.Control.Action.Cancel))
      val _ = loaded(rig.service.create(Job.Kind("media-covers"), Creator.unrecorded, None))
      assert(rig.start().isLeft)
    }

  test("cancellation retains completed parts and a new run skips their checkpoints"):
    admitted { (rig, grant) =>
      given Granted.MediaWrite = grant
      loaded(rig.jobs.run(rig.request, Control(Some(1), MediaJobs.Stop.Cancel))) match
        case MediaJobs.Outcome.Cancelled(report)                         => assertEquals(report.parts.size, 1)
        case MediaJobs.Outcome.Finished(_) | MediaJobs.Outcome.Paused(_) => fail("expected cancellation")
      assertEquals(rig.checks.size, 40)
      loaded(rig.jobs.run(rig.request, Control(None, MediaJobs.Stop.Pause))) match
        case MediaJobs.Outcome.Finished(report)                           => assertEquals(report.parts.size, 7)
        case MediaJobs.Outcome.Paused(_) | MediaJobs.Outcome.Cancelled(_) => fail("unexpected restart stop")
      assertEquals(rig.checks.size, 300)
      assertEquals(rig.searched.size, 300)
      assertEquals(rig.searched.distinct.size, 300)
    }

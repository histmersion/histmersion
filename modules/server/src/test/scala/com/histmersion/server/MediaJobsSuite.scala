package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem as KernelProblem, Problems}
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
import util.database.SharedState
import util.identity.Ids
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.runtime.Scope

import munit.FunSuite

import java.util.Random
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

import scala.caps.SharedCapability

final class MediaJobsSuite extends FunSuite:
  private def admitted[A](use: (Rig^, Granted.MediaWrite^) => A): A =
    InMemoryMediaStoreSuite.fixture { world =>
      use(Rig(world), Granted.MediaWrite(Principal.Local))
    }

  private def loaded[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  final private class Control(after: Option[Int], action: MediaJobs.Stop) extends MediaJobs.Control:
    private val requested = AtomicReference(Option.empty[MediaJobs.Stop])
    def stop: Option[MediaJobs.Stop] = requested.get()
    def progress(report: MediaJobs.Report): Either[Problems, Unit] =
      if after.exists(_ <= report.parts.size) then requested.set(Some(action))
      Right(())

  final private class Rig(world: MediaStoreContract.Fixture) extends SharedCapability:
    private val asked = AtomicReference(Vector.empty[PictureTarget])
    private val armed = AtomicBoolean(false)
    private val entered = CountDownLatch(1)
    private val released = CountDownLatch(1)
    def blockNext(): Unit = armed.set(true)
    def awaiting: Boolean = entered.await(10, TimeUnit.SECONDS)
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
    val service: JobService = JobService.InMemory(
      SharedState(Map.empty[Id[Job], Job]),
      TestComposition.clock,
      Ids(TestComposition.clock, Random(41))
    )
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
    val runner: MediaJobRunner^ = MediaJobRunner(service, jobs, presentation, answers)
    def drain(): Either[Problems, Unit] =
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      runner.drain()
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

  final private class Workers(world: MediaStoreContract.Fixture) extends SharedCapability:
    val original = Rig(world)
    val retained = Rig(world)

  test("a queued import and its resumed cursor use the worker retained at admission"):
    InMemoryMediaStoreSuite.fixture { world =>
      val workers = Workers(world)
      val started = loaded(workers.original.runner.start(workers.retained.request, workers.retained.jobs))
      workers.retained.blockNext()
      Scope.supervisedWith(workers) {
        val running = Scope.fork(workers.original.drain())
        try
          assert(workers.retained.awaiting)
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
      loaded(original.drain())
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
      val started = loaded(rig.runner.start(rig.request))
      assertEquals(started.stage, Stage.Queued)
      assert(rig.runner.start(rig.request).isLeft)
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
      Scope.supervisedWith(rig) {
        val running = Scope.fork(rig.direct())
        try
          assert(rig.awaiting)
          assertEquals(rig.runner.start(rig.request).left.map(_.toVector), Left(Vector(MediaJobRunner.Problem.Busy)))
          assertEquals(rig.direct().left.map(_.toVector), Left(Vector(MediaJobRunner.Problem.Busy)))
        finally rig.release()
        loaded(running.join()) match
          case MediaJobs.Outcome.Finished(report)                           => assertEquals(report.parts.size, 8)
          case MediaJobs.Outcome.Paused(_) | MediaJobs.Outcome.Cancelled(_) => fail("the synchronous run stopped")
      }
      assertEquals(rig.checks.size, 300)
      assert(rig.runner.start(rig.request).isRight)
    }

  test("the job runner pauses after the current part, preserves progress and resumes once"):
    admitted { (rig, _) =>
      val started = loaded(rig.runner.start(rig.request))
      rig.blockNext()
      Scope.supervisedWith(rig) {
        val running = Scope.fork(rig.drain())
        try
          assert(rig.awaiting)
          val _ = loaded(rig.runner.control.control(started, Job.Control.Action.Pause))
        finally rig.release()
        loaded(running.join())
      }
      val paused = loaded(rig.service.find(started.id))
      assertEquals(paused.stage, Stage.Paused)
      assert(paused.progress.nonEmpty)
      assertEquals(rig.checks.size, 40)
      val queued = loaded(rig.runner.start(rig.request))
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
      val started = loaded(rig.runner.start(rig.request))
      rig.blockNext()
      Scope.supervisedWith(rig) {
        val running = Scope.fork(rig.drain())
        try
          assert(rig.awaiting)
          val _ = loaded(rig.runner.control.control(started, Job.Control.Action.Cancel))
        finally rig.release()
        loaded(running.join())
      }
      assertEquals(loaded(rig.service.find(started.id)).stage, Stage.Cancelled)
      assertEquals(rig.checks.size, 40)
      val restarted = loaded(rig.runner.start(rig.request))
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
      assert(rig.runner.start(rig.request).isLeft)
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

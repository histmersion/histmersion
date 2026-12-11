package com.histmersion.server

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.{Fault, Problems}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.ingest.{Converter, Ingest, Originals, Upload}
import com.histmersion.domain.library.sources.Body
import com.histmersion.kernel.Newtype
import com.histmersion.util.jobs.{Job, JobService}
import com.histmersion.util.basemap.Basemap
import com.histmersion.util.database.DatabaseProblem
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.runtime.Scope
import com.histmersion.util.ocr.ConverterSupervisor
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import munit.FunSuite
import scala.collection.immutable.ArraySeq

final class WorkerStartupSuite extends FunSuite:
  test("a recovery failure returns its problems before starting the converter or workers"):
    val delegate = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition.jobs
    val problems: Problems =
      NonEmptyVector.one(DatabaseProblem.Disconnected(Fault(Fault.Failure("recovery connection"), None)))
    val jobs = new JobService:
      export delegate.{counts, create, detail, done, failed, find, progress, stop, transition}
      def interrupted(kind: Job.Kind): Either[Problems, Job.Count] =
        if kind == Basemap.jobKind.kind then Left(problems) else delegate.interrupted(kind)
    val starts = AtomicInteger(0)
    val supervisor = new ConverterSupervisor:
      def start()(using Scope): Unit =
        val _ = starts.incrementAndGet()
    val composition = TestComposition(
      LibraryOracleServer.bundled,
      Vector.empty,
      TestComposition.owner,
      jobService = Some(jobs)
    ).supervising(supervisor)
    Scope.supervisedWith(composition) {
      val started = composition.startWorkers()
      assertEquals(started, Left(problems))
      assertEquals(starts.get(), 0)
    }

  test("production startup reconciles old basemap work and retains paused and final jobs"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    val creator = Creator.Manual(Creator.Part.Unrecorded)
    def fresh(): Job = composition.jobs
      .create(Basemap.jobKind.kind, creator, detail = None)
      .getOrElse(fail("no basemap job"))
    def started(): Job = composition.jobs
      .transition(fresh().id, expected = Stage.Queued, to = Stage.Running)
      .getOrElse(fail("no running basemap job"))
    val queued = fresh()
    val running = started()
    val paused = composition.jobs
      .stop(started().id, expected = Stage.Running, Job.Stop.Pause)
      .getOrElse(fail("no paused basemap job"))
    val done = composition.jobs
      .done(started().id, Job.Progress("finished"))
      .getOrElse(fail("no completed basemap job"))
    val cancelled = composition.jobs
      .stop(fresh().id, expected = Stage.Queued, Job.Stop.Cancel)
      .getOrElse(fail("no cancelled basemap job"))
    Scope.supervisedWith(composition) {
      val started = composition.startWorkers()
      assertEquals(started, Right(()))
      Vector(queued, running).foreach { job =>
        val recovered = composition.jobs.find(job.id).getOrElse(fail("no recovered basemap job"))
        assertEquals(recovered.stage, Stage.Failed)
        assertEquals(recovered.problems, Some(NonEmptyVector.one(Job.Entry.interrupted)))
      }
      Vector(paused, done, cancelled).foreach(job => assertEquals(composition.jobs.find(job.id), Right(job)))
    }

  test("production startup starts the configured converter supervisor in the server scope"):
    val starts = AtomicInteger(0)
    val supervisor = new ConverterSupervisor:
      def start()(using Scope): Unit =
        val _ = starts.incrementAndGet()
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner)
      .supervising(supervisor)
    Scope.supervisedWith(composition) {
      val started = composition.startWorkers()
      assertEquals(started, Right(()))
      assertEquals(starts.get(), 1)
    }

  private object Bytes extends Newtype[ArraySeq[Byte], Pure]:
    def upload: Upload.Bytes =
      val bytes: T = carry(ArraySeq.unsafeWrapArray("fixture".getBytes("UTF-8")))
      Upload.Bytes.lift.carried(bytes)

  private def finished(jobs: JobService, id: Id[Job]): Job =
    var job = jobs.find(id).getOrElse(fail("no job"))
    var polls = 0
    while !Stage.isTerminal(job.stage) && polls < 200 do
      Scope.sleep(Duration.ofMillis(10L))
      polls += 1
      job = jobs.find(id).getOrElse(fail("no polled job"))
    job

  test("production startup recovers old jobs, runs queued OCR and survives a converter fault"):
    val calls = AtomicInteger(0)
    val converter = new Converter:
      def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
        if calls.incrementAndGet() == 1 then throw IllegalStateException("synthetic converter fault")
        else Right(Converter.Document(Body.Text("Converted reading."), Converter.Pages(1), Converter.Images(0)))
    val composition =
      TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).converting(converter)
    val creator = Creator.Manual(Creator.Part.Unrecorded)
    val old = composition.jobs.create(Job.Kind("ingest"), creator, detail = None).getOrElse(fail("no old ingest"))
    val reocr = composition.jobs.create(Job.Kind("reocr"), creator, detail = None).getOrElse(fail("no old reocr"))
    val _ = composition.jobs.transition(reocr.id, expected = Stage.Queued, to = Stage.Running)
    Scope.supervisedWith(composition) {
      val started = composition.startWorkers()
      assertEquals(started, Right(()))
      Vector(old, reocr).foreach { job =>
        val recovered = composition.jobs.find(job.id).getOrElse(fail("no recovery"))
        assert(Stage.same(one = recovered.stage, other = Stage.Failed))
        assertEquals(recovered.problems, Some(NonEmptyVector.one(Job.Entry.interrupted)))
      }
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      def submit(key: Citekey): Job = composition.ingestQueue
        .enqueue(Ingest(key, Ingest.Force.Replace, None), Upload(Upload.Name("fixture.pdf"), Bytes.upload), creator)
        .getOrElse(fail("no submitted job"))
      val failed = finished(composition.jobs, submit(Citekey("zqa_fault")).id)
      assert(Stage.same(one = failed.stage, other = Stage.Failed))
      assertEquals(failed.problems.map(_.toVector.map(_.group)), Some(Vector(Job.Entry.Group("Fault"))))
      assert(failed.problems.exists(_.head.text.toString.contains("synthetic converter fault")))
      val done = finished(composition.jobs, submit(Citekey("zqa_completed")).id)
      assert(Stage.same(one = done.stage, other = Stage.Done))
      assertEquals(composition.sources.scan(Citekey("zqa_completed")), Right(Some(Body.Text("Converted reading."))))
    }

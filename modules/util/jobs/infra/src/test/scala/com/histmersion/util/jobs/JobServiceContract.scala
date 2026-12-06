package com.histmersion.util.jobs

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.{Id, IdSource}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.identity.Ids
import com.histmersion.util.jobs.verified.Stage
import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random
import munit.FunSuite

abstract class JobServiceContract extends FunSuite:
  protected def withService[A](clock: Clock, ids: IdSource)(use: JobService => A): A

  private val stages =
    Vector[Stage](Stage.Queued, Stage.Running, Stage.Paused, Stage.Done, Stage.Failed, Stage.Cancelled)

  private val ocr = Job.Kind("reocr")

  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-04T10:15:30.123456789Z"), ZoneOffset.UTC)

  private def service[A](use: JobService => A): A =
    withService(clock = clock, ids = Ids(clock, Random(17)))(use)

  private def refusals[A](result: Either[Problems, A]): Vector[Job.Problem] =
    result.left.toOption.map(_.toVector).getOrElse(Vector.empty).collect { case problem: Job.Problem => problem }

  private val scheduler = Creator.Automated(
    plugin = Creator.Part.Known(Creator.Plugin("engine")),
    workflow = Creator.Part.Known(Creator.Workflow("scheduler")),
    agent = Creator.Part.Known(Creator.Agent.Code),
    surface = Creator.Part.Known(Creator.Surface.Internal)
  )

  private val creators = Vector[Creator](
    scheduler,
    Creator.Manual(Creator.Part.Known(Creator.Surface.Cli)),
    Creator.Manual(Creator.Part.Unrecorded),
    Creator.Automated(
      plugin = Creator.Part.Unrecorded,
      workflow = Creator.Part.Known(Creator.Workflow("enrich-source")),
      agent = Creator.Part.Known(
        Creator.Agent.Model(
          definition = Creator.Definition("enricher"),
          provider = Creator.Provider("anthropic"),
          model = Creator.LanguageModel("claude-opus-5-5")
        )
      ),
      surface = Creator.Part.Unrecorded
    ),
    Creator.Automated(
      plugin = Creator.Part.Unrecorded,
      workflow = Creator.Part.Unrecorded,
      agent = Creator.Part.Known(Creator.Agent.RunModels(None)),
      surface = Creator.Part.Known(Creator.Surface.Mcp)
    ),
    Creator.Unattributed(Creator.Surface.Rest),
    Creator.unrecorded,
    Creator.Unknown(Some(Creator.Job("412")))
  )

  private def created(jobs: JobService): Job =
    jobs.create(kind = ocr, creator = scheduler).getOrElse(fail("a job could not be created"))

  private def walked(jobs: JobService, to: Stage): Job =
    val job = created(jobs)
    val path = to match
      case Stage.Queued    => Vector(Stage.Queued)
      case Stage.Running   => Vector(Stage.Queued, Stage.Running)
      case Stage.Paused    => Vector(Stage.Queued, Stage.Running, Stage.Paused)
      case Stage.Done      => Vector(Stage.Queued, Stage.Running, Stage.Done)
      case Stage.Failed    => Vector(Stage.Queued, Stage.Failed)
      case Stage.Cancelled => Vector(Stage.Queued, Stage.Cancelled)
    path
      .zip(path.drop(1))
      .map((from, next) => jobs.transition(job = job.id, expected = from, to = next))
      .lastOption
      .getOrElse(Right(job))
      .getOrElse(fail("a path the lifecycle table allows was refused"))

  test("a created job is queued, stamped to the microsecond, and read back as created"):
    service { jobs =>
      val job = created(jobs)
      val at = Job.Time.of(clock)
      assertEquals(job, Job.queued(id = job.id, kind = ocr, creator = scheduler, at = at))
      assertEquals(at, Job.Time.of(Clock.fixed(Instant.parse("2026-12-04T10:15:30.123456Z"), ZoneOffset.UTC)))
      assertEquals(jobs.find(job.id), Right(job))
    }

  test("an ingest's context survives reads, progress and transitions"):
    service { jobs =>
      val context = Job.Context(
        citekey = Some(Job.Context.Citekey("zqa_upload")),
        sha256 = Some(Job.Context.Sha256("ba3491d4b4046fe30b2af74c6b29e8ba62e88d22f6a8304104ec4c0ab53ffd87")),
        acquireItem = Some(Job.Context.AcquireItem(2))
      )
      val job = jobs.create(kind = Job.Kind("ingest"), creator = scheduler, context = context).getOrElse(fail("no job"))
      assertEquals(jobs.find(job.id).map(_.context), Right(context))
      assertEquals(jobs.transition(job.id, expected = Stage.Queued, to = Stage.Running).map(_.context), Right(context))
      assertEquals(jobs.progress(job.id, Job.Progress("converted")).map(_.context), Right(context))
      assertEquals(jobs.transition(job.id, expected = Stage.Running, to = Stage.Done).map(_.context), Right(context))
      assertEquals(jobs.find(job.id).map(_.context), Right(context))
    }

  test("a job reads back with the creator it was created by, whoever that was"):
    service { jobs =>
      creators.foreach { creator =>
        val job = jobs.create(kind = ocr, creator = creator).getOrElse(fail("a job could not be created"))
        assertEquals(jobs.find(job.id).map(_.creator), Right(creator))
      }
    }

  test("a job no one created is missing to every operation"):
    service { jobs =>
      val nobody = Ids(clock, Random(99)).next[Job]()
      val expected = Vector(Job.Problem.Missing(nobody))
      assertEquals(refusals(jobs.find(nobody)), expected)
      assertEquals(refusals(jobs.transition(job = nobody, expected = Stage.Queued, to = Stage.Running)), expected)
      assertEquals(refusals(jobs.progress(nobody, Job.Progress("half"))), expected)
    }

  test("every stage moves to exactly the stages the lifecycle table allows"):
    service { jobs =>
      for
        from <- stages
        to <- stages
      do
        val job = walked(jobs, from)
        val moved = jobs.transition(job = job.id, expected = from, to = to)
        if Stage.allows(from = from, to = to) then
          assertEquals(moved.map(_.stage).map(stage => Stage.same(one = stage, other = to)), Right(true))
          assertEquals(jobs.find(job.id), moved)
        else
          assertEquals(refusals(moved), Vector(Job.Problem.Disallowed(job.id)))
          assertEquals(jobs.find(job.id), Right(job))
    }

  test("a transition from a stage the job has left is a lost race, and changes nothing"):
    service { jobs =>
      val job = walked(jobs, Stage.Running)
      assertEquals(
        refusals(jobs.transition(job = job.id, expected = Stage.Queued, to = Stage.Running)),
        Vector(Job.Problem.Moved(job.id))
      )
      assertEquals(jobs.find(job.id), Right(job))
    }

  test("progress is noted on a running job, and a transition clears it"):
    service { jobs =>
      val job = walked(jobs, Stage.Running)
      val noted = jobs.progress(job.id, Job.Progress("page 3 of 10"))
      assertEquals(noted.map(_.progress), Right(Some(Job.Progress("page 3 of 10"))))
      assertEquals(jobs.find(job.id), noted)
      val done = jobs.transition(job = job.id, expected = Stage.Running, to = Stage.Done)
      assertEquals(done.map(_.progress), Right(None))
    }

  test("progress on a job that is not running is refused"):
    service { jobs =>
      val job = created(jobs)
      assertEquals(refusals(jobs.progress(job.id, Job.Progress("early"))), Vector(Job.Problem.Moved(job.id)))
      assertEquals(jobs.find(job.id), Right(job))
    }

  test("the counts tally the jobs by the stage each is in"):
    service { jobs =>
      assertEquals(jobs.counts, Right(Job.Counts.none))
      val _ = Vector(Stage.Queued, Stage.Queued, Stage.Running, Stage.Paused, Stage.Done, Stage.Done, Stage.Done)
        .map(stage => walked(jobs, stage))
      val _ = walked(jobs, Stage.Cancelled)
      assertEquals(
        jobs.counts,
        Right(
          Job.Counts(
            queued = Job.Count(2),
            running = Job.Count(1),
            paused = Job.Count(1),
            done = Job.Count(3),
            failed = Job.Count(0),
            cancelled = Job.Count(1)
          )
        )
      )
    }

  test("ids are distinct per job"):
    service { jobs =>
      val ids = Vector.fill(5)(created(jobs).id)
      assertEquals(ids.distinct.size, 5)
      assert(ids.forall(id => Id.isVersion7(id)))
    }

  test("a terminal transition keeps its final progress note through a read"):
    service { jobs =>
      val running = walked(jobs, Stage.Running)
      val note = Job.Progress("2 page(s)")
      val done = jobs
        .transition(running.id, expected = Stage.Running, to = Stage.Done, note = Some(note))
        .getOrElse(fail("not done"))
      assertEquals(done.progress, Some(note))
      assertEquals(jobs.find(done.id), Right(done))
      assert(jobs.progress(done.id, Job.Progress("too late")).isLeft)
    }

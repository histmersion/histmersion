package com.histmersion
package util.jobs

import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.problem.Problems
import util.identity.Ids
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.{Random, UUID}
import java.util.concurrent.atomic.AtomicInteger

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
    jobs.create(kind = ocr, creator = scheduler, detail = None).getOrElse(fail("a job could not be created"))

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
      assertEquals(
        job,
        Job.queued(id = job.id, kind = ocr, creator = scheduler, at = at, detail = None, problems = None)
      )
      assertEquals(at, Job.Time.of(Clock.fixed(Instant.parse("2026-12-04T10:15:30.123456Z"), ZoneOffset.UTC)))
      assertEquals(jobs.find(job.id), Right(job))
    }

  test("an ingest's context survives reads, progress and transitions"):
    service { jobs =>
      val context = Some(
        Job.Detail(
          """{"citekey":"zqa_upload","sha256":"ba3491d4b4046fe30b2af74c6b29e8ba62e88d22f6a8304104ec4c0ab53ffd87","acquireItem":2}"""
        )
      )
      def fields(detail: Option[Job.Detail]): Option[Map[String, String]] =
        detail.flatMap(raw =>
          readFromString[Json](raw.toString).asObject
            .map(_.fields.map((name, value) => name -> writeToString(value)).toMap)
        )
      val job = jobs.create(kind = Job.Kind("ingest"), creator = scheduler, detail = context).getOrElse(fail("no job"))
      assertEquals(jobs.find(job.id).map(job => fields(job.detail)), Right(fields(context)))
      assertEquals(
        jobs.transition(job.id, expected = Stage.Queued, to = Stage.Running).map(job => fields(job.detail)),
        Right(fields(context))
      )
      assertEquals(
        jobs.progress(job.id, Job.Progress("converted")).map(job => fields(job.detail)),
        Right(fields(context))
      )
      assertEquals(
        jobs.transition(job.id, expected = Stage.Running, to = Stage.Done).map(job => fields(job.detail)),
        Right(fields(context))
      )
      assertEquals(jobs.find(job.id).map(job => fields(job.detail)), Right(fields(context)))
    }

  test("a job reads back with the creator it was created by, whoever that was"):
    service { jobs =>
      creators.foreach { creator =>
        val job =
          jobs.create(kind = ocr, creator = creator, detail = None).getOrElse(fail("a job could not be created"))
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

  test("the completed jobs of a kind are its done ones, newest first, the others left out"):
    service { jobs =>
      val first = walked(jobs, Stage.Running)
      val second = walked(jobs, Stage.Running)
      val _ = walked(jobs, Stage.Running)
      val doneFirst = jobs.done(job = first.id, summary = Job.Progress("one")).getOrElse(fail("done"))
      val doneSecond = jobs.done(job = second.id, summary = Job.Progress("two")).getOrElse(fail("done"))
      val expected = Vector(doneFirst, doneSecond).sortBy(job => (job.updated, job.id.toString)).reverse
      assertEquals(jobs.completed(ocr), Right(expected))
      assertEquals(jobs.completed(Job.Kind("zq-other")), Right(Vector.empty))
    }

  test("a running job concludes done or failed with its summary kept as progress, and a queued one is a lost race"):
    service { jobs =>
      val job = walked(jobs, Stage.Running)
      val problems = NonEmptyVector.one(
        Job.Entry(
          Job.Entry.Group("gazetteer"),
          Job.Entry.Case("ExtractMissing"),
          Job.Entry.Text("the extract is not there")
        )
      )
      val failed = jobs.failed(job = job.id, summary = Job.Progress("nothing to do"), problems = problems)
      assertEquals(failed.map(_.stage).map(stage => Stage.same(one = stage, other = Stage.Failed)), Right(true))
      assertEquals(failed.map(_.progress), Right(Some(Job.Progress("nothing to do"))))
      assertEquals(failed.map(_.problems), Right(Some(problems)))
      assertEquals(jobs.find(job.id), failed)
      val other = walked(jobs, Stage.Running)
      val done = jobs.done(job = other.id, summary = Job.Progress("2 records"))
      assertEquals(done.map(_.stage).map(stage => Stage.same(one = stage, other = Stage.Done)), Right(true))
      assertEquals(done.map(_.progress), Right(Some(Job.Progress("2 records"))))
      assertEquals(done.map(_.problems), Right(None))
      val queued = created(jobs)
      assertEquals(
        refusals(jobs.failed(job = queued.id, summary = Job.Progress("nothing to do"), problems = problems)),
        Vector(Job.Problem.Moved(queued.id))
      )
    }

  test("only running jobs record output, which survives a silent terminal transition"):
    service { jobs =>
      val output = Job.Output(Some(Job.Result("{\"applied\": true}")), Some(Job.Digest("bundle")))
      val queued = created(jobs)
      assertEquals(refusals(jobs.output(queued.id, output)), Vector(Job.Problem.Moved(queued.id)))
      val running = walked(jobs, Stage.Running)
      val written = jobs.output(running.id, output).getOrElse(fail("output"))
      assertEquals(written.output, output)
      val done = jobs.finished(running.id, summary = None, problems = None).getOrElse(fail("finished"))
      assertEquals(done.output, output)
      assertEquals(done.progress, None)
      assertEquals(jobs.find(done.id), Right(done))
      assertEquals(refusals(jobs.output(done.id, Job.Output.empty)), Vector(Job.Problem.Moved(done.id)))
      assertEquals(jobs.find(done.id), Right(done))
    }

  test("pending jobs retain their details and total id order, excluding terminal jobs and other kinds"):
    service { jobs =>
      val queued = created(jobs)
      val running = walked(jobs, Stage.Running)
      val _ = walked(jobs, Stage.Done)
      val _ = jobs.create(Job.Kind("other"), scheduler, None).getOrElse(fail("other"))
      val detail = Job.Detail("{\"recheck\":{\"all\":true}}")
      val detailed = jobs.detail(queued.id, detail).getOrElse(fail("detail"))
      val expected = Vector(detailed, running).sortBy(_.id.toString)
      def details(all: Vector[Job]): Vector[Option[Json]] =
        all.map(_.detail.map(document => readFromString[Json](document.toString)))
      assertEquals(jobs.pending(ocr).map(_.map(_.id)), Right(expected.map(_.id)))
      assertEquals(jobs.pending(ocr).map(details), Right(details(expected)))
      assertEquals(jobs.pending(Job.Kind("absent")), Right(Vector.empty))
    }

  test("ids are distinct per job"):
    service { jobs =>
      val ids = Vector.fill(5)(created(jobs).id)
      assertEquals(ids.distinct.size, 5)
      assert(ids.forall(id => Id.isVersion7(id)))
    }

  test("pending job order follows canonical UUID text across signed halves on both stores"):
    val values = Vector(
      "80000000-0000-7000-8000-000000000000",
      "00000000-0000-7000-8000-000000000000",
      "ffffffff-ffff-7fff-bfff-ffffffffffff",
      "7fffffff-ffff-7fff-bfff-ffffffffffff"
    ).map(UUID.fromString)
    val index = AtomicInteger(0)
    val ids = new IdSource:
      def next[E](): Id[E] = Id.of[E](values(index.getAndIncrement()))
    withService(clock, ids) { jobs =>
      val _ = Vector.fill(4)(created(jobs))
      assertEquals(
        jobs.pending(ocr).map(_.map(_.id.toString)),
        Right(
          Vector(
            "00000000-0000-7000-8000-000000000000",
            "7fffffff-ffff-7fff-bfff-ffffffffffff",
            "80000000-0000-7000-8000-000000000000",
            "ffffffff-ffff-7fff-bfff-ffffffffffff"
          )
        )
      )
    }

  private def everything(limit: Job.Limit, before: Option[Job.Cursor] = None): Job.Query =
    Job.Query(kind = None, stage = None, limit = limit, before = before, since = None, until = None, subject = None)

  test("the job list is newest first, ties broken by UUID text descending, paged by its cursor, on both stores"):
    val values = Vector(
      "80000000-0000-7000-8000-000000000000",
      "00000000-0000-7000-8000-000000000000",
      "ffffffff-ffff-7fff-bfff-ffffffffffff",
      "7fffffff-ffff-7fff-bfff-ffffffffffff",
      "11111111-1111-7111-8111-111111111111"
    ).map(UUID.fromString)
    val index = AtomicInteger(0)
    val ids = new IdSource:
      def next[E](): Id[E] = Id.of[E](values(index.getAndIncrement()))
    val tick = AtomicInteger(0)
    val instants = Vector(
      Instant.parse("2026-12-04T10:00:00Z"),
      Instant.parse("2026-12-04T10:00:00Z"),
      Instant.parse("2026-12-04T10:00:00Z"),
      Instant.parse("2026-12-04T10:00:00Z"),
      Instant.parse("2026-12-04T11:00:00.000001Z")
    )
    val stepping = new Clock:
      def getZone: ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = this
      def instant(): Instant = instants(tick.getAndIncrement().min(instants.size - 1))
    withService(stepping, ids) { jobs =>
      val _ = Vector.fill(4)(created(jobs))
      val _ = jobs.create(Job.Kind("ingest"), scheduler, detail = None).getOrElse(fail("no ingest job"))
      val newest = Vector(
        "11111111-1111-7111-8111-111111111111",
        "ffffffff-ffff-7fff-bfff-ffffffffffff",
        "80000000-0000-7000-8000-000000000000",
        "7fffffff-ffff-7fff-bfff-ffffffffffff",
        "00000000-0000-7000-8000-000000000000"
      )
      assertEquals(jobs.page(everything(Job.Limit(50))).map(_.jobs.map(_.id.toString)), Right(newest))
      assertEquals(jobs.page(everything(Job.Limit(50))).map(_.next), Right(None))
      val first = jobs.page(everything(Job.Limit(2))).getOrElse(fail("no first page"))
      assertEquals(first.jobs.map(_.id.toString), newest.take(2))
      val second = jobs.page(everything(Job.Limit(2), first.next)).getOrElse(fail("no second page"))
      assertEquals(second.jobs.map(_.id.toString), newest.slice(2, 4))
      val third = jobs.page(everything(Job.Limit(2), second.next)).getOrElse(fail("no third page"))
      assertEquals(third.jobs.map(_.id.toString), newest.drop(4))
      assertEquals(third.next, None)
      assert(first.next.isDefined && second.next.isDefined)
    }

  test("the job list narrows by kind and by status, and never lists agent runs, on both stores"):
    service { jobs =>
      val queued = created(jobs)
      val running = walked(jobs, Stage.Running)
      val done = walked(jobs, Stage.Done)
      val ingest = jobs.create(Job.Kind("ingest"), scheduler, detail = None).getOrElse(fail("no ingest job"))
      val _ = jobs.create(Job.Kind.agentRuns, scheduler, detail = None).getOrElse(fail("no agent run"))
      def listed(kind: Option[Job.Kind], stage: Option[Stage]): Either[Problems, Set[Id[Job]]] =
        jobs
          .page(everything(Job.Limit(50)).modify(_.kind).setTo(kind).modify(_.stage).setTo(stage))
          .map(_.jobs.map(_.id).toSet)
      assertEquals(listed(None, None), Right(Set(queued.id, running.id, done.id, ingest.id)))
      assertEquals(listed(Some(ocr), None), Right(Set(queued.id, running.id, done.id)))
      assertEquals(listed(Some(Job.Kind("ingest")), None), Right(Set(ingest.id)))
      assertEquals(listed(None, Some(Stage.Queued)), Right(Set(queued.id, ingest.id)))
      assertEquals(listed(Some(ocr), Some(Stage.Running)), Right(Set(running.id)))
      assertEquals(listed(Some(Job.Kind.agentRuns), None), Right(Set.empty[Id[Job]]))
      assertEquals(listed(Some(Job.Kind("nothing")), None), Right(Set.empty[Id[Job]]))
    }

  test("the job list narrows by when a job was created and by its subject, on both stores"):
    val tick = AtomicInteger(0)
    val instants = Vector(
      Instant.parse("2026-12-01T09:00:00Z"),
      Instant.parse("2026-12-02T23:59:59Z"),
      Instant.parse("2026-12-03T00:00:00Z")
    )
    val stepping = new Clock:
      def getZone: ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = this
      def instant(): Instant = instants(tick.getAndIncrement().min(instants.size - 1))
    withService(stepping, Ids(clock, Random(23))) { jobs =>
      def made(detail: Option[String]): Job =
        jobs
          .create(Job.Kind("ingest"), scheduler, detail.map(Job.Detail.lifted))
          .getOrElse(fail("a job could not be created"))
      val first = made(Some("""{"citekey":"smith_2020","sha256":"abc"}"""))
      val second = made(Some("""{"about":"fetch 50% of geonames_x"}"""))
      val third = made(None)
      def at(text: String): Option[Job.Time] = Some(Job.Time.at(Instant.parse(text)))
      def listed(query: Job.Query): Either[Problems, Vector[Id[Job]]] = jobs.page(query).map(_.jobs.map(_.id))
      def between(since: Option[Job.Time], until: Option[Job.Time]): Either[Problems, Vector[Id[Job]]] =
        listed(everything(Job.Limit(50)).modify(_.since).setTo(since).modify(_.until).setTo(until))
      def about(text: String): Either[Problems, Vector[Id[Job]]] =
        listed(
          everything(Job.Limit(50)).modify(_.subject).setTo(Some(Job.Subject.lift.carried(Job.Written.lifted(text))))
        )
      assertEquals(listed(everything(Job.Limit(50))), Right(Vector(third.id, second.id, first.id)))
      assertEquals(between(since = at("2026-12-02T23:59:59Z"), until = None), Right(Vector(third.id, second.id)))
      assertEquals(between(since = None, until = at("2026-12-03T00:00:00Z")), Right(Vector(second.id, first.id)))
      assertEquals(
        between(since = at("2026-12-02T00:00:00Z"), until = at("2026-12-03T00:00:00Z")),
        Right(Vector(second.id))
      )
      assertEquals(about("SMITH_2020"), Right(Vector(first.id)))
      assertEquals(about("50%"), Right(Vector(second.id)))
      assertEquals(about("5_%"), Right(Vector.empty[Id[Job]]))
      assertEquals(about(third.id.toString), Right(Vector(third.id)))
      assertEquals(about(third.id.toString.take(30)), Right(Vector(third.id)))
      assertEquals(about(third.id.toString.drop(4).take(9)), Right(Vector.empty[Id[Job]]))
    }

  test("the kind counts tally every job by its kind, agent runs included, in kind order, on both stores"):
    service { jobs =>
      assertEquals(jobs.kinds, Right(Vector.empty))
      val _ = created(jobs)
      val _ = walked(jobs, Stage.Done)
      val _ = jobs.create(Job.Kind("ingest"), scheduler, detail = None).getOrElse(fail("no ingest job"))
      val _ = jobs.create(Job.Kind.agentRuns, scheduler, detail = None).getOrElse(fail("no agent run"))
      assertEquals(
        jobs.kinds,
        Right(
          Vector(
            Job.KindCount(Job.Kind.agentRuns, Job.Count(1)),
            Job.KindCount(Job.Kind("ingest"), Job.Count(1)),
            Job.KindCount(ocr, Job.Count(2))
          )
        )
      )
    }

  test("cooperative stops preserve progress and cancellation records its reason on both stores"):
    service { jobs =>
      for stop <- Job.Stop.values do
        val running = walked(jobs, Stage.Running)
        val _ = jobs.progress(running.id, Job.Progress("part 2"))
        val stopped = jobs.stop(running.id, expected = Stage.Running, stop)
        val expected = stop match
          case Job.Stop.Pause  => Stage.Paused
          case Job.Stop.Cancel => Stage.Cancelled
        assertEquals(stopped.map(job => Stage.same(one = job.stage, other = expected)), Right(true))
        assertEquals(stopped.map(_.progress), Right(Some(Job.Progress.stopped(stop, Some(Job.Progress("part 2"))))))
        assertEquals(
          stopped.map(_.problems),
          Right(Option.when(stop == Job.Stop.Cancel)(NonEmptyVector.one(Job.Entry.cancelled)))
        )
        assertEquals(jobs.find(running.id), stopped)
        assert(jobs.stop(running.id, expected = Stage.Running, stop).isLeft)
      val queued = created(jobs)
      assert(jobs.stop(queued.id, expected = Stage.Queued, Job.Stop.Pause).isLeft)
      assertEquals(jobs.find(queued.id), Right(queued))
      assertEquals(
        jobs.stop(queued.id, expected = Stage.Queued, Job.Stop.Cancel).map(_.progress),
        Right(Some(Job.Progress("cancelled")))
      )
    }

  test("a terminal transition keeps its final progress note through a read"):
    service { jobs =>
      val running = walked(jobs, Stage.Running)
      val note = Job.Progress("2 page(s)")
      val done = jobs
        .done(running.id, summary = note)
        .getOrElse(fail("not done"))
      assertEquals(done.progress, Some(note))
      assertEquals(jobs.find(done.id), Right(done))
      assert(jobs.progress(done.id, Job.Progress("too late")).isLeft)
    }

  test("structured failure entries survive a terminal transition on each twin"):
    service { jobs =>
      val job = created(jobs)
      val error = Job.Entry(
        Job.Entry.Group("Converter"),
        Job.Entry.Case("Refused"),
        Job.Entry.Text("converter refused the PDF; status: 422; detail: bad PDF")
      )
      val _ = jobs.transition(job.id, expected = Stage.Queued, to = Stage.Running).getOrElse(fail("not running"))
      val failed = jobs
        .failed(job.id, Job.Progress("conversion failed"), NonEmptyVector.one(error))
        .getOrElse(fail("failure not recorded"))
      assertEquals(failed.problems, Some(NonEmptyVector.one(error)))
      assertEquals(jobs.find(job.id).map(_.problems), Right(failed.problems))
    }

  test("restart recovery fails only queued/running jobs of the selected kind, once, on each twin"):
    service { jobs =>
      val queued = created(jobs)
      val running = walked(jobs, Stage.Running)
      val done = walked(jobs, Stage.Done)
      val cancelled = walked(jobs, Stage.Cancelled)
      val paused = walked(jobs, Stage.Paused)
      val other = jobs.create(Job.Kind("other"), scheduler, detail = None).getOrElse(fail("no other job"))
      assertEquals(jobs.interrupted(ocr), Right(Job.Count(2)))
      Vector(queued, running).foreach { job =>
        val recovered = jobs.find(job.id).getOrElse(fail("no recovered job"))
        assert(Stage.same(one = recovered.stage, other = Stage.Failed))
        assertEquals(recovered.problems, Some(NonEmptyVector.one(Job.Entry.interrupted)))
        assertEquals(recovered.progress, None)
      }
      Vector(paused, done, cancelled, other).foreach(job => assertEquals(jobs.find(job.id), Right(job)))
      assertEquals(jobs.interrupted(ocr), Right(Job.Count(0)))
    }

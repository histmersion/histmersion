package com.histmersion
package util.jobs

import api.jobs.{JobInfo, JobPage, JobsOperations}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problems}
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.SharedState
import util.identity.Ids

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.AtomicInteger

final class JobsHandlersSuite extends FunSuite:
  test("every control refuses a reader before invoking its worker"):
    val clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)
    val jobs = JobService.InMemory(SharedState(Map.empty[Id[Job], Job]), clock, Ids(clock, Random(17)))
    val calls = AtomicInteger(0)
    val owner = new Job.Control:
      def definition: Job.Kinds.Entry =
        Job.Kinds.Entry(Job.Kind("fixture"), Job.Kinds.Name("Fixture"), Job.Kinds.Stoppable.Yes)
      def control(job: Job, action: Job.Control.Action): Either[Problems, Job] =
        val _ = calls.incrementAndGet()
        val _ = action
        Right(job)
    val controller = new JobsControllers(
      jobs,
      new Job.Kinds(Vector(owner), Vector.empty),
      Job.Limits(standard = Job.Limit(50), most = Job.Limit(500)),
      clock
    )
    val reader = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set(Grant.InstanceRead.name))
    val handlers = new JobsHandlers(controller, reader)
    val queued = jobs.create(Job.Kind("fixture"), Creator.unrecorded, None).getOrElse(fail("no job"))
    val id = JobInfo.Id.lift.carried(Job.Written.lifted(queued.id.shown))
    val operations =
      Vector[JobsOperations[JobInfo.Id, JobInfo]](JobsOperations.Pause, JobsOperations.Resume, JobsOperations.Cancel)
    operations.foreach { operation =>
      val answer = handlers.answer(operation, id, Principal.Local)
      assert(answer.left.toOption.exists(_.toVector.exists {
        case Grant.Problem.NotPermitted(_, _) => true
        case _                                => false
      }))
    }
    assertEquals(calls.get(), 0)
    assertEquals(jobs.find(queued.id), Right(queued))

  test("a reader pages the jobs by kind and status; an unknown status or a foreign cursor is a usage problem"):
    val clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)
    val jobs = JobService.InMemory(SharedState(Map.empty[Id[Job], Job]), clock, Ids(clock, Random(17)))
    val controller = new JobsControllers(
      jobs,
      new Job.Kinds(Vector.empty, Vector.empty),
      Job.Limits(standard = Job.Limit(50), most = Job.Limit(500)),
      clock
    )
    val narrow = new JobsControllers(
      jobs,
      new Job.Kinds(Vector.empty, Vector.empty),
      Job.Limits(standard = Job.Limit(1), most = Job.Limit(1)),
      clock
    )
    val reader = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set(Grant.SettingsRead.name))
    val nobody = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set.empty)
    val anonymous = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set(Grant.InstanceRead.name))
    val handlers = new JobsHandlers(controller, reader)
    val ingest = jobs.create(Job.Kind("ingest"), Creator.unrecorded, None).getOrElse(fail("no job"))
    val ocr = jobs.create(Job.Kind("reocr"), Creator.unrecorded, None).getOrElse(fail("no job"))
    def asked(
        kind: Option[JobInfo.Kind] = None,
        status: Option[JobInfo.Status] = None,
        limit: Option[JobPage.Limit] = None,
        before: Option[JobPage.Cursor] = None,
        since: Option[JobPage.Bound] = None,
        subject: Option[JobPage.Subject] = None
    ): JobPage.Asked =
      JobPage.Asked(
        kind = kind,
        status = status,
        limit = limit,
        before = before,
        since = since,
        until = None,
        subject = subject
      )
    def ids(answer: Either[Problems, JobPage]): Either[Problems, Set[String]] = answer.map(_.jobs.map(_.id.shown).toSet)
    assertEquals(
      ids(handlers.answer(JobsOperations.Page, asked(), Principal.Local)),
      Right(Set(ingest.id.shown, ocr.id.shown))
    )
    assertEquals(
      ids(handlers.answer(JobsOperations.Page, asked(kind = Some(JobInfo.Kind("ingest"))), Principal.Local)),
      Right(Set(ingest.id.shown))
    )
    assertEquals(
      ids(handlers.answer(JobsOperations.Page, asked(status = Some(JobInfo.Status("Done"))), Principal.Local)),
      Right(Set.empty[String])
    )
    val first = handlers.answer(JobsOperations.Page, asked(limit = Some(JobPage.Limit(1))), Principal.Local)
    assertEquals(first.map(_.jobs.size), Right(1))
    val rest =
      first.toOption.flatMap(_.next).map(cursor => asked(limit = Some(JobPage.Limit(1)), before = Some(cursor)))
    val second = handlers.answer(JobsOperations.Page, rest.getOrElse(fail("no cursor")), Principal.Local)
    assertEquals(second.map(_.next), Right(None))
    assertEquals(
      (first.map(_.jobs.map(_.id.shown)).getOrElse(Vector.empty) ++ second
        .map(_.jobs.map(_.id.shown))
        .getOrElse(
          Vector.empty
        )).toSet,
      Set(ingest.id.shown, ocr.id.shown)
    )
    val capped = new JobsHandlers(narrow, reader)
    assertEquals(capped.answer(JobsOperations.Page, asked(), Principal.Local).map(_.jobs.size), Right(1))
    assertEquals(
      capped.answer(JobsOperations.Page, asked(limit = Some(JobPage.Limit(5))), Principal.Local).map(_.jobs.size),
      Right(1)
    )
    def outcome(answer: Either[Problems, JobPage]): Option[Outcome] = answer.left.toOption.map(_.head.outcome)
    assertEquals(
      outcome(handlers.answer(JobsOperations.Page, asked(status = Some(JobInfo.Status("finished"))), Principal.Local)),
      Some(Outcome.Usage)
    )
    assertEquals(
      outcome(handlers.answer(JobsOperations.Page, asked(before = Some(JobPage.Cursor("page-2"))), Principal.Local)),
      Some(Outcome.Usage)
    )
    assertEquals(
      outcome(handlers.answer(JobsOperations.Page, asked(since = Some(JobPage.Bound("last week"))), Principal.Local)),
      Some(Outcome.Usage)
    )
    assertEquals(
      ids(handlers.answer(JobsOperations.Page, asked(since = Some(JobPage.Bound("1970-01-01"))), Principal.Local)),
      Right(Set(ingest.id.shown, ocr.id.shown))
    )
    assertEquals(
      ids(handlers.answer(JobsOperations.Page, asked(since = Some(JobPage.Bound("1970-01-02"))), Principal.Local)),
      Right(Set.empty[String])
    )
    assertEquals(
      ids(
        handlers.answer(
          JobsOperations.Page,
          asked(subject = Some(JobPage.Subject.lift.carried(Job.Written.lifted(ocr.id.shown)))),
          Principal.Local
        )
      ),
      Right(Set(ocr.id.shown))
    )
    Vector(nobody, anonymous).foreach { refused =>
      assert(
        new JobsHandlers(controller, refused)
          .answer(JobsOperations.Page, asked(), Principal.Local)
          .left
          .toOption
          .exists(
            _.toVector.exists {
              case Grant.Problem.NotPermitted(_, _) => true
              case _                                => false
            }
          )
      )
    }

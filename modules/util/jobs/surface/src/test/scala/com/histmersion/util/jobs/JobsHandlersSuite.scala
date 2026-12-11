package com.histmersion.util.jobs

import com.histmersion.api.jobs.{JobInfo, JobsOperations}
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.util.identity.Ids
import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import munit.FunSuite

final class JobsHandlersSuite extends FunSuite:
  test("every control refuses a reader before invoking its worker"):
    val clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)
    val jobs = JobService.InMemory(AtomicReference(Map.empty[Id[Job], Job]), clock, Ids(clock, Random(17)))
    val calls = AtomicInteger(0)
    val owner = new Job.Control:
      def definition: Job.Kinds.Entry =
        Job.Kinds.Entry(Job.Kind("fixture"), Job.Kinds.Name("Fixture"), Job.Kinds.Stoppable.Yes)
      def control(job: Job, action: Job.Control.Action): Either[Problems, Job] =
        val _ = calls.incrementAndGet()
        val _ = action
        Right(job)
    val controller = new JobsControllers(jobs, new Job.Kinds(Vector(owner)))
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

package com.histmersion.domain.library.ingest

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.SourceService
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.faults.Faults
import com.histmersion.util.jobs.{Job, JobService}
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import java.util.concurrent.LinkedBlockingQueue
import scala.caps.SharedCapability

final class Worker(
    queue: Ingest.Queue,
    sources: SourceService,
    originals: Originals,
    jobs: JobService,
    converter: Converter
) extends Ingest.Queue:
  import Worker.*
  private val waiting = LinkedBlockingQueue[Work]()

  def enqueue(asked: Ingest, upload: Upload, creator: Creator)(using
      grant: Granted.LibraryWrite
  ): Either[Problems, Job] =
    queue.enqueue(asked, upload, creator).map(job => submitted(job, grant))

  def reocr(citekey: Citekey, quality: Converter.Quality, creator: Creator)(using
      grant: Granted.LibraryWrite
  ): Either[Problems, Job] =
    queue.reocr(citekey, quality, creator).map(job => submitted(job, grant))

  def pending(job: Id[Job]): Option[Ingest.Queue.Pending] = queue.pending(job)
  def take(job: Id[Job]): Option[Ingest.Queue.Pending] = queue.take(job)

  private def submitted(job: Job, grant: Granted.LibraryWrite): Job =
    val _ = waiting.add(Work(job.id, grant))
    job

  def run(): Unit =
    while true do
      val work = waiting.take()
      val _ = process(work.job)(using work.grant)

  def recover(): Either[Problems, Job.Count] =
    for
      ingests <- jobs.interrupted(Job.Kind("ingest"))
      reocrs <- jobs.interrupted(Job.Kind("reocr"))
    yield Job.Count.total(Vector(ingests, reocrs))

  def process(job: Id[Job])(using Granted.LibraryWrite): Either[Problems, Job] =
    jobs.transition(job, expected = Stage.Queued, to = Stage.Running, note = Some(Job.Progress("converting"))).flatMap {
      _ =>
        val result = try converted(job)
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(fault))
        result match
          case Right(document) =>
            jobs.transition(
              job,
              expected = Stage.Running,
              to = Stage.Done,
              note = Some(Job.Progress.lift.carried(Report.done(document)))
            )
          case Left(problems) =>
            jobs.transition(
              job,
              expected = Stage.Running,
              to = Stage.Failed,
              note = Some(Job.Progress.lift.carried(Report.failed(problems))),
              errors = WorkerErrors.of(problems)
            )
    }

  private def converted(job: Id[Job])(using Granted.LibraryWrite): Either[Problems, Converter.Document] =
    for
      work <- queue.take(job).toRight(NonEmptyVector.one(Converter.Problem.OriginalMissing))
      original <- originals.read(work.original.sha256)
      file <- original.toRight(NonEmptyVector.one(Converter.Problem.OriginalMissing))
      document <- converter.convert(file, work.quality)
      _ <- jobs.progress(job, Job.Progress("storing body"))
      _ <- sources.converted(work.asked.citekey, document.body, work.original.sha256, work.creator)
    yield document

object Worker:
  final private class Work(val job: Id[Job], val grant: Granted.LibraryWrite) extends SharedCapability

  private type Report = Report.T
  private object Report extends Newtype[String, Pure]:
    def done(document: Converter.Document): Report =
      val pages: Number = Number.lift.carried(document.pages)
      carry(s"${pages.text} page(s)")
    def failed(problems: Problems): Report = carry(s"conversion failed: ${problems.toString}")

  private type Number = Number.T
  private object Number extends Newtype[Int, Pure]:
    extension (number: Number) def text: String = unwrap(number).toString

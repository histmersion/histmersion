package com.histmersion
package domain.library.ingest

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.SourceService
import kernel.Newtype
import kernel.boundary.faults.Faults
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.util.concurrent.LinkedBlockingQueue

import scala.caps.SharedCapability

final class Worker(
    queue: Ingest.Queue,
    sources: SourceService,
    originals: Originals,
    jobs: JobService,
    converter: Converter,
    completion: Ingest.Completion = Ingest.Completion.none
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

  def context(job: Job): Option[Ingest.Context] = queue.context(job)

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
    for
      _ <- jobs.transition(job, expected = Stage.Queued, to = Stage.Running)
      _ <- jobs.progress(job, Job.Progress("converting"))
      result <-
        val convertedResult = try converted(job)
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(fault))
        convertedResult match
          case Right(document) => jobs.done(job, Job.Progress.lift.carried(Report.done(document)))
          case Left(problems)  =>
            jobs.failed(job, Job.Progress.lift.carried(Report.failed(problems)), WorkerErrors.of(problems))
    yield result

  private def converted(job: Id[Job])(using Granted.LibraryWrite): Either[Problems, Converter.Document] =
    for
      work <- queue.take(job).toRight(NonEmptyVector.one(Converter.Problem.OriginalMissing))
      original <- originals.read(work.original.sha256)
      file <- original.toRight(NonEmptyVector.one(Converter.Problem.OriginalMissing))
      document <- converter.convert(file, work.quality)
      _ <- jobs.progress(job, Job.Progress("storing body"))
      _ <- sources.converted(work.asked.citekey, document.body, work.original.sha256, work.creator)
      _ <- completion.stored(work.asked.citekey, work.asked.acquireItem, job)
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

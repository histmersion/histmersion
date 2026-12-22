package com.histmersion
package domain.library.ingest

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.library.Citekey
import domain.library.sources.{Patch, SourceService}
import kernel.Newtype
import kernel.boundary.faults.Faults
import util.database.Writes
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.runtime.Serial

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

import scala.caps.SharedCapability

final class Worker(
    queue: Ingest.Queue,
    sources: SourceService,
    originals: Originals,
    jobs: JobService,
    converter: Converter,
    completion: Ingest.Completion = Ingest.Completion.none,
    admission: Writes.Admission = Writes.open,
    publication: Option[ConversionService] = None
) extends Ingest.Queue:
  import Worker.*
  private val waiting = LinkedBlockingQueue[Work]()
  private val stopped = AtomicBoolean(false)
  private val registering = Serial()

  def enqueue(asked: Ingest, upload: Upload, creator: Creator)(using
      grant: Granted.LibraryWrite
  ): Either[Problems, Job] =
    registering {
      if stopped.get() then Left(NonEmptyVector.one(Worker.Refused.Stopped))
      else
        admission.lease() match
          case Left(problems) => Left(problems)
          case Right(lease)   => queue.enqueue(asked, upload, creator).map(job => submitted(job, grant, lease))
    }

  def reocr(citekey: Citekey, quality: Converter.Quality, creator: Creator)(using
      grant: Granted.LibraryWrite
  ): Either[Problems, Job] =
    registering {
      if stopped.get() then Left(NonEmptyVector.one(Worker.Refused.Stopped))
      else
        admission.lease() match
          case Left(problems) => Left(problems)
          case Right(lease)   => queue.reocr(citekey, quality, creator).map(job => submitted(job, grant, lease))
    }

  def context(job: Job): Option[Ingest.Context] = queue.context(job)

  def pending(job: Id[Job]): Option[Ingest.Queue.Pending] = queue.pending(job)
  def take(job: Id[Job]): Option[Ingest.Queue.Pending] = queue.take(job)

  private def submitted(job: Job, grant: Granted.LibraryWrite, lease: Writes.Lease): Job =
    val _ = waiting.add(Work(job.id, grant, lease))
    job

  def run(
      pictures: Ingest.Pictures^ = Ingest.Pictures.none,
      enrichment: Ingest.Enrichment^ = Ingest.Enrichment.none
  ): Unit =
    try
      while true do
        val work = waiting.take()
        val result = work.lease(processing(work.job, pictures, enrichment)(using work.grant)).flatten
        if result.isLeft then
          val _ = queue.take(work.job)
    finally
      registering {
        stopped.set(true)
        var next = Option(waiting.poll())
        while next.nonEmpty do
          next.foreach { work =>
            val _ = queue.take(work.job)
          }
          next = Option(waiting.poll())
      }

  def recover(): Either[Problems, Job.Count] =
    for
      ingests <- jobs.interrupted(Job.Kind("ingest"))
      reocrs <- jobs.interrupted(Job.Kind("reocr"))
    yield Job.Count.total(Vector(ingests, reocrs))

  def process(
      job: Id[Job],
      pictures: Ingest.Pictures^ = Ingest.Pictures.none,
      enrichment: Ingest.Enrichment^ = Ingest.Enrichment.none
  )(using
      Granted.LibraryWrite
  ): Either[Problems, Job] =
    if stopped.get() then Left(NonEmptyVector.one(Worker.Refused.Stopped))
    else
      admission.lease() match
        case Left(problems) => Left(problems)
        case Right(lease)   => lease(processing(job, pictures, enrichment)).flatten

  private def processing(job: Id[Job], pictures: Ingest.Pictures^, enrichment: Ingest.Enrichment^)(using
      Granted.LibraryWrite
  ): Either[Problems, Job] =
    for
      _ <- jobs.transition(job, expected = Stage.Queued, to = Stage.Running)
      _ <- jobs.progress(job, Job.Progress("converting"))
      result <-
        val convertedResult = try converted(job, pictures, enrichment)
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(fault))
        convertedResult match
          case Right(published) => jobs.done(job, Job.Progress.lift.carried(Report.done(published)))
          case Left(problems)   =>
            jobs.failed(job, Job.Progress.lift.carried(Report.failed(problems)), WorkerErrors.of(problems))
    yield result

  private def converted(job: Id[Job], pictures: Ingest.Pictures^, enrichment: Ingest.Enrichment^)(using
      Granted.LibraryWrite
  ): Either[Problems, Published] =
    for
      work <- queue.take(job).toRight(NonEmptyVector.one(Converter.Problem.OriginalMissing))
      original <- originals.read(work.original.sha256)
      file <- original.toRight(NonEmptyVector.one(Converter.Problem.OriginalMissing))
      document <- converter.convert(file, work.asked.quality)
      _ <- jobs.progress(job, Job.Progress("storing body"))
      _ <- publication match
        case Some(service) => service.publish(work.asked.citekey, document, work.original.sha256, work.creator)
        case None if document.figures.isEmpty =>
          sources.converted(work.asked.citekey, document.body, work.original.sha256, work.creator).map(_ => ())
        case None => Left(NonEmptyVector.one(ConversionService.Problem.Unconfigured))
      _ <- work.asked.metadata.fold[Either[Problems, Unit]](Right(()))(metadata =>
        sources.patch(work.asked.citekey, Patch.empty.modify(_.metadata).setTo(metadata), work.creator).map(_ => ())
      )
      _ <- completion.stored(work.asked.citekey, work.asked.acquireItem, job)
      notes =
        try pictures.stored(work.asked.citekey, work.creator)
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(fault))
      enriched =
        try enrichment.stored(work.asked.citekey, work.creator)
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(fault))
    yield Published(document, pictures = notes, enrichment = enriched)

object Worker:
  enum Refused extends Problem derives CanEqual:
    case Stopped
    def outcome: Outcome = Outcome.Unavailable

  final private class Work(val job: Id[Job], val grant: Granted.LibraryWrite, val lease: Writes.Lease)
      extends SharedCapability
  final private case class Published(
      document: Converter.Document,
      pictures: Either[Problems, Option[Ingest.Note]],
      enrichment: Either[Problems, Option[Ingest.Note]]
  )

  private type Report = Report.T
  private object Report extends Newtype[String, Pure]:
    def done(published: Published): Report =
      val pages: Number = Number.lift.carried(published.document.pages)
      val extra = published.pictures match
        case Right(None)       => ""
        case Right(Some(note)) => s" · ${unwrap(lift.carried(note))}"
        case Left(problems)    => s" · pictures unavailable: ${problems.toString}"
      val enriched = published.enrichment match
        case Right(None)       => ""
        case Right(Some(note)) => s" · ${unwrap(lift.carried(note))}"
        case Left(problems)    => s" · enrichment not queued: ${problems.toString}"
      carry(s"${pages.text} page(s)$extra$enriched")
    def failed(problems: Problems): Report = carry(s"conversion failed: ${problems.toString}")

  private type Number = Number.T
  private object Number extends Newtype[Int, Pure]:
    extension (number: Number) def text: String = unwrap(number).toString

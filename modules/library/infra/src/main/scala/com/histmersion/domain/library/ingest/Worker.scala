package com.histmersion
package domain.library.ingest

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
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
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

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
  private val scheduled = AtomicReference(Set.empty[Id[Job]])

  def publisher: Ingest.Queue.Publication = queue.publisher

  def prepare(asked: Ingest, upload: Upload, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Ingest.Queue.Prepared] =
    if stopped.get() then Left(NonEmptyVector.one(Worker.Refused.Stopped))
    else admission.lease().flatMap(lease => lease(queue.prepare(asked, upload, creator)).flatten)

  def publish(prepared: Ingest.Queue.Prepared)(using Granted.LibraryWrite): Either[Problems, Job] =
    if stopped.get() then Left(NonEmptyVector.one(Worker.Refused.Stopped))
    else queue.publish(prepared)

  def restore(job: Job): Either[Problems, Unit] = queue.restore(job)

  def activate(job: Id[Job])(using grant: Granted.LibraryWrite): Either[Problems, Unit] = registering {
    if stopped.get() then Left(NonEmptyVector.one(Worker.Refused.Stopped))
    else if scheduled.get().contains(job) then Right(())
    else
      for
        found <- jobs.find(job)
        _ <-
          if !Stage.same(one = found.stage, other = Stage.Queued) then Right(())
          else
            for
              _ <- queue.activate(job)
              lease <- admission.lease()
            yield
              val _ = submitted(found, Some(grant), grant.principal, lease)
      yield ()
  }

  def enqueue(asked: Ingest, upload: Upload, creator: Creator)(using
      grant: Granted.LibraryWrite
  ): Either[Problems, Job] =
    registering {
      if stopped.get() then Left(NonEmptyVector.one(Worker.Refused.Stopped))
      else
        admission.lease() match
          case Left(problems) => Left(problems)
          case Right(lease)   =>
            queue.enqueue(asked, upload, creator).map(job => submitted(job, Some(grant), grant.principal, lease))
    }

  def reocr(citekey: Citekey, quality: Converter.Quality, creator: Creator)(using
      grant: Granted.LibraryWrite
  ): Either[Problems, Job] =
    registering {
      if stopped.get() then Left(NonEmptyVector.one(Worker.Refused.Stopped))
      else
        admission.lease() match
          case Left(problems) => Left(problems)
          case Right(lease)   =>
            queue.reocr(citekey, quality, creator).map(job => submitted(job, Some(grant), grant.principal, lease))
    }

  def context(job: Job): Option[Ingest.Context] = queue.context(job)

  def pending(job: Id[Job]): Option[Ingest.Queue.Pending] = queue.pending(job)
  def take(job: Id[Job]): Option[Ingest.Queue.Pending] = queue.take(job)

  private def submitted(job: Job, grant: Option[Granted.LibraryWrite], principal: Principal, lease: Writes.Lease): Job =
    val _ = scheduled.updateAndGet(_ + job.id)
    val work: Work = grant match
      case Some(lent) => Borrowed(job.id, lent, lease)
      case None       => Recovered(job.id, principal, lease)
    val _ = waiting.add(work)
    job

  def run(
      pictures: Ingest.Pictures^ = Ingest.Pictures.none,
      enrichment: Ingest.Enrichment^ = Ingest.Enrichment.none
  ): Unit = running(pictures, enrichment, None)

  def run(pictures: Ingest.Pictures^, enrichment: Ingest.Enrichment^, authority: Ingest.Authority^): Unit =
    running(pictures, enrichment, Some(authority))

  private def running(
      pictures: Ingest.Pictures^,
      enrichment: Ingest.Enrichment^,
      authority: Option[Ingest.Authority^]
  ): Unit =
    try
      while true do
        val work = waiting.take()
        val result = work
          .lease(work.process(this, pictures, enrichment, authority))
          .flatten
        val _ = scheduled.updateAndGet(_ - work.job)
        if result.isLeft then
          val _ = queue.take(work.job)
    finally
      registering {
        stopped.set(true)
        var next = Option(waiting.poll())
        while next.nonEmpty do
          next.foreach { work =>
            val _ = queue.take(work.job)
            val _ = scheduled.updateAndGet(_ - work.job)
          }
          next = Option(waiting.poll())
      }

  def recover(): Either[Problems, Job.Count] = recovering(None)

  def recover(authority: Ingest.Authority^): Either[Problems, Job.Count] = recovering(Some(authority))

  private def recovering(authority: Option[Ingest.Authority^]): Either[Problems, Job.Count] =
    for
      ingests <- jobs.pending(Job.Kind("ingest"))
      reocrs <- jobs.pending(Job.Kind("reocr"))
      count <- (ingests ++ reocrs).foldLeft[Either[Problems, Job.Count]](Right(Job.Count(0)))((before, job) =>
        before.flatMap { count =>
          (authority, queue.context(job).flatMap(_.resume)) match
            case (Some(_), Some(resume)) if Stage.same(one = job.stage, other = Stage.Queued) =>
              registering {
                if scheduled.get().contains(job.id) then Right(count)
                else
                  for
                    _ <- queue.restore(job)
                    lease <- admission.lease()
                  yield
                    val _ = submitted(job, None, resume.principal, lease)
                    count
              }
            case _ =>
              for
                running <-
                  if Stage.same(one = job.stage, other = Stage.Queued) then
                    jobs.transition(job.id, expected = Stage.Queued, to = Stage.Running)
                  else Right(job)
                _ <- jobs.failed(
                  running.id,
                  Job.Progress("interrupted by a restart"),
                  NonEmptyVector.one(Job.Entry.interrupted)
                )
              yield Job.Count.total(Vector(count, Job.Count(1)))
        }
      )
    yield count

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

  sealed private trait Work extends SharedCapability:
    def job: Id[Job]
    def lease: Writes.Lease
    def process(
        worker: Worker,
        pictures: Ingest.Pictures^,
        enrichment: Ingest.Enrichment^,
        authority: Option[Ingest.Authority^]
    ): Either[Problems, Job]
  final private class Borrowed(val job: Id[Job], grant: Granted.LibraryWrite, val lease: Writes.Lease) extends Work:
    def process(
        worker: Worker,
        pictures: Ingest.Pictures^,
        enrichment: Ingest.Enrichment^,
        authority: Option[Ingest.Authority^]
    ): Either[Problems, Job] =
      worker.processing(job, pictures, enrichment)(using grant)
  final private class Recovered(val job: Id[Job], principal: Principal, val lease: Writes.Lease) extends Work:
    def process(
        worker: Worker,
        pictures: Ingest.Pictures^,
        enrichment: Ingest.Enrichment^,
        authority: Option[Ingest.Authority^]
    ): Either[Problems, Job] =
      authority match
        case None       => Left(NonEmptyVector.one(Ingest.Problem.Unrecoverable(job)))
        case Some(lent) => lent.writing(principal)(worker.processing(job, pictures, enrichment))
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

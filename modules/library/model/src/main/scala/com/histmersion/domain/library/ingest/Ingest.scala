package com.histmersion
package domain.library.ingest

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import domain.library.Citekey
import domain.library.sources.Patch
import domain.library.sources.Source
import domain.library.sources.SourceService
import kernel.Newtype
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.storage.Key

import io.github.iltotore.iron.constraint.any.Pure

import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

final case class Ingest(
    citekey: Citekey,
    force: Ingest.Force,
    acquireItem: Option[Ingest.Item],
    quality: Converter.Quality = Converter.Quality.Fast,
    metadata: Option[Patch.Metadata] = None
)

object Ingest:
  trait Enrichment extends SharedCapability:
    def stored(citekey: Citekey, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Option[Note]]

  object Enrichment:
    def none: Enrichment = new Enrichment:
      def stored(citekey: Citekey, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Option[Note]] =
        Right(None)

  trait Pictures extends SharedCapability:
    def stored(citekey: Citekey, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Option[Note]]

  object Pictures:
    def none: Pictures = new Pictures:
      def stored(citekey: Citekey, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Option[Note]] =
        Right(None)

  type Note = Note.T
  object Note extends Newtype[String, Pure]

  trait Completion:
    def stored(citekey: Citekey, item: Option[Item], job: Id[Job])(using Granted.LibraryWrite): Either[Problems, Unit]

  object Completion:
    def none: Completion = new Completion:
      def stored(citekey: Citekey, item: Option[Item], job: Id[Job])(using
          Granted.LibraryWrite
      ): Either[Problems, Unit] = Right(())

  trait Authority extends SharedCapability:
    def writing[C^, A](principal: Principal)(
        work: (Granted.LibraryWrite ?-> Either[Problems, A])^{C}
    ): Either[Problems, A]

  final case class Resume(
      original: Key,
      force: Force,
      quality: Converter.Quality,
      principal: Principal,
      metadata: Option[Patch.Metadata] = None
  ) derives CanEqual
  final case class Context(
      citekey: Citekey,
      sha256: Source.Sha256,
      acquireItem: Option[Item],
      resume: Option[Resume] = None
  ) derives CanEqual

  trait Details:
    def write(context: Context): Job.Detail
    def read(detail: Job.Detail): Option[Context]

  enum Force derives CanEqual:
    case Safe, Replace

  type Item = Item.T
  object Item extends Newtype[Int, Pure]

  type State = State.T
  object State extends Newtype[String, Pure]

  enum Problem extends KernelProblem derives CanEqual:
    case Empty
    case NoOriginal(citekey: Citekey)
    case TooLarge(size: Upload.Size, limit: Upload.Size)
    case Duplicate(sha256: Source.Sha256, holder: Citekey)
    case MissingItem(item: Item)
    case WrongItem(item: Item, state: State, wanted: State)
    case NoCorpus
    case OutsideCorpus
    case Unrecoverable(job: Id[Job])
    case WrongPrincipal

    def outcome: Outcome = this match
      case Empty | NoOriginal(_) | TooLarge(_, _) | OutsideCorpus => Outcome.Usage
      case Duplicate(_, _) | WrongItem(_, _, _)                   => Outcome.Conflict
      case MissingItem(_)                                         => Outcome.NotFound
      case NoCorpus | Unrecoverable(_)                            => Outcome.Unavailable
      case WrongPrincipal                                         => Outcome.Refused

  trait Corpus extends SharedCapability:
    def read(path: Corpus.Path): Either[Problems, Upload]

  object Corpus:
    type Path = Path.T
    object Path extends Newtype[String, Pure]

    def none: Corpus = new Corpus:
      def read(path: Path): Either[Problems, Upload] = Left(NonEmptyVector.one(Problem.NoCorpus))

  trait Queue extends SharedCapability:
    def publisher: Queue.Publication
    def prepare(asked: Ingest, upload: Upload, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Queue.Prepared]
    def publish(prepared: Queue.Prepared)(using Granted.LibraryWrite): Either[Problems, Job]
    def restore(job: Job): Either[Problems, Unit]
    def activate(job: Id[Job])(using Granted.LibraryWrite): Either[Problems, Unit]
    def enqueue(asked: Ingest, upload: Upload, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Job]
    def reocr(citekey: Citekey, quality: Converter.Quality, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Job]
    def context(job: Job): Option[Context]
    def pending(job: Id[Job]): Option[Queue.Pending]
    def take(job: Id[Job]): Option[Queue.Pending]

  object Queue:
    trait Publication:
      def publish(prepared: Prepared)(using Granted.LibraryWrite): Either[Problems, Job]

    final private class Publishing(jobs: JobService, items: Items, details: Details) extends Publication:
      def publish(prepared: Prepared)(using grant: Granted.LibraryWrite): Either[Problems, Job] =
        val work = prepared.pending
        for
          _ <- Either.cond(grant.principal == prepared.principal, (), NonEmptyVector.one(Ingest.Problem.WrongPrincipal))
          _ <- work.asked.acquireItem.fold[Either[Problems, Unit]](Right(()))(items.check)
          job <- jobs.create(
            kind = Job.Kind("ingest"),
            creator = work.creator,
            detail = Some(
              details.write(
                Ingest.Context(
                  work.asked.citekey,
                  work.original.sha256,
                  work.asked.acquireItem,
                  Some(
                    Resume(
                      work.original.key,
                      work.asked.force,
                      work.asked.quality,
                      prepared.principal,
                      work.asked.metadata
                    )
                  )
                )
              )
            )
          )
        yield job

    final case class Prepared(pending: Pending, principal: Principal)
    final case class Pending(asked: Ingest, original: Originals.Stored, creator: Creator)

    trait Items:
      def check(item: Ingest.Item): Either[Problems, Unit]

    def apply(
        sources: SourceService,
        originals: Originals,
        jobs: JobService,
        items: Items,
        limit: Upload.Size,
        details: Details
    ): Queue =
      Queued(sources, originals, jobs, items, limit, details, AtomicReference(Map.empty))

    final private class Queued(
        sources: SourceService,
        originals: Originals,
        jobs: JobService,
        items: Ingest.Queue.Items,
        limit: Upload.Size,
        details: Details,
        queued: AtomicReference[Map[Id[Job], Pending]]
    ) extends Ingest.Queue:
      def context(job: Job): Option[Ingest.Context] = job.detail.flatMap(details.read)

      def enqueue(asked: Ingest, upload: Upload, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Job] =
        for
          prepared <- prepare(asked, upload, creator)
          job <- publish(prepared)
          _ <- restore(job)
        yield job

      def prepare(asked: Ingest, upload: Upload, creator: Creator)(using
          grant: Granted.LibraryWrite
      ): Either[Problems, Prepared] =
        for
          _ <-
            if upload.bytes.size.empty then Left(NonEmptyVector.one(Ingest.Problem.Empty))
            else if upload.bytes.size.exceeds(limit) then
              Left(NonEmptyVector.one(Ingest.Problem.TooLarge(size = upload.bytes.size, limit = limit)))
            else Right(())
          _ <- asked.acquireItem.fold[Either[Problems, Unit]](Right(()))(items.check)
          sha256 <- originals.digest(upload)
          holders <- sources.holders(sha256)
          _ <- holders.headOption
            .filter(_ != asked.citekey)
            .filter(_ => asked.force == Ingest.Force.Safe)
            .fold[Either[Problems, Unit]](Right(()))(holder =>
              Left(NonEmptyVector.one(Ingest.Problem.Duplicate(sha256, holder)))
            )
          stored <- originals.store(upload, sha256)
        yield Prepared(Pending(asked, stored, creator), grant.principal)

      def publisher: Publication = Publishing(jobs, items, details)

      def publish(prepared: Prepared)(using Granted.LibraryWrite): Either[Problems, Job] = publisher.publish(prepared)

      def restore(job: Job): Either[Problems, Unit] =
        for
          context <- context(job).toRight(NonEmptyVector.one(Ingest.Problem.Unrecoverable(job.id)))
          resume <- context.resume.toRight(NonEmptyVector.one(Ingest.Problem.Unrecoverable(job.id)))
        yield
          val _ = queued.updateAndGet(
            _.updated(
              job.id,
              Pending(
                Ingest(context.citekey, resume.force, context.acquireItem, resume.quality, resume.metadata),
                Originals.Stored(resume.original, context.sha256),
                job.creator
              )
            )
          )

      def activate(job: Id[Job])(using grant: Granted.LibraryWrite): Either[Problems, Unit] =
        jobs.find(job).flatMap { found =>
          if !Stage.same(one = found.stage, other = Stage.Queued) then Right(())
          else
            for
              identity <- context(found)
                .flatMap(_.resume)
                .toRight(NonEmptyVector.one(Ingest.Problem.Unrecoverable(job)))
              _ <- Either.cond(
                identity.principal == grant.principal,
                (),
                NonEmptyVector.one(Ingest.Problem.WrongPrincipal)
              )
              _ <- restore(found)
            yield ()
        }

      def reocr(citekey: Citekey, quality: Converter.Quality, creator: Creator)(using
          Granted.LibraryWrite
      ): Either[Problems, Job] =
        for
          source <- sources.get(citekey)
          sha <- source.sha256.toRight(NonEmptyVector.one(Ingest.Problem.NoOriginal(source.citekey)))
          download <- originals.read(sha)
          file <- download.toRight(NonEmptyVector.one(Ingest.Problem.NoOriginal(source.citekey)))
          key <- Key.lift.parsed(file.name).left.map(_ => NonEmptyVector.one(Originals.Problem.InvalidName(file.name)))
          job <- jobs.create(
            kind = Job.Kind("reocr"),
            creator = creator,
            detail = Some(details.write(Ingest.Context(source.citekey, sha, None)))
          )
        yield
          val work =
            Pending(Ingest(source.citekey, Ingest.Force.Replace, None, quality), Originals.Stored(key, sha), creator)
          val _ = queued.updateAndGet(_.updated(job.id, work))
          job

      def pending(job: Id[Job]): Option[Pending] = queued.get().get(job)

      def take(job: Id[Job]): Option[Pending] = queued.getAndUpdate(_ - job).get(job)

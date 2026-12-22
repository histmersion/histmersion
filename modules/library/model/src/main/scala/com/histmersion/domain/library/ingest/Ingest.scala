package com.histmersion
package domain.library.ingest

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import domain.library.Citekey
import domain.library.sources.Patch
import domain.library.sources.Source
import domain.library.sources.SourceService
import kernel.Newtype
import util.jobs.{Job, JobService}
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

  final case class Context(citekey: Citekey, sha256: Source.Sha256, acquireItem: Option[Item]) derives CanEqual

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

    def outcome: Outcome = this match
      case Empty | NoOriginal(_) | TooLarge(_, _) | OutsideCorpus => Outcome.Usage
      case Duplicate(_, _) | WrongItem(_, _, _)                   => Outcome.Conflict
      case MissingItem(_)                                         => Outcome.NotFound
      case NoCorpus                                               => Outcome.Unavailable

  trait Corpus extends SharedCapability:
    def read(path: Corpus.Path): Either[Problems, Upload]

  object Corpus:
    type Path = Path.T
    object Path extends Newtype[String, Pure]

    def none: Corpus = new Corpus:
      def read(path: Path): Either[Problems, Upload] = Left(NonEmptyVector.one(Problem.NoCorpus))

  trait Queue extends SharedCapability:
    def enqueue(asked: Ingest, upload: Upload, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Job]
    def reocr(citekey: Citekey, quality: Converter.Quality, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Job]
    def context(job: Job): Option[Context]
    def pending(job: Id[Job]): Option[Queue.Pending]
    def take(job: Id[Job]): Option[Queue.Pending]

  object Queue:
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
          job <- jobs.create(
            kind = Job.Kind("ingest"),
            creator = creator,
            detail = Some(details.write(Ingest.Context(asked.citekey, sha256, asked.acquireItem)))
          )
        yield
          val _ = queued.updateAndGet(_.updated(job.id, Pending(asked, stored, creator)))
          job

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

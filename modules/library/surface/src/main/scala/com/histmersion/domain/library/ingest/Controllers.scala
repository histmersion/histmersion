package com.histmersion
package domain.library.ingest

import api.library.Citekey as WireCitekey
import api.library.ingest.Ingest as WireIngest
import api.library.sources.Source as WireSource
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.{Citekey, LibraryControllers, WritingControllers}
import domain.library.sources.{Patch, SourceService}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final class Controllers(sources: SourceService, originals: Originals, queue: Ingest.Queue, corpus: Ingest.Corpus)
    extends SharedCapability:
  import Controllers.*

  def local(asked: WireIngest.Local, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, WireIngest.Accepted] =
    for
      key <- Citekey.lift
        .parsed(asked.citekey)
        .left
        .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))
      document <- (asked.path, asked.base64) match
        case (Some(path), None)    => corpus.read(Ingest.Corpus.Path.lift.carried(path))
        case (None, Some(encoded)) =>
          WireIngest.Local.Base64
            .decoded(encoded)
            .toRight(NonEmptyVector.one(Problem.Malformed(Problem.Field.Base64)))
            .map(bytes => Upload(Upload.Name("upload.pdf"), Upload.Bytes.lift.carried(bytes)))
        case (None, None)       => Left(NonEmptyVector.one(Problem.Missing(Problem.Field.File)))
        case (Some(_), Some(_)) => Left(NonEmptyVector.one(Problem.Ambiguous))
      named = asked.filename.fold(document)(name => Upload(Upload.Name.lift.carried(name), document.bytes))
      described <- metadata(WireIngest.Described.of(asked))
      job <- queue.enqueue(
        asked = Ingest(
          citekey = key,
          force =
            if asked.force.contains(WireIngest.Force(literal = true)) then Ingest.Force.Replace else Ingest.Force.Safe,
          acquireItem = asked.acquireItem.map(Ingest.Item.lift.carried(_)),
          quality = converted(asked.quality),
          metadata = described
        ),
        upload = named,
        creator = creator
      )
    yield WireIngest.Accepted(
      jobId = WireIngest.JobId.lift.carried(job.id),
      citekey = WireCitekey.lift.carried(key),
      status = WireIngest.Status("queued"),
      sha256 = queue.context(job).map(_.sha256).map(WireIngest.Sha256.lift.carried(_))
    )

  def upload(
      citekey: Option[WireCitekey],
      filename: Option[WireIngest.Name],
      quality: Option[WireIngest.Quality],
      force: Option[WireIngest.Force],
      acquireItem: Option[WireIngest.Item],
      parts: Vector[WireIngest.Part],
      described: WireIngest.Described,
      creator: Creator
  )(using Granted.LibraryWrite): Either[Problems, WireIngest.Accepted] =
    for
      _ <- repeated(parts)
      metadata <- metadata(described)
      named <- citekey
        .orElse(value(parts, "citekey").map(WireCitekey.lift.carried(_)))
        .toRight(NonEmptyVector.one(Problem.Missing(Problem.Field.Citekey)))
      key <- Citekey.lift
        .parsed(named)
        .left
        .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))
      slow <- quality.fold(
        value(parts, "quality").fold[Either[Problems, WireIngest.Quality]](Right(WireIngest.Quality(literal = false)))(
          _.slow
        )
      )(Right(_))
      forced <- force.fold[Either[Problems, WireIngest.Force]](
        value(parts, "force").fold[Either[Problems, WireIngest.Force]](Right(WireIngest.Force(literal = false)))(
          _.forced
        )
      )(Right(_))
      item <- acquireItem.fold[Either[Problems, Option[WireIngest.Item]]](
        value(parts, "acquireItem").fold[Either[Problems, Option[WireIngest.Item]]](Right(None))(_.item.map(Some(_)))
      )(item => Right(Some(item)))
      file <- parts
        .find(_.name == WireIngest.Part.Name("file"))
        .toRight(NonEmptyVector.one(Problem.Missing(Problem.Field.File)))
      name = filename
        .orElse(value(parts, "filename").map(WireIngest.Name.lift.carried(_)))
        .orElse(file.filename)
        .getOrElse(WireIngest.Name("upload.pdf"))
      job <- queue.enqueue(
        asked = Ingest(
          citekey = key,
          force = if forced == WireIngest.Force(literal = true) then Ingest.Force.Replace else Ingest.Force.Safe,
          acquireItem = item.map(Ingest.Item.lift.carried(_)),
          quality = converted(Some(slow)),
          metadata = metadata
        ),
        upload = Upload(Upload.Name.lift.carried(name), Upload.Bytes.lift.carried(file.bytes)),
        creator = creator
      )
    yield WireIngest.Accepted(
      jobId = WireIngest.JobId.lift.carried(job.id),
      citekey = WireCitekey.lift.carried(key),
      status = WireIngest.Status("queued"),
      sha256 = queue.context(job).map(_.sha256).map(WireIngest.Sha256.lift.carried(_))
    )

  def reocr(citekey: WireCitekey, quality: Option[WireIngest.Quality], creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, WireIngest.Accepted] =
    for
      key <- Citekey.lift
        .parsed(citekey)
        .left
        .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))
      source <- sources.get(key)
      job <- queue.reocr(
        source.citekey,
        converted(quality),
        creator
      )
    yield WireIngest.Accepted(
      WireIngest.JobId.lift.carried(job.id),
      WireCitekey.lift.carried(source.citekey),
      WireIngest.Status("queued"),
      queue.context(job).map(_.sha256).map(WireIngest.Sha256.lift.carried(_))
    )

  def original(
      citekey: WireCitekey
  ): Either[Problems, (WireIngest.Bytes, WireIngest.Disposition, WireIngest.MediaType)] =
    for
      key <- Citekey.lift
        .parsed(citekey)
        .left
        .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))
      source <- sources.get(key)
      sha256 <- source.sha256.toRight(NonEmptyVector.one(Originals.Problem.Missing(source.citekey)))
      found <- originals.read(sha256)
      file <- found.toRight(NonEmptyVector.one(Originals.Problem.Missing(source.citekey)))
    yield (
      WireIngest.Bytes.lift.carried(file.bytes),
      WireIngest.Disposition.lift.carried(
        Text.of(s"""attachment; filename="${source.citekey.shown}.${file.name.extension.shown}"""")
      ),
      WireIngest.MediaType.forExtension(WireIngest.Name.lift.carried(file.name.extension))
    )

object Controllers:
  enum Problem extends KernelProblem derives CanEqual:
    case Missing(field: Problem.Field)
    case Malformed(field: Problem.Field)
    case Repeated
    case Ambiguous
    def outcome: Outcome = Outcome.Usage

  object Problem:
    enum Field derives CanEqual:
      case Citekey, File, Quality, Force, AcquireItem, Base64

  private def metadata(described: WireIngest.Described): Either[Problems, Option[Patch.Metadata]] =
    if described.title.isEmpty && described.authors.isEmpty && described.year.isEmpty && described.doi.isEmpty &&
      described.provenance.isEmpty
    then Right(None)
    else
      WritingControllers
        .domain(
          WireSource.Patch(
            metadata = Some(
              WireSource.Patch.Metadata(
                title = described.title.map(Some(_)),
                authors = Option.when(described.authors.nonEmpty)(Some(described.authors)),
                year = described.year.map(Some(_)),
                venue = None,
                doi = described.doi.map(Some(_)),
                status = None,
                provenance = described.provenance.map(Some(_)),
                calibreId = None,
                clear = None
              )
            ),
            summary = None,
            body = None,
            notes = None,
            topics = None,
            regions = None,
            period = None,
            tags = None,
            findings = None,
            edges = None,
            ifUpdatedAt = None,
            createdBy = None,
            via = None
          )
        )
        .map(patch => Some(patch.metadata))

  private def converted(quality: Option[WireIngest.Quality]): Converter.Quality =
    if quality.contains(WireIngest.Quality(literal = true)) then Converter.Quality.High else Converter.Quality.Fast

  private def repeated(parts: Vector[WireIngest.Part]): Either[Problems, Unit] =
    if parts.map(_.name).distinct.size < parts.size then Left(NonEmptyVector.one(Problem.Repeated))
    else Right(())

  private def value(parts: Vector[WireIngest.Part], field: String): Option[Text] =
    parts.find(_.name.shown == field).map(part => Text.lift.carried(WireIngest.Text.of(part.bytes)))

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[Controllers] def of(text: String): Text = carry(text)
    extension (text: Text)
      def forced: Either[Problems, WireIngest.Force] = unwrap(text).trim.toBooleanOption match
        case Some(value) => Right(WireIngest.Force.lift.carried(Flag.of(value)))
        case None        => Left(NonEmptyVector.one(Problem.Malformed(Problem.Field.Force)))
      def slow: Either[Problems, WireIngest.Quality] = unwrap(text).trim.toBooleanOption match
        case Some(value) => Right(WireIngest.Quality.lift.carried(Flag.of(value)))
        case None        => Left(NonEmptyVector.one(Problem.Malformed(Problem.Field.Quality)))
      def item: Either[Problems, WireIngest.Item] = unwrap(text).trim.toIntOption match
        case Some(value) => Right(WireIngest.Item.lift.carried(Number.of(value)))
        case None        => Left(NonEmptyVector.one(Problem.Malformed(Problem.Field.AcquireItem)))

  private type Flag = Flag.T
  private object Flag extends Newtype[Boolean, Pure]:
    private[Controllers] def of(value: Boolean): Flag = carry(value)
  private type Number = Number.T
  private object Number extends Newtype[Int, Pure]:
    private[Controllers] def of(value: Int): Number = carry(value)

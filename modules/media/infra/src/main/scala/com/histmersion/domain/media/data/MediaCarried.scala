package com.histmersion
package domain.media.data

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.media.MediaExchange
import domain.media.assets.AssetsCarried
import domain.media.links.{AssetLinksCarried, MediaReferences}
import domain.media.stored.exchange.{AssetLine, AssetLinkLine, DisplayLine, PictureLine}
import kernel.Newtype
import util.data.exchange.{Bundle, Carried, Entry, Kind, MergePlanner, MergeRule, PlanRules, PlanRun}
import util.data.registry.Contribution
import util.database.SharedTransactor
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import io.github.iltotore.iron.constraint.any.Pure

import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec
import scala.util.Try

final class MediaCarried(
    reader: MediaCarried.Reader,
    media: MediaExchange,
    references: MediaReferences.Exchange,
    pageSize: Bundle.PageSize,
    chunk: Bundle.Chunk,
    codec: Bundle.Codec
) extends Carried.Planned:
  import MediaCarried.{Count, Text}

  def owner: Contribution.Owner = MediaProtocol.contribution.owner
  def entries: Vector[Entry] = MediaProtocol.contribution.carried

  def detached(request: MergePlanner.Request): Either[Problems, PlanRules.Detached] = reader.snapshot {
    def gather(entry: Entry.Name): Either[Problems, Vector[Bundle.Row]] =
      @tailrec def next(
          after: Option[Id[Record]],
          done: List[Vector[Bundle.Row]]
      ): Either[Problems, Vector[Bundle.Row]] =
        val selected = if entry == Kind.Asset.entry then
          media
            .figures(Bundle.Scope(None), after, pageSize)
            .flatMap(values => AssetsCarried(references).rows(values))
        else
          media
            .links(Bundle.Scope(None), after, pageSize)
            .flatMap(values => traverse(values)(AssetLinksCarried(references).row))
        selected match
          case Left(problems) => Left(problems)
          case Right(rows)    =>
            if rows.size < Count.page(pageSize) then Right((rows :: done).reverseIterator.flatten.toVector)
            else
              Text.uid(rows.lastOption.map(_.cursor)) match
                case Left(problems) => Left(problems)
                case Right(cursor)  => next(cursor, rows :: done)
      next(None, Nil)
    for
      figures <- gather(Kind.Asset.entry)
      links <- gather(Kind.AssetLink.entry)
    yield MediaCarried.Captured(figures = figures, links = links)
  }

  def materialized(request: MergePlanner.Request, detached: PlanRules.Detached): Either[Problems, PlanRun] =
    detached match
      case captured: MediaCarried.Captured =>
        val encoding = MediaPlanning(codec)
        def read[A: JsonValueCodec](name: Entry.Name): Either[Problems, Vector[A]] =
          traverse(request.entries.filter(_.name == name).zipWithIndex) { (entry, index) =>
            for
              line <- Count.line(index + 1)
              _ <- checked(entries.find(_.name == name).get, entry.payload, line)
              _ <- codec.checked(entries.find(_.name == name).get, entry.payload, line)
              value <-
                try Right(readFromString[A](Text.raw(entry.payload)))
                catch case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(name, line)))
            yield value
          }
        for
          incoming <- read[AssetLine](Kind.Asset.entry)
          incomingLinks <- read[AssetLinkLine](Kind.AssetLink.entry)
          local <- traverse(captured.figures)(row => encoding.figure(readFromString[AssetLine](Text.raw(row.payload))))
          foreign <- traverse(incoming)(encoding.figure)
          localLinks <- traverse(captured.links) { row =>
            val value = readFromString[AssetLinkLine](Text.raw(row.payload))
            encoding.link(value, local.find(_.value.uid == value.assetUid).map(_.value.source))
          }
          foreignLinks <- traverse(incomingLinks)(value =>
            encoding.link(value, foreign.find(_.value.uid == value.assetUid).map(_.value.source))
          )
          passed <- traverse(
            request.entries.filter(entry => MediaCarried.passed(entry.name)).zipWithIndex
          ) { (entry, index) =>
            for
              line <- Count.line(index + 1)
              _ <- checked(entries.find(_.name == entry.name).get, entry.payload, line)
            yield entry
          }
        yield PlanRun.Passing(
          MediaPlan(
            MediaPlan.Sides(left = local, right = foreign),
            MediaPlan.Sides(left = localLinks, right = foreignLinks),
            encoding
          ),
          passed
        )
      case _ => Left(NonEmptyVector.one(MergeRule.Set.Refused.UnexpectedSnapshot))

  def page(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    if entry == MediaCarried.displays then displayed(scope, after, size) else records(entry, scope, after, size)

  private def displayed(
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    Text.display(after).flatMap(_ => reader.snapshot(media.displays)).map { values =>
      val rows = values
        .map(DisplayLine.of)
        .filter(line => Bundle.Time.newer(line, Bundle.Time.lift.carried(line.createdAt), scope.since).nonEmpty)
        .map(line => Bundle.Row(Text.cursor(line), Text.payload(writeToString(line)), Vector.empty))
        .filter(row => after.forall(Bundle.Cursor.codepoint.lt(_, row.cursor)))
        .sortWith((one, other) => Bundle.Cursor.codepoint.lt(one.cursor, other.cursor))
      val selected = Bundle.PageSize.first(size, rows)
      Bundle.Page(selected, selected.lastOption.map(_.cursor).filter(_ => selected.size == Count.page(size)))
    }

  private def records(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    Text.uid(after).flatMap { cursor =>
      reader.snapshot {
        val found = if entry == Kind.Asset.entry then
          media.figures(scope, cursor, size).flatMap(values => AssetsCarried(references).rows(values))
        else if entry == Kind.AssetLink.entry then
          media.links(scope, cursor, size).flatMap(values => traverse(values)(AssetLinksCarried(references).row))
        else if entry == PictureLine.entry then
          media
            .pictures(scope, cursor, size)
            .flatMap(values =>
              traverse(values)(value =>
                PictureLine
                  .of(value)
                  .map(line =>
                    Bundle.Row(
                      Text.cursor(value.mark.uid),
                      Text.payload(writeToString(line)),
                      Vector(Bundle.Blob(value.sha256, value.bytes))
                    )
                  )
              )
            )
        else Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry)))
        found.map(rows => Bundle.Page(rows, rows.lastOption.map(_.cursor).filter(_ => rows.size == Count.page(size))))
      }
    }

  def metadata(scope: Bundle.Scope): Either[Problems, Carried.Metadata] =
    var latest = Option.empty[Bundle.Time]
    var result: Either[Problems, Unit] = Right(())
    entries.foreach { entry =>
      var after = Option.empty[Bundle.Cursor]
      var ended = false
      while !ended && result.isRight do
        result = page(entry.name, scope, after, pageSize).map { found =>
          found.rows.foreach { row =>
            val at = if entry.name == Kind.Asset.entry then readFromString[AssetLine](Text.raw(row.payload)).updatedAt
            else if entry.name == PictureLine.entry then readFromString[PictureLine](Text.raw(row.payload)).updatedAt
            else if entry.name == MediaCarried.displays then
              Bundle.Time.lift.carried(readFromString[DisplayLine](Text.raw(row.payload)).createdAt)
            else readFromString[AssetLinkLine](Text.raw(row.payload)).updatedAt
            latest = (latest.toVector :+ at).maxOption
          }
          after = found.next
          ended = found.next.isEmpty
        }
    }
    result.map(_ => Carried.Metadata(latest, None))

  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
    try
      if entry.name == Kind.Asset.entry then
        val value = readFromString[AssetLine](Text.raw(payload))
        value
          .checked(line)
          .map(_ =>
            Bundle.References(
              Some(Bundle.Uid.lift.carried(value.uid)),
              Vector(Bundle.Uid.lift.carried(value.sourceUid)),
              Vector(value.sha256)
            )
          )
      else if entry.name == Kind.AssetLink.entry then
        val value = readFromString[AssetLinkLine](Text.raw(payload))
        value
          .checked(line)
          .map(_ =>
            Bundle.References(
              Some(Bundle.Uid.lift.carried(value.uid)),
              (Vector(value.assetUid) ++ value.targetUid).map(Bundle.Uid.lift.carried(_)),
              Vector.empty
            )
          )
      else if entry.name == PictureLine.entry then
        val value = readFromString[PictureLine](Text.raw(payload))
        Either.cond(
          value.creator.creator.nonEmpty && value.kind.forall(_.model.nonEmpty),
          Bundle.References(None, Vector.empty, Vector(value.sha256)),
          NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line))
        )
      else if entry.name == MediaCarried.displays then
        Either.cond(
          readFromString[DisplayLine](Text.raw(payload)).model.nonEmpty,
          Bundle.References(None, Vector.empty, Vector.empty),
          NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line))
        )
      else Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry.name)))
    catch case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))

  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, Option[A]] =
    reader.snapshot(media.bytes(blob, MediaExchange.Offset.start, chunk)).flatMap {
      case None        => Right(None)
      case Some(first) =>
        val input = new Bundle.Input:
          private val position: AtomicReference[(MediaExchange.Offset, Option[Vector[Byte]])] =
            AtomicReference((MediaExchange.Offset.start, Option(first)))
          def next(): Either[Problems, Option[Bundle.Part]] =
            val (offset, pending) = position.get()
            val found = pending match
              case Some(bytes) => Right(Some(bytes))
              case None        => reader.snapshot(media.bytes(blob, offset, chunk))
            found.flatMap {
              case None                         => Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
              case Some(bytes) if bytes.isEmpty => Right(None)
              case Some(bytes)                  =>
                position.set((MediaExchange.Offset.advanced(offset, bytes), None))
                Right(Some(Bundle.Part.from(bytes)))
            }
        work(input).map(Some(_))
    }

  private def traverse[A, B](values: Vector[A])(read: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    val found = values.map(read)
    NonEmptyVector.from(found.flatMap(_.left.toOption.toVector.flatMap(_.toVector))).toLeft(found.flatMap(_.toOption))

object MediaCarried:
  final private case class Captured(figures: Vector[Bundle.Row], links: Vector[Bundle.Row]) extends PlanRules.Detached

  def displays: Entry.Name = Entry.Name("entities/media-links.ndjson")
  def passed(name: Entry.Name): Boolean = name == PictureLine.entry || name == displays

  trait Reader:
    def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A]

  final class Database(transactor: Transactor, shared: SharedTransactor) extends Reader:
    def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A] = shared.readOnly(transactor.read(work))

  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def cursor(uid: Id[Record]): Bundle.Cursor = Bundle.Cursor.lift.carried(carry(uid.toString))
    def cursor(line: DisplayLine): Bundle.Cursor = Bundle.Cursor.lift.carried(payload(writeToString(line)))
    def display(after: Option[Bundle.Cursor]): Either[Problems, Unit] = after match
      case None        => Right(())
      case Some(value) =>
        try
          Either.cond(
            readFromString[DisplayLine](unwrap(lift.carried(value))).model.nonEmpty,
            (),
            NonEmptyVector.one(Bundle.Refused.InvalidPage)
          )
        catch case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
    def uid(after: Option[Bundle.Cursor]): Either[Problems, Option[Id[Record]]] = after match
      case None        => Right(None)
      case Some(value) =>
        Try(UUID.fromString(unwrap(lift.carried(value)))).toOption
          .map(Id.of[Record])
          .map(Some(_))
          .toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))

  private object Count extends Newtype[Int, Pure]:
    def line(value: Int): Either[Problems, Bundle.File.Lines] =
      Bundle.File.Lines.lift.parsed(carry(value)).left.map(_ => NonEmptyVector.one(Bundle.Refused.InvalidPage))
    def page(value: Bundle.PageSize): Int = unwrap(lift.carried(value))

package com.histmersion
package domain.media.data

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.media.MediaExchange
import domain.media.assets.AssetsCarried
import domain.media.links.{AssetLinksCarried, MediaReferences}
import domain.media.stored.exchange.{AssetLine, AssetLinkLine}
import kernel.Newtype
import util.data.exchange.{Bundle, Carried, Entry, Kind}
import util.data.registry.Contribution
import util.database.SharedTransactor
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import io.github.iltotore.iron.constraint.any.Pure

import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

import scala.util.Try

final class MediaCarried(
    reader: MediaCarried.Reader,
    media: MediaExchange,
    references: MediaReferences.Exchange,
    pageSize: Bundle.PageSize,
    chunk: Bundle.Chunk
) extends Carried:
  import MediaCarried.{Count, Text}

  def owner: Contribution.Owner = MediaProtocol.contribution.owner
  def entries: Vector[Entry] = MediaProtocol.contribution.carried

  def page(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    Text.uid(after).flatMap { cursor =>
      reader.snapshot {
        val found = if entry == Kind.Asset.entry then
          media.figures(scope, cursor, size).flatMap(values => traverse(values)(AssetsCarried(references).row))
        else if entry == Kind.AssetLink.entry then
          media.links(scope, cursor, size).flatMap(values => traverse(values)(AssetLinksCarried(references).row))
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
      else Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry.name)))
    catch case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))

  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, Option[A]] =
    reader.snapshot(media.bytes(blob, MediaExchange.Offset.start, chunk)).flatMap {
      case None        => Right(None)
      case Some(first) =>
        val input = new Bundle.Input:
          private val position: AtomicReference[(MediaExchange.Offset, Option[Vector[Byte]])] =
            AtomicReference((MediaExchange.Offset.start, Option(first)))
          def next(): Either[Problems, Option[Vector[Byte]]] =
            val (offset, pending) = position.get()
            val found = pending match
              case Some(bytes) => Right(Some(bytes))
              case None        => reader.snapshot(media.bytes(blob, offset, chunk))
            found.flatMap {
              case None                         => Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
              case Some(bytes) if bytes.isEmpty => Right(None)
              case Some(bytes)                  =>
                position.set((MediaExchange.Offset.advanced(offset, bytes), None))
                Right(Some(bytes))
            }
        work(input).map(Some(_))
    }

  private def traverse[A, B](values: Vector[A])(read: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    val found = values.map(read)
    NonEmptyVector.from(found.flatMap(_.left.toOption.toVector.flatMap(_.toVector))).toLeft(found.flatMap(_.toOption))

object MediaCarried:
  trait Reader:
    def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A]

  final class Database(transactor: Transactor, shared: SharedTransactor) extends Reader:
    def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A] = shared.readOnly(transactor.read(work))

  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def uid(after: Option[Bundle.Cursor]): Either[Problems, Option[Id[Record]]] = after match
      case None        => Right(None)
      case Some(value) =>
        Try(UUID.fromString(unwrap(lift.carried(value)))).toOption
          .map(Id.of[Record])
          .map(Some(_))
          .toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))

  private object Count extends Newtype[Int, Pure]:
    def page(value: Bundle.PageSize): Int = unwrap(lift.carried(value))

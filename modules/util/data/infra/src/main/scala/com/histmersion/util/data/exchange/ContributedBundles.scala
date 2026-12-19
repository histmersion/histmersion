package com.histmersion
package util.data.exchange

import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.registry.{Contribution, Registry}
import util.database.Schema
import util.identity.OriginService
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.security.MessageDigest

final class ContributedBundles[C^](
    registry: Registry,
    bindings: Vector[Carried^{C}],
    origins: OriginService,
    schema: Schema.Version,
    codec: Bundle.Codec,
    pageSize: Bundle.PageSize
) extends Bundle.Source:
  def entries: Vector[(Contribution.Owner, Entry)] = registry.carried

  private def binding[A](name: Entry.Name)(work: Carried^{C} => Either[Problems, A]): Either[Problems, A] =
    entries.find(_._2.name == name) match
      case None                 => refused(Bundle.Refused.UnexpectedEntry(name))
      case Some((owner, entry)) =>
        val index = bindings.indexWhere(_.owner == owner)
        if index < 0 || bindings.count(_.owner == owner) != 1 || !bindings(index).entries.contains(entry) then
          refused(Bundle.Refused.MissingBinding(owner, name))
        else work(bindings(index))

  def metadata(scope: Bundle.Scope): Either[Problems, Bundle.Metadata] = gathered(None, scope)

  private def gathered(expected: Option[Bundle.Metadata], scope: Bundle.Scope): Either[Problems, Bundle.Metadata] =
    for
      _ <- entries.foldLeft[Either[Problems, Unit]](Right(()))((done, entry) =>
        done.flatMap(_ => binding(entry._2.name)(_ => Right(())))
      )
      origin <- origins.here()
      parts <- bindings.foldLeft[Either[Problems, Vector[Carried.Metadata]]](Right(Vector.empty))((done, part) =>
        done.flatMap(found =>
          (expected match
            case None        => part.metadata(scope)
            case Some(known) => part.recheck(scope, Carried.Metadata(known.asOf, Some(known.reference)))
          ).map(found :+ _)
        )
      )
    yield Bundle.Metadata(
      schema,
      Bundle.Instance(origin.id, origin.label),
      parts.flatMap(_.asOf).maxOption,
      parts
        .flatMap(_.reference)
        .headOption
        .getOrElse(
          Bundle.Reference(
            places = Bundle.Reference.Count(0),
            placesDigest = None,
            periods = Bundle.Reference.Count(0),
            periodsDigest = None
          )
        )
    )

  def page(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    binding(entry)(_.page(entry, scope, after, size))

  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
    binding(entry.name)(_.checked(entry, payload, line))

  def consistent(scope: Bundle.Scope, expected: Bundle.Metadata, files: Vector[Bundle.File]): Either[Problems, Unit] =
    gathered(Some(expected), scope).flatMap { current =>
      if current != expected then refused(Bundle.Refused.ConcurrentSnapshot)
      else files.foldLeft[Either[Problems, Unit]](Right(()))((done, file) => done.flatMap(_ => unchanged(file, scope)))
    }

  private def unchanged(file: Bundle.File, scope: Bundle.Scope): Either[Problems, Unit] =
    val hash = MessageDigest.getInstance("SHA-256")
    var count = 0
    var after = Option.empty[Bundle.Cursor]
    var ended = false
    var result: Either[Problems, Unit] = Right(())
    while !ended && result.isRight do
      result = page(file.path, scope, after, pageSize).flatMap { page =>
        if page.rows.isEmpty && page.next.nonEmpty || page.next.exists(next =>
            !page.rows.lastOption.exists(_.cursor == next)
          )
        then refused(Bundle.Refused.InvalidPage)
        else
          page.rows
            .foldLeft[Either[Problems, Unit]](Right(()))((done, row) =>
              done.flatMap { _ =>
                if after.exists(previous => !Bundle.Cursor.codepoint.lt(previous, row.cursor)) then
                  refused(Bundle.Refused.InvalidPage)
                else
                  count += 1
                  codec
                    .stamped(entries.find(_._2.name == file.path).get._2, row.payload, Bundle.File.Lines.of(count))
                    .map { payload =>
                      BundleEncoding.feed(hash, codec.bytes(payload))
                      after = Some(row.cursor)
                    }
              }
            )
            .map { _ => ended = page.next.isEmpty }
      }
    result.flatMap { _ =>
      val actual = Bundle.Digest.lift.parsed(ContributedBundles.Hex.of(hash.digest())).toOption
      if actual.contains(file.sha256) && Bundle.File.Lines.of(count) == file.lines then Right(())
      else refused(Bundle.Refused.ConcurrentSnapshot)
    }

  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
    var index = 0
    var result: Either[Problems, Option[A]] = Right(None)
    while index < bindings.size && result.toOption.exists(_.isEmpty) do
      result = bindings(index).blob(blob)(work)
      index += 1
    result.flatMap(_.toRight(NonEmptyVector.one(Bundle.Refused.MissingBlob(blob.sha256))))

  private def refused[A](problem: Bundle.Refused): Either[Problems, A] = Left(NonEmptyVector.one(problem))

object ContributedBundles:
  private object Hex extends Newtype[String, Pure]:
    def of(bytes: Array[Byte]): T = carry(bytes.iterator.map(byte => f"${byte & 255}%02x").mkString)

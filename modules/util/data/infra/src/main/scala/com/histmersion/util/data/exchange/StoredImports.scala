package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.registry.Registry
import util.nonempty.NonEmptyVector
import util.storage.{Content, Files, Key}

import io.github.iltotore.iron.constraint.any.Pure

final class StoredImports[C^](
    preparations: Vector[ImportBindings.Preparation^{C}],
    files: Files,
    chunk: Bundle.Chunk,
    registry: Registry
) extends ImportBindings.Staging:
  def staged[A](plan: MergePlanner.Result, creator: Creator, blobs: ImportBindings.Blobs^)(
      work: (ImportBindings.Prepared^ -> Either[Problems, A])^
  )(using Granted.SettingsWrite): Either[Problems, A] =
    preparations
      .foldLeft[Either[Problems, Vector[ImportBindings.Batch]]](Right(Vector.empty)) { (done, preparation) =>
        done.flatMap(batches => preparation.prepare(plan, creator, blobs).map(batches :+ _))
      }
      .flatMap { batches =>
        val present = plan.preview.map(_.name).distinct
        val unknown = present.find(name => !registry.carried.exists(_._2.name == name))
        val missing =
          registry.carried.find((owner, entry) => present.contains(entry.name) && batches.count(_.owner == owner) != 1)
        val wrong = batches.find(batch =>
          !registry.owners.contains(batch.owner) || batch.entries
            .exists(entry => !registry.carried.contains(batch.owner -> entry))
        )
        for
          _ <- unknown.map(name => NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(name))).toLeft(())
          _ <- missing
            .map((owner, entry) => NonEmptyVector.one(Bundle.Refused.MissingBinding(owner, entry.name)))
            .toLeft(())
          _ <- wrong.map(_ => NonEmptyVector.one(Bundle.Refused.InvalidPage)).toLeft(())
          result <- reserved(batches, blobs)(work)
        yield result
      }

  private def reserved[A](batches: Vector[ImportBindings.Batch], blobs: ImportBindings.Blobs^)(
      work: (ImportBindings.Prepared^ -> Either[Problems, A])^
  ): Either[Problems, A] =
    files.reservations {
      val reservations = summon[Files.Reservations]
      val originals = batches.flatMap(_.originals).distinct
      if originals.exists(original =>
          original.root != files.path(Key.Root) ||
            originals.exists(other => other.key == original.key && other != original)
        )
      then Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
      else
        originals
          .foldLeft[Either[Problems, Unit]](Right(())) { (done, original) =>
            done.flatMap { _ =>
              if files.exists(original.key) then verified(original.key, original.blob)
              else
                blobs
                  .blob(original.blob) { input =>
                    val chunks = new Files.Chunks:
                      def next(): Either[Problems, Option[Content]] =
                        input.next().map(_.map(part => Content.from(Bundle.Part.content(part))))
                    reservations.stage(key = original.key, pending = original.pending, chunks)
                  }
                  .flatMap(_ => verified(original.pending, original.blob))
            }
          }
          .flatMap(_ => reservations.publish())
          .flatMap(_ => work(StoredImports.DatabaseWrites(batches, registry.importSteps, blobs)))
    }

  private def verified(key: Key, blob: Bundle.Blob): Either[Problems, Unit] =
    for
      stat <- files.stat(key)
      _ <-
        if stat.exists(value => StoredImports.Number.count(value.size) == StoredImports.Number.size(blob.bytes)) then
          Right(())
        else Left(NonEmptyVector.one(Bundle.Refused.Truncated))
      digest <- files.sha256(key, StoredImports.Number.chunk(chunk))
      _ <-
        if Bundle.Digest.lift.parsed(digest).toOption.contains(blob.sha256) then Right(())
        else Left(NonEmptyVector.one(Bundle.Refused.Checksum(Entry.Name.lift.carried(key))))
    yield ()

object StoredImports:
  private object Number extends Newtype[Long, Pure]:
    def count(value: Files.Count): Long = unwrap(lift.carried(value))
    def size(value: Bundle.Bytes): Long = unwrap(lift.carried(value))
    def chunk(value: Bundle.Chunk): Files.Count = Files.Count.lift.carried(carry(Bundle.Chunk.count(value).toLong))

  final private class DatabaseWrites(
      batches: Vector[ImportBindings.Batch],
      registered: Vector[Registry.Import],
      opened: ImportBindings.Blobs^
  ) extends ImportBindings.Prepared:
    def blobs: Report.Count = Report.Count.of(batches.flatMap(_.blobs).toSet.size)
    def write[W^](writers: Vector[ImportBindings.Writer^{W}], creator: Creator, modes: ImportBindings.Modes)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      val bound = writers.map(_.owner)
      batches.find(batch => bound.count(_ == batch.owner) != 1) match
        case Some(unbound) =>
          Left(
            NonEmptyVector.one(
              Bundle.Refused.MissingBinding(
                unbound.owner,
                unbound.entries.headOption.fold(Kind.Source.entry)(_.name)
              )
            )
          )
        case None =>
          val steps = registered.filter(dispatch => batches.exists(_.owner == dispatch.owner))
          steps.foldLeft[Either[Problems, Unit]](Right(())) { (done, dispatch) =>
            writers.foldLeft(done.flatMap(_ => modes.set(dispatch.step.stage))) { (written, writer) =>
              if writer.owner != dispatch.owner then written
              else
                batches.filter(_.owner == dispatch.owner).foldLeft(written) { (completed, batch) =>
                  completed.flatMap(_ => writer.write(batch, dispatch, creator, opened))
                }
            }
          }

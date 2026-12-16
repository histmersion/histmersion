package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.storage.{Content, Files, Key}

import io.github.iltotore.iron.constraint.any.Pure

final class StoredImports[C^](
    preparations: Vector[ImportBindings.Preparation^{C}],
    files: Files,
    chunk: Bundle.Chunk
) extends ImportBindings.Staging:
  def staged[A](plan: MergePlanner.Result, creator: Creator, blobs: ImportBindings.Blobs^)(
      work: (ImportBindings.Prepared^ -> Either[Problems, A])^
  )(using Granted.SettingsWrite): Either[Problems, A] =
    preparations
      .foldLeft[Either[Problems, Vector[ImportBindings.Batch]]](Right(Vector.empty)) { (done, preparation) =>
        done.flatMap(batches => preparation.prepare(plan, creator, blobs).map(batches :+ _))
      }
      .flatMap { batches =>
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
                          def next(): Either[Problems, Option[Content]] = input.next().map(_.map(Content.ofVector))
                        reservations.stage(original.key, original.pending, chunks)
                      }
                      .flatMap(_ => verified(original.pending, original.blob))
                }
              }
              .flatMap(_ => reservations.publish())
              .flatMap(_ => work(StoredImports.DatabaseWrites(batches)))
        }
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

  final private class DatabaseWrites(batches: Vector[ImportBindings.Batch]) extends ImportBindings.Prepared:
    def write[W^](writers: Vector[ImportBindings.Writer^{W}], creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      val bound = writers.map(_.owner)
      batches.find(batch => !bound.contains(batch.owner)) match
        case Some(unbound) =>
          Left(NonEmptyVector.one(Bundle.Refused.MissingBinding(unbound.owner, Kind.Source.entry)))
        case None =>
          writers.foldLeft[Either[Problems, Unit]](Right(())) { (done, writer) =>
            batches
              .filter(_.owner == writer.owner)
              .foldLeft(done)((written, batch) => written.flatMap(_ => writer.write(batch, creator)))
          }

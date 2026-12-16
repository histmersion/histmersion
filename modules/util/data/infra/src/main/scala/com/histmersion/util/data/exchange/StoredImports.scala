package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector
import util.storage.Files

final class StoredImports[C^](
    preparations: Vector[ImportBindings.Preparation^{C}],
    files: Files
) extends ImportBindings.Staging:
  def staged[A](plan: MergePlanner.Result, creator: Creator)(
      work: (ImportBindings.Prepared^ -> Either[Problems, A])^
  )(using Granted.SettingsWrite): Either[Problems, A] =
    preparations
      .foldLeft[Either[Problems, Vector[ImportBindings.Batch]]](Right(Vector.empty)) { (done, preparation) =>
        done.flatMap(batches => preparation.prepare(plan, creator).map(batches :+ _))
      }
      .flatMap { batches =>
        files.reservations {
          summon[Files.Reservations].publish().flatMap { _ =>
            work(StoredImports.DatabaseWrites(batches))
          }
        }
      }

object StoredImports:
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

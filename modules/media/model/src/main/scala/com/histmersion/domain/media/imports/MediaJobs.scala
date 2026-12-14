package com.histmersion
package domain.media.imports

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.media.assets.Asset
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class MediaJobs(imports: ImportService, collections: MediaJobs.Collections^, targets: MediaJobs.Targets^)
    extends SharedCapability:
  import MediaJobs.*

  def run(request: Request, control: Control)(using Granted.MediaWrite): Either[Problems, Outcome] =
    for
      snapshot <- targets.snapshot(request.query)
      selected <- imports.targets(snapshot.candidates, request.query)
      outcome <- resume(Cursor(request, snapshot.context, selected, Vector.empty), control)
    yield outcome

  def resume(cursor: Cursor, control: Control)(using Granted.MediaWrite): Either[Problems, Outcome] =
    @tailrec def walk(
        remaining: Vector[ImportTarget],
        parts: Vector[CollectionImport.Report]
    ): Either[Problems, Outcome] =
      if remaining.isEmpty then Right(Outcome.Finished(Report(parts)))
      else
        control.stop match
          case Some(Stop.Pause)  => Right(Outcome.Paused(Cursor(cursor.request, cursor.context, remaining, parts)))
          case Some(Stop.Cancel) => Right(Outcome.Cancelled(Report(parts)))
          case None              =>
            val batch = Batch.take(cursor.request.batch, remaining)
            collections.part(
              cursor.request.query.provider,
              batch,
              cursor.context,
              cursor.request.dryRun,
              cursor.request.query.refresh,
              cursor.request.creator
            ) match
              case Left(problems) => Left(problems)
              case Right(report)  =>
                val next = parts :+ report
                control.progress(Report(next)) match
                  case Left(problems) => Left(problems)
                  case Right(())      => walk(remaining.drop(batch.size), next)
    walk(cursor.remaining, cursor.parts)

object MediaJobs:
  type Batch = Batch.T
  object Batch extends Newtype[Int, Pure]:
    private[imports] def take[A](batch: Batch, values: Vector[A]): Vector[A] = values.take(unwrap(batch).max(1))

  final case class Request(
      query: ImportTarget.Query,
      batch: Batch,
      dryRun: CollectionImport.DryRun,
      creator: Creator,
      requester: Creator
  )
  final case class Snapshot(candidates: Vector[ImportTarget], context: CollectionImport.Context)
  final case class Report(parts: Vector[CollectionImport.Report])
  final case class Cursor(
      request: Request,
      context: CollectionImport.Context,
      remaining: Vector[ImportTarget],
      parts: Vector[CollectionImport.Report]
  )

  enum Stop derives CanEqual:
    case Pause, Cancel

  enum Outcome:
    case Finished(report: Report)
    case Paused(cursor: Cursor)
    case Cancelled(report: Report)

  trait Targets extends SharedCapability:
    def snapshot(query: ImportTarget.Query): Either[Problems, Snapshot]

  trait Collections extends SharedCapability:
    def part(
        provider: Asset.Provider,
        targets: Vector[ImportTarget],
        context: CollectionImport.Context,
        dryRun: CollectionImport.DryRun,
        refresh: ImportTarget.Refresh,
        creator: Creator
    )(using Granted.MediaWrite): Either[Problems, CollectionImport.Report]

  trait Control extends SharedCapability:
    def stop: Option[Stop]
    def progress(report: Report): Either[Problems, Unit]

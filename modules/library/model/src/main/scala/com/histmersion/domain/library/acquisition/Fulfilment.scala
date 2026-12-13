package com.histmersion
package domain.library.acquisition

import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.ingest.Ingest
import domain.library.sources.SourceService
import kernel.Newtype
import util.jobs.Job

import io.github.iltotore.iron.constraint.any.Pure

final class Fulfilment(sources: SourceService, worklist: WorklistService) extends Ingest.Completion:
  def stored(citekey: Citekey, item: Option[Ingest.Item], job: Id[Job])(using
      Granted.LibraryWrite
  ): Either[Problems, Unit] =
    for
      source <- sources.get(citekey)
      all <- worklist.list(Worklist.Scope.Open)
      doi = source.doi.flatMap(doi => Work.Doi.parsed(Work.Written.lift.carried(doi)))
      selected = all.filter(current =>
        item.contains(Ingest.Item.lift.carried(current.id)) || doi.exists(doi =>
          Work.Doi.within(Work.Written.lift.carried(current.text)).contains(doi)
        )
      )
      _ <- selected.foldLeft[Either[Problems, Unit]](Right(())) { (before, current) =>
        before.flatMap(_ =>
          worklist
            .edit(
              current.id,
              Worklist.Edit(
                status = Some(Worklist.Status.Done),
                text = None,
                topic = None,
                reason = Some(Fulfilment.Reason.ingested(source.citekey)),
                goal = None,
                closedBy = Some(Fulfilment.Reason.job(job)),
                actor = None
              )
            )
            .map(_ => ())
        )
      }
    yield ()

object Fulfilment:
  private object Reason extends Newtype[String, Pure]:
    def job(id: Id[Job]): Worklist.Job =
      val text: T = carry(id.toString)
      Worklist.Job.lift.carried(text)
    def ingested(citekey: Citekey): Worklist.Reason =
      val text: T = carry(s"ingested as [[$citekey]]")
      Worklist.Reason.lift.carried(text)

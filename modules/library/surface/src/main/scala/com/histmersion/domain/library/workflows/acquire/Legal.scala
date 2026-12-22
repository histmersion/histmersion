package com.histmersion
package domain.library.workflows.acquire

import domain.automation.agents.RunService
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.acquisition.{Acquiring, Discovery, Fetching, Work}
import domain.library.ingest.Ingest
import domain.library.workflows.AcquisitionSweep
import operations.grant.{Authorizer, Grant}
import util.jobs.Job
import util.nonempty.NonEmptyVector

final class Legal(discovery: Discovery, fetching: Fetching, queue: Ingest.Queue, authorizer: Authorizer)
    extends AcquisitionSweep.Legal:
  def prepare(run: RunService.Record, pick: AcquisitionSweep.Picked)(using
      creator: Creator
  ): Either[Problems, AcquisitionSweep.Prepared] = writing(run) {
    val doi = Work.Written.lift.carried(pick.candidate.doi)
    for
      found <- discovery.meta(doi)
      citekey <- Acquiring
        .named(explicit = None, Some(found), existing = None)
        .toRight(NonEmptyVector.one(Acquiring.Problem.NoRecord(doi)))
      copy <- fetching.fetch(
        Fetching.Wanted.of(Some(pick.candidate.doi), found.work.arxiv, Some(found.work)),
        Fetching.Path.LegalOnly
      ) match
        case Fetching.Fetched.Found(copy) => Right(copy)
        case Fetching.Fetched.Missing(_)  =>
          Left(NonEmptyVector.one(AcquisitionSweep.Refused.NoLegalCopy(pick.candidate.doi)))
      original <- queue.prepare(Ingest(citekey, Ingest.Force.Safe, None), copy.upload, creator)
      references = discovery.references(doi, Discovery.Mode.Report, creator).toOption
      assessment = discovery.checked(doi).toOption
    yield AcquisitionSweep.Prepared(
      citekey,
      found.work,
      copy,
      original,
      Acquiring.edges(references, citekey),
      assessment
    )
  }

  def activate(run: RunService.Record, job: Id[Job]): Either[Problems, Unit] = writing(run)(queue.activate(job))

  private def writing[A](run: RunService.Record)(
      work: Granted.LibraryWrite ?=> Either[Problems, A]
  ): Either[Problems, A] =
    authorizer.lend(Grant.LibraryWrite, run.row.starter.getOrElse(Principal.Anonymous))(work).flatten

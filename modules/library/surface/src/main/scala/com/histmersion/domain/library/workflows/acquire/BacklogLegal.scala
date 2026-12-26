package com.histmersion
package domain.library.workflows.acquire

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Problem, Problems}
import domain.library.Citekey
import domain.library.acquisition.{Acquiring, Attempt, Discovery, Fetching, Work}
import domain.library.ingest.Ingest
import domain.library.managers.WatchBacklog
import domain.library.sources.{Source, SourceService}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

final class BacklogLegal(sources: SourceService, discovery: Discovery, fetching: Fetching, queue: Ingest.Queue)
    extends WatchBacklog.Legal:
  def generation: Attempt.Generation = fetching.generation

  def ingest(doi: Work.Doi)(using Creator, Granted.LibraryWrite): Either[Problems, WatchBacklog.Legal.Fetched] =
    val written = Work.Written.lift.carried(doi)
    for
      found <- discovery.meta(written)
      citekey <- Acquiring
        .named(explicit = None, Some(found), existing = None)
        .toRight(NonEmptyVector.one(Acquiring.Problem.NoRecord(written)))
      fetched <- fetching.fetch(
        Fetching.Wanted.of(Some(doi), found.work.arxiv, Some(found.work)),
        Fetching.Path.LegalOnly
      ) match
        case Fetching.Fetched.Found(copy) =>
          stored(citekey, doi, found.work, copy).map(WatchBacklog.Legal.Fetched.Ingested(_))
        case Fetching.Fetched.Missing(answers) => Right(WatchBacklog.Legal.Fetched.NoCopy(found.work, answers))
    yield fetched

  private def stored(citekey: Citekey, doi: Work.Doi, work: Work, copy: Fetching.Copy)(using
      Creator,
      Granted.LibraryWrite
  ): Either[Problems, Citekey] =
    val creator = summon[Creator]
    for
      existing <- sources.get(citekey) match
        case Right(source)                                                    => Right(Some(source))
        case Left(problems) if problems.toVector.forall(BacklogLegal.missing) => Right(None)
        case Left(problems)                                                   => Left(problems)
      source <- existing match
        case None =>
          sources.put(citekey, Acquiring.put(citekey, Some(doi), Some(work), Some(copy), Vector.empty), creator)
        case Some(source) =>
          sources.patch(
            source.citekey,
            Acquiring
              .patch(Some(doi), Some(work), Some(copy), Vector.empty)
              .modify(_.expected)
              .setTo(Some(source.updated)),
            creator
          )
      _ <- queue.enqueue(Ingest(source.citekey, Ingest.Force.Safe, None), copy.upload, creator)
      _ <- copy.licence
        .map(Source.Licence.lift.carried(_))
        .flatMap(Source.Licence.named)
        .fold[Either[Problems, Unit]](Right(()))(licence => sources.licensed(source.citekey, licence).map(_ => ()))
    yield source.citekey

object BacklogLegal:
  private def missing(problem: Problem): Boolean = problem match
    case Source.Problem.Missing(_) => true
    case _                         => false

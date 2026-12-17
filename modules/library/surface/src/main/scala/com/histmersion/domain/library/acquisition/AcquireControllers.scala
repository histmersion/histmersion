package com.histmersion
package domain.library.acquisition

import api.library.acquisition.{Discovered, Ingested, Requested}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryControllers}
import util.nonempty.NonEmptyVector

import scala.caps.SharedCapability

final class AcquireControllers(acquiring: Acquiring) extends SharedCapability:
  import AcquireControllers.*

  def ingest(asked: Requested.Ingest, caller: Acquiring.Caller, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Ingested] =
    for
      citekey <- named(asked.citekey)
      arxiv <- preprint(asked.arxiv)
      report <- acquiring.ingest(
        Acquiring.Asked(
          id = Work.Written.lift.carried(asked.id),
          citekey = citekey,
          arxiv = arxiv,
          refetch =
            if asked.refetch.contains(Ingested.Refetch(literal = true)) then Acquiring.Refetch.Refetch
            else Acquiring.Refetch.Reuse,
          chain =
            if asked.legalOnly.contains(Ingested.LegalOnly(literal = false)) then Acquiring.Chain.Everything
            else Acquiring.Chain.LegalOnly,
          caller = caller
        ),
        creator
      )
    yield wire(report)

object AcquireControllers:
  private def named(asked: Option[Discovered.Citekey]): Either[Problems, Option[Citekey]] = asked match
    case None          => Right(None)
    case Some(written) =>
      Citekey.lift
        .parsed(written)
        .map(Some(_))
        .left
        .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))

  private def preprint(asked: Option[Discovered.Text]): Either[Problems, Option[Work.ArxivId]] = asked match
    case None          => Right(None)
    case Some(written) =>
      val text = Work.Written.lift.carried(written)
      Work.ArxivId
        .parsed(text)
        .map(Some(_))
        .toRight(NonEmptyVector.one(Identifier.Problem.Unrecognised(text)))

  def wire(report: Acquiring.Report): Ingested =
    Ingested(
      assessment = report.assessment.map(DiscoveryControllers.assessed),
      citekey = Discovered.Citekey.lift.carried(report.citekey),
      created = report.created match
        case Acquiring.Created.New      => Ingested.Created(literal = true)
        case Acquiring.Created.Existing => Ingested.Created(literal = false)
      ,
      doi = report.doi.map(Discovered.Doi.lift.carried(_)),
      dropIn = report.dropIn match
        case Acquiring.DropIn.Owed    => Some(AcquireWording.dropIn(report.citekey))
        case Acquiring.DropIn.Settled => None
      ,
      edgesAdded = Discovered.Count.lift.carried(report.edgesAdded),
      pdf = report.file.map(copy =>
        Ingested.Pdf(
          bytes = Ingested.Bytes.lift.carried(copy.bytes.size),
          source = Discovered.Text.lift.carried(copy.source),
          url = copy.url.map(Discovered.Text.lift.carried(_))
        )
      ),
      steps = report.steps.map(AcquireWording.step),
      title = report.title.map(Discovered.Text.lift.carried(_))
    )

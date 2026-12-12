package com.histmersion.domain.library.acquisition

import com.histmersion.api.kernel.time.Year as WireYear
import com.histmersion.api.library.acquisition.{Assessed, Cited, Citing, Discovered, Requested}
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.{Granted, Permission}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.LibraryControllers
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import scala.caps.SharedCapability

final class DiscoveryControllers(discovery: Discovery, mirror: Retraction.Mirror) extends SharedCapability:
  import DiscoveryControllers.*

  def discover(
      asked: (
          Discovered.Text,
          Option[Discovered.Held],
          Option[WireYear],
          Option[Discovered.Sort],
          Option[Discovered.Limit]
      )
  ): Either[Problems, Discovered] =
    val (query, notInDb, since, sort, limit) = asked
    year(since).flatMap(from =>
      discovery
        .search(
          Discovery.Asked(
            query = Work.Written.lift.carried(query),
            since = from,
            sort = sort.fold(Scholarly.Sort.Relevance)(word =>
              Scholarly.Sort.Word.sort(Scholarly.Sort.Word.lift.carried(word))
            ),
            limit = limit.map(Scholarly.Limit.lift.carried(_)),
            held =
              if notInDb.contains(Discovered.Held(literal = true)) then Discovery.Held.Missing else Discovery.Held.All
          )
        )
        .map(found =>
          Discovered(
            Discovered.Count.lift.carried(Count.of(found.works)),
            Discovered.Text.lift.carried(found.query),
            found.works.map(wire)
          )
        )
    )

  def meta(id: Discovered.Text): Either[Problems, Discovered.Work] =
    discovery.meta(Work.Written.lift.carried(id)).map(wire)

  def wikirefs(url: Discovered.Text): Either[Problems, Discovered.Wikirefs] =
    discovery
      .wikirefs(Work.Written.lift.carried(url))
      .map(cited =>
        Discovered.Wikirefs(
          article = Discovered.Text.lift.carried(cited.article),
          arxiv = cited.arxiv.map(Discovered.Text.lift.carried(_)),
          doiCount = Discovered.Count.lift.carried(Count.of(cited.dois)),
          dois = cited.dois.map(Discovered.Doi.lift.carried(_)),
          known = cited.known.map(Discovered.Doi.lift.carried(_)),
          url = Discovered.Text.lift.carried(cited.url)
        )
      )

  def references(asked: Requested.References)(using Granted.LibraryWrite): Either[Problems, Cited] =
    discovery
      .references(Work.Written.lift.carried(asked.id), mode(asked.apply), creator)
      .map(found =>
        Cited(
          backend = found.backend match
            case Deposited.Backend.Crossref => Discovered.Text("crossref")
            case Deposited.Backend.Openalex => Discovered.Text("openalex")
          ,
          count = Discovered.Count.lift.carried(Count.of(found.references)),
          doi = Some(Discovered.Doi.lift.carried(found.doi)),
          edgesAdded = Discovered.Count.lift.carried(found.added),
          references = found.references.map(resolved =>
            Cited.Reference(
              authors = resolved.reference.authors.map(Discovered.Text.lift.carried(_)),
              citekey = resolved.citekey.map(Discovered.Citekey.lift.carried(_)),
              doi = resolved.reference.doi.map(Discovered.Doi.lift.carried(_)),
              raw = resolved.reference.raw.map(Discovered.Text.lift.carried(_)),
              title = resolved.reference.title.map(Discovered.Text.lift.carried(_)),
              year = resolved.reference.year.map(WireYear.lift.carried(_))
            )
          ),
          resolved = Discovered.Count.lift.carried(Count.of(found.references.flatMap(_.citekey))),
          target = Discovered.Text.lift.carried(found.asked)
        )
      )

  def followups(asked: Requested.Followups)(using Granted.LibraryWrite): Either[Problems, Citing] =
    year(asked.since).flatMap(since =>
      discovery
        .followups(
          Work.Written.lift.carried(asked.id),
          since,
          asked.limit.map(Scholarly.Limit.lift.carried(_)),
          mode(asked.apply),
          creator
        )
        .map(found =>
          Citing(
            backend = found.backend match
              case Followup.Backend.SemanticScholar => Discovered.Text("semantic-scholar")
              case Followup.Backend.Openalex        => Discovered.Text("openalex")
            ,
            count = Discovered.Count.lift.carried(Count.of(found.followups)),
            doi = Some(Discovered.Doi.lift.carried(found.doi)),
            edgesAdded = Discovered.Count.lift.carried(found.added),
            followups = found.followups.map(proposed =>
              Citing.Followup(
                arxiv = proposed.followup.arxiv.map(Discovered.Text.lift.carried(_)),
                citedBy = proposed.followup.citedBy.map(Discovered.Count.lift.carried(_)),
                citekey = proposed.citekey.map(Discovered.Citekey.lift.carried(_)),
                contexts = proposed.followup.contexts.map(Discovered.Text.lift.carried(_)),
                doi = proposed.followup.doi.map(Discovered.Doi.lift.carried(_)),
                intents = proposed.followup.intents.map(Discovered.Text.lift.carried(_)),
                isInfluential = proposed.followup.influence match
                  case Followup.Influence.Influential => Citing.Influential(literal = true)
                  case Followup.Influence.Background  => Citing.Influential(literal = false)
                ,
                proposedKind = kind(proposed.kind),
                title = proposed.followup.title.map(Discovered.Text.lift.carried(_)),
                year = proposed.followup.year.map(WireYear.lift.carried(_))
              )
            ),
            target = Discovered.Text.lift.carried(found.asked)
          )
        )
    )

  def assess(asked: Requested.Assessment)(using Granted.LibraryWrite): Either[Problems, Assessed] =
    discovery
      .assess(
        Work.Written.lift.carried(asked.id),
        mode(asked.apply),
        if asked.forceStatus.contains(Assessed.Force(literal = true)) then Assessment.Force.Force
        else Assessment.Force.Respect,
        creator
      )
      .map(found =>
        Assessed(
          applied = found.applied.map(status),
          checkedAt = found.checked.map(Assessed.Checked.lift.carried(_)),
          citedByCount = found.citedBy.map(Discovered.Count.lift.carried(_)),
          citekey = found.citekey.map(Discovered.Citekey.lift.carried(_)),
          crossrefUpdates = found.updates.map(update =>
            Assessed.Update(
              doi = update.doi.map(Discovered.Doi.lift.carried(_)),
              kind = update.kind.map(Discovered.Text.lift.carried(_)),
              label = update.label.map(Discovered.Text.lift.carried(_))
            )
          ),
          doi = Some(Discovered.Doi.lift.carried(found.doi)),
          flagged = found.flagged match
            case Assessment.Flag.Flagged => Assessed.Flagged(literal = true)
            case Assessment.Flag.Clear   => Assessed.Flagged(literal = false)
          ,
          influentialCitations = found.influential.map(Discovered.Count.lift.carried(_)),
          isRetracted = found.verdict match
            case Assessment.Verdict.Retracted => Discovered.Retracted(literal = true)
            case Assessment.Verdict.Corrected | Assessment.Verdict.Current | Assessment.Verdict.LowImpact |
                Assessment.Verdict.Unassessed =>
              Discovered.Retracted(literal = false)
          ,
          kept = found.kept.map(status),
          recommendation = recommendation(found.recommendation),
          retractionWatch = found.notices.map(notice =>
            Assessed.Notice(
              date = notice.date.map(Assessed.Day.lift.carried(_)),
              nature = notice.nature.map(Discovered.Text.lift.carried(_)),
              reason = notice.reason.map(Discovered.Text.lift.carried(_))
            )
          ),
          target = Discovered.Text.lift.carried(found.asked),
          verdict = found.verdict match
            case Assessment.Verdict.Retracted  => Assessed.Verdict.Retracted
            case Assessment.Verdict.Corrected  => Assessed.Verdict.Corrected
            case Assessment.Verdict.Current    => Assessed.Verdict.Current
            case Assessment.Verdict.LowImpact  => Assessed.Verdict.LowImpact
            case Assessment.Verdict.Unassessed => Assessed.Verdict.Unassessed
          ,
          year = found.year.map(WireYear.lift.carried(_))
        )
      )

  def retractions()(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, Assessed.Mirror] =
    mirror.status().map(mirrored)

  def refresh()(using Granted.LibraryWrite): Either[Problems, Assessed.Mirror] =
    mirror.update().map(mirrored)

object DiscoveryControllers:
  private def creator: Creator = Creator.Manual(Creator.Part.Unrecorded)

  private def mode(apply: Option[Cited.Apply]): Discovery.Mode =
    if apply.contains(Cited.Apply(literal = true)) then Discovery.Mode.Apply else Discovery.Mode.Report

  private def year(asked: Option[WireYear]): Either[Problems, Option[Year]] =
    asked match
      case None          => Right(None)
      case Some(written) =>
        Year.lift
          .parsed(written)
          .map(Some(_))
          .left
          .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))

  private def wire(found: Work.Found): Discovered.Work =
    val work = found.work
    Discovered.Work(
      abstractText = work.summary.map(Discovered.Text.lift.carried(_)),
      arxivId = work.arxiv.map(Discovered.Text.lift.carried(_)),
      authors = work.authors.map(Discovered.Text.lift.carried(_)),
      citedByCount = work.citedBy.map(Discovered.Count.lift.carried(_)),
      citekey = found.citekey.map(Discovered.Citekey.lift.carried(_)),
      doi = work.doi.map(Discovered.Doi.lift.carried(_)),
      inDb = found.held match
        case Some(_) => Discovered.Held(literal = true)
        case None    => Discovered.Held(literal = false)
      ,
      isOa = work.access match
        case Work.Access.Open   => Discovered.Open(literal = true)
        case Work.Access.Closed => Discovered.Open(literal = false)
      ,
      isRetracted = work.standing match
        case Work.Standing.Retracted => Discovered.Retracted(literal = true)
        case Work.Standing.Standing  => Discovered.Retracted(literal = false)
      ,
      oaLicence = work.licence.map(Discovered.Text.lift.carried(_)),
      oaLocations = Vector.empty,
      oaStatus = work.oaStatus.map(Discovered.Text.lift.carried(_)),
      oaUrl = work.oaUrl.map(Discovered.Text.lift.carried(_)),
      openalexId = work.openalex.map(Discovered.Text.lift.carried(_)),
      referencedWorks = work.referenced.map(Discovered.Text.lift.carried(_)),
      title = work.title.map(Discovered.Text.lift.carried(_)),
      venue = work.venue.map(Discovered.Text.lift.carried(_)),
      workType = work.kind.map(Discovered.Text.lift.carried(_)),
      year = work.year.map(WireYear.lift.carried(_))
    )

  private def kind(proposed: Followup.Kind): Discovered.Text = proposed match
    case Followup.Kind.Refutes    => Discovered.Text("refutes")
    case Followup.Kind.Supersedes => Discovered.Text("supersedes")
    case Followup.Kind.Challenges => Discovered.Text("challenges")
    case Followup.Kind.Confirms   => Discovered.Text("confirms")
    case Followup.Kind.Cites      => Discovered.Text("cites")

  private def status(stored: Source.Status): Discovered.Text = stored match
    case Source.Status.Foundational => Discovered.Text("foundational")
    case Source.Status.Current      => Discovered.Text("current")
    case Source.Status.Contested    => Discovered.Text("contested")
    case Source.Status.Superseded   => Discovered.Text("superseded")
    case Source.Status.Debunked     => Discovered.Text("debunked")
    case Source.Status.Retracted    => Discovered.Text("retracted")
    case Source.Status.Unassessed   => Discovered.Text("unassessed")

  private def cited(count: Option[Work.Count]): String =
    count.fold("no citation data")(found => s"${Discovered.Count.lift.carried(found).shown} citation(s)")

  private def recommendation(said: Assessment.Recommendation): Discovered.Text =
    Discovered.Text.lift.carried(Count.text(said match
      case Assessment.Recommendation.Exclude =>
        "EXCLUDE — a retraction, withdrawal or removal notice exists; set status=retracted and stop citing it"
      case Assessment.Recommendation.Check =>
        "CHECK — an amendment (correction / erratum / expression of concern) exists; read it before relying on the paper"
      case Assessment.Recommendation.Keep(count)   => s"KEEP — ${cited(count)}, no amendment on record"
      case Assessment.Recommendation.Review(count) =>
        s"REVIEW — old and rarely cited (${cited(count)}); keep only if it is directly on topic"
      case Assessment.Recommendation.Judge(count) =>
        s"UNASSESSED — ${cited(count)}; judge relevance to the topic by hand"))

  private def mirrored(status: Retraction.Status): Assessed.Mirror =
    Assessed.Mirror(
      error = status.refresh.failure.map(DiscoveryWording.failure),
      rows = Discovered.Count.lift.carried(status.rows),
      running = status.refresh.phase match
        case Retraction.Phase.Idle                             => Assessed.Running(literal = false)
        case Retraction.Phase.Asked | Retraction.Phase.Running => Assessed.Running(literal = true)
      ,
      source = Discovered.Text.lift.carried(status.source)
    )

  private type Count = Count.T
  private object Count extends Newtype[Int, Pure]:
    def of[A](items: Vector[A]): Count = carry(items.size)
    private[DiscoveryControllers] def text(written: String): Text = Text.of(written)

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[DiscoveryControllers] def of(written: String): Text = carry(written)

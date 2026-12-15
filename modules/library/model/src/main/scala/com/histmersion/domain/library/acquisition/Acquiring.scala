package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.ingest.Ingest
import domain.library.sources.{Patch, Put, Source, SourceService}
import kernel.Newtype
import util.jobs.Job
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final class Acquiring(
    sources: SourceService,
    discovery: Discovery,
    fetching: Fetching,
    queue: Ingest.Queue,
    settings: Live[Acquiring.Policy],
    browser: BrowserAcquiring
) extends SharedCapability:
  import Acquiring.*

  def ingest(asked: Asked, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Report] =
    ingestInto(asked, creator, None)

  private[acquisition] def recheck(asked: Asked, creator: Creator, item: Worklist.Id)(using
      Granted.LibraryWrite
  ): Either[Problems, Report] =
    ingestInto(asked, creator, Some(Ingest.Item.lift.carried(item)))

  private def ingestInto(asked: Asked, creator: Creator, item: Option[Ingest.Item])(using
      Granted.LibraryWrite
  ): Either[Problems, Report] =
    val policy = settings.current
    for
      path <- Acquiring.path(asked.caller, asked.chain)
      identifier <- Identifier.parse(asked.id)
      aim <- aimed(identifier, asked.arxiv)
      found = aim.doi.flatMap(doi => discovery.meta(Work.Written.lift.carried(doi)).toOption)
      citekey <- Acquiring
        .named(explicit = asked.citekey, found, existing = aim.existing)
        .toRight(NonEmptyVector.one(Problem.NoRecord(asked.id)))
      report <- acquired(asked, aim, found.map(_.work), citekey, path, Acquiring.declared(path, policy), creator, item)
    yield report

  private def aimed(identifier: Identifier, arxiv: Option[Work.ArxivId]): Either[Problems, Aim] = identifier match
    case Identifier.Doi(doi)    => Right(Aim(Some(doi), arxiv, None))
    case Identifier.Arxiv(id)   => Right(Aim(Some(id.doi), Some(id), None))
    case Identifier.Named(name) =>
      name.citekey match
        case None          => Left(NonEmptyVector.one(Identifier.Problem.Unknown(name)))
        case Some(citekey) =>
          stored(citekey).map(source => Aim(source.flatMap(held), arxiv, Some(citekey)))

  private def acquired(
      asked: Asked,
      aim: Aim,
      work: Option[Work],
      citekey: Citekey,
      path: Path,
      legalOnly: Option[Step],
      creator: Creator,
      item: Option[Ingest.Item]
  )(using Granted.LibraryWrite): Either[Problems, Report] =
    for
      existing <- stored(citekey)
      original <- existing.fold[Either[Problems, Option[Original]]](Right(None))(originalOf)
      skipped = original.filter(_ => asked.refetch == Refetch.Reuse)
      fetched = Option.when(skipped.isEmpty)(fetching.fetch(Fetching.Wanted.of(aim.doi, aim.arxiv, work), path.chain))
      copy = fetched.collect { case Fetching.Fetched.Found(copy) => copy }
      listed = aim.doi.flatMap(doi =>
        discovery.references(Work.Written.lift.carried(doi), Discovery.Mode.Report, creator).toOption
      )
      edges = Acquiring.edges(listed, citekey)
      written <- existing match
        case None =>
          sources.put(citekey, put(citekey, aim.doi, work, copy, edges), creator).map(Written(Created.New, _))
        case Some(source) =>
          updated(source, aim.doi, work, copy, edges, creator).map(Written(Created.Existing, _))
      created = written.created
      source = written.source
      job <- copy.fold[Either[Problems, Option[Job]]](Right(None))(found =>
        queue.enqueue(Ingest(source.citekey, Ingest.Force.Safe, item), found.upload, creator).map(Some(_))
      )
      licensed <- copy
        .flatMap(_.licence)
        .map(Source.Licence.lift.carried(_))
        .flatMap(Source.Licence.named)
        .fold[Either[Problems, Option[Source.Licensed]]](Right(None))(licence =>
          sources.licensed(source.citekey, licence).map(Some(_))
        )
      offered <- (work, aim.doi) match
        case (Some(known), Some(doi)) if known.access == Work.Access.Open && copy.isEmpty && skipped.isEmpty =>
          browser
            .offer(
              known,
              doi,
              source.citekey,
              fetched.collect { case Fetching.Fetched.Missing(answers) => answers }.getOrElse(Vector.empty),
              creator
            )
            .map(Some(_))
        case _ => Right(None)
      assessment <- assessed(source.citekey, aim.doi, created, creator)
    yield
      val steps = Vector(Step.Metadata(work, aim.doi, asked.id)) ++
        skipped.fold(legalOnly)(_ => None) ++
        Vector(Acquiring.fetchStep(copy, original = original, skipped = skipped, source.citekey, aim)) ++
        fetched.collect { case Fetching.Fetched.Missing(answers) if answers.nonEmpty => Step.Answered(answers) } ++
        Vector(
          Step.References(listed = Count.of(listed.fold(Vector.empty)(_.references)), resolved = Count.of(edges)),
          Step.Stored(created, job.map(_.id))
        ) ++
        licensed.collect { case Source.Licensed.Recorded(licence) => Step.Licensed(licence) } ++
        offered.map(Step.Acquire(_)) ++
        assessment.map(found => Step.Assessed(found.verdict, found.applied))
      Report(
        citekey = source.citekey,
        doi = aim.doi,
        title = work.flatMap(_.title),
        created = created,
        file = copy,
        edgesAdded = Count.of(edges),
        assessment = assessment,
        steps = steps,
        dropIn = if copy.isEmpty && skipped.isEmpty then DropIn.Owed else DropIn.Settled
      )

  private def stored(citekey: Citekey): Either[Problems, Option[Source]] =
    sources.get(citekey) match
      case Right(source)                                       => Right(Some(source))
      case Left(problems) if problems.toVector.forall(missing) => Right(None)
      case Left(problems)                                      => Left(problems)

  private def originalOf(source: Source): Either[Problems, Option[Original]] =
    sources
      .scan(source.citekey)
      .map(scan =>
        scan
          .flatMap(_.converted)
          .map(_ => Original.Converted)
          .orElse(source.sha256.map(Original.Stored(_)))
      )

  private def updated(
      source: Source,
      doi: Option[Work.Doi],
      work: Option[Work],
      copy: Option[Fetching.Copy],
      edges: Vector[Citekey],
      creator: Creator
  )(using Granted.LibraryWrite): Either[Problems, Source] =
    sources.edges(source.citekey).flatMap { wired =>
      val fresh = edges.filterNot(to => wired.outgoing.contains(Edge.Outgoing(Edge.Name.of(to), Edge.Kind.References)))
      sources.patch(source.citekey, patch(doi, work, copy, fresh), creator)
    }

  private def assessed(citekey: Citekey, doi: Option[Work.Doi], created: Created, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Option[Assessment]] =
    doi
      .flatMap(_ =>
        discovery
          .assess(Work.Written.lift.carried(citekey), Discovery.Mode.Report, Assessment.Force.Respect, creator)
          .toOption
      )
      .fold[Either[Problems, Option[Assessment]]](Right(None))(found =>
        Acquiring.applied(found.verdict, created) match
          case None         => Right(Some(found))
          case Some(status) =>
            sources
              .patch(citekey, Discovery.statusPatch(status), creator)
              .map(_ => Some(found.modify(_.applied).setTo(Some(status))))
      )

object Acquiring:
  enum Caller derives CanEqual:
    case Person, Agent

  enum Chain derives CanEqual:
    case LegalOnly, Everything

  enum Refetch derives CanEqual:
    case Reuse, Refetch

  enum Allowance derives CanEqual:
    case Allowed, Withheld

  enum Created derives CanEqual:
    case New, Existing

  enum DropIn derives CanEqual:
    case Owed, Settled

  final case class Path(caller: Caller, chain: Fetching.Path) derives CanEqual

  final case class Policy(unauthorised: Allowance)

  final case class Asked(
      id: Work.Written,
      citekey: Option[Citekey],
      arxiv: Option[Work.ArxivId],
      refetch: Refetch,
      chain: Chain,
      caller: Caller
  )

  enum Original derives CanEqual:
    case Converted
    case Stored(sha256: Source.Sha256)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of[A](items: Vector[A]): Count = carry(items.size)
    def zero: Count = carry(0)

  enum Step derives CanEqual:
    case Metadata(work: Option[Work], doi: Option[Work.Doi], asked: Work.Written)
    case LegalOnly
    case Fetched(copy: Fetching.Copy, replacing: Option[Original])
    case Skipped(citekey: Citekey, original: Original)
    case Missed(key: Key)
    case Answered(answers: Vector[Fetching.Answer])
    case References(listed: Count, resolved: Count)
    case Stored(created: Created, job: Option[Id[Job]])
    case Licensed(licence: Source.Licence)
    case Acquire(offered: BrowserAcquiring.Offered)
    case Assessed(verdict: Assessment.Verdict, applied: Option[Source.Status])

    def ok: Step.Ok = this match
      case Metadata(work, _, _)    => if work.isDefined then Step.Ok.Passed else Step.Ok.Failed
      case Missed(_) | Answered(_) => Step.Ok.Failed
      case References(listed, _)   => if listed == Count.zero then Step.Ok.Failed else Step.Ok.Passed
      case LegalOnly | Fetched(_, _) | Skipped(_, _) | Stored(_, _) | Licensed(_) | Acquire(_) | Assessed(_, _) =>
        Step.Ok.Passed

  object Step:
    enum Ok derives CanEqual:
      case Passed, Failed

  enum Key derives CanEqual:
    case Doi(doi: Work.Doi)
    case Arxiv(id: Work.ArxivId)
    case Named(citekey: Citekey)

  final case class Report(
      citekey: Citekey,
      doi: Option[Work.Doi],
      title: Option[Work.Title],
      created: Created,
      file: Option[Fetching.Copy],
      edgesAdded: Count,
      assessment: Option[Assessment],
      steps: Vector[Step],
      dropIn: DropIn
  )

  enum Problem extends KernelProblem derives CanEqual:
    case NoRecord(asked: Work.Written)
    case LegalOnly

    def outcome: Outcome = this match
      case NoRecord(_) => Outcome.Usage
      case LegalOnly   => Outcome.Refused

  final private[acquisition] case class Aim(
      doi: Option[Work.Doi],
      arxiv: Option[Work.ArxivId],
      existing: Option[Citekey]
  )

  final private case class Written(created: Created, source: Source)

  def path(caller: Caller, chain: Chain): Either[Problems, Path] = (caller, chain) match
    case (_, Chain.LegalOnly)              => Right(Path(caller, Fetching.Path.LegalOnly))
    case (Caller.Person, Chain.Everything) => Right(Path(caller, Fetching.Path.AnyAllowed))
    case (Caller.Agent, Chain.Everything)  => Left(NonEmptyVector.one(Problem.LegalOnly))

  def declared(path: Path, policy: Policy): Option[Step] = (path, policy.unauthorised) match
    case (Path(Caller.Person, Fetching.Path.LegalOnly), Allowance.Allowed) => Some(Step.LegalOnly)
    case _                                                                 => None

  def named(explicit: Option[Citekey], found: Option[Work.Found], existing: Option[Citekey]): Option[Citekey] =
    explicit
      .orElse(found.flatMap(work => work.held.filter(work.work.candidates.contains).orElse(work.work.proposed)))
      .orElse(existing)

  def applied(verdict: Assessment.Verdict, created: Created): Option[Source.Status] =
    if created == Created.New || verdict == Assessment.Verdict.Retracted then verdict.status else None

  private[acquisition] def fetchStep(
      copy: Option[Fetching.Copy],
      original: Option[Original],
      skipped: Option[Original],
      citekey: Citekey,
      aim: Aim
  ): Step =
    (copy, skipped) match
      case (Some(found), _)     => Step.Fetched(found, original)
      case (None, Some(stored)) => Step.Skipped(citekey, stored)
      case (None, None)         =>
        Step.Missed(
          aim.doi
            .map(Key.Doi(_))
            .orElse(aim.arxiv.map(Key.Arxiv(_)))
            .getOrElse(Key.Named(aim.existing.getOrElse(citekey)))
        )

  def edges(listed: Option[Discovery.Referenced], citekey: Citekey): Vector[Citekey] =
    listed.fold(Vector.empty[Citekey])(_.references.flatMap(_.citekey).distinct.filterNot(_ == citekey))

  private def held(source: Source): Option[Work.Doi] =
    source.doi.flatMap(_.present).flatMap(doi => Work.Doi.parsed(Work.Written.lift.carried(doi)))

  private def missing(problem: KernelProblem): Boolean = problem match
    case Source.Problem.Missing(_) => true
    case _                         => false

  private def provenance(copy: Option[Fetching.Copy]): Source.Provenance =
    copy.fold(Source.Provenance("oa"))(found => Source.Provenance.lift.carried(found.source))

  private def references(edges: Vector[Citekey]): Vector[Edge.Input] =
    edges.map(to => Edge.Input(Edge.Name.of(to), Edge.Kind.References, None))

  def put(
      citekey: Citekey,
      doi: Option[Work.Doi],
      work: Option[Work],
      copy: Option[Fetching.Copy],
      edges: Vector[Citekey]
  ): Put =
    Put(
      title = work.flatMap(_.title).fold(Source.Title.lift.carried(citekey))(Source.Title.lift.carried(_)),
      authors = work.fold(Vector.empty[Source.Author])(_.authors.map(Source.Author.lift.carried(_))),
      doi = doi.map(Source.Doi.lift.carried(_)),
      year = work.flatMap(_.year),
      venue = work.flatMap(_.venue).map(Source.Venue.lift.carried(_)),
      status = None,
      topics = Vector.empty,
      regions = Vector.empty,
      tags = Vector.empty,
      period = None,
      summary = work.flatMap(_.summary).map(Source.Summary.lift.carried(_)),
      body = None,
      notes = None,
      citedBy = work.flatMap(_.citedBy).map(Source.Count.lift.carried(_)),
      influential = None,
      provenance = Some(provenance(copy)),
      calibre = None,
      findings = Vector.empty,
      edges = references(edges)
    )

  def patch(doi: Option[Work.Doi], work: Option[Work], copy: Option[Fetching.Copy], fresh: Vector[Citekey]): Patch =
    Discovery.blank
      .modify(_.metadata)
      .setTo(
        Patch.Metadata.unchanged
          .modify(_.title)
          .setTo(work.flatMap(_.title).map(Source.Title.lift.carried(_)))
          .modify(_.authors)
          .setTo(work.map(_.authors).filter(_.nonEmpty).map(_.map(Source.Author.lift.carried(_))))
          .modify(_.year)
          .setTo(work.flatMap(_.year))
          .modify(_.venue)
          .setTo(work.flatMap(_.venue).map(Source.Venue.lift.carried(_)))
          .modify(_.doi)
          .setTo(doi.map(Source.Doi.lift.carried(_)))
          .modify(_.provenance)
          .setTo(copy.map(found => provenance(Some(found))))
      )
      .modify(_.summary)
      .setTo(work.flatMap(_.summary).map(Source.Summary.lift.carried(_)))
      .modify(_.edges)
      .setTo(Option.when(fresh.nonEmpty)(Patch.Edges(add = references(fresh), remove = Vector.empty)))

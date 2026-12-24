package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.sources.{Patch, Source, SourceService}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class Discovery(
    sources: SourceService,
    scholarly: Scholarly,
    assessments: AssessmentService,
    settings: Discovery.Settings
) extends SharedCapability:
  import Discovery.*

  def publication: Assessment.Publication = Assessment.Publication(sources, assessments)

  def search(asked: Asked): Either[Problems, Searched] =
    asked.query.present.toRight(NonEmptyVector.one(Problem.QueryBlank)).flatMap { query =>
      for
        works <- scholarly.search(
          Scholarly.Search(
            query = Scholarly.Query.lift.carried(query),
            since = asked.since.getOrElse(settings.since),
            sort = asked.sort,
            limit =
              Scholarly.Limit.within(asked = asked.limit, fallback = settings.searchLimit, largest = settings.largest)
          )
        )
        found <- marked(works)
      yield Searched(
        query,
        found.filter(work =>
          asked.held match
            case Held.All     => true
            case Held.Missing => work.held.isEmpty
        )
      )
    }

  def meta(written: Work.Written): Either[Problems, Work.Found] =
    Identifier.parse(written).flatMap {
      case Identifier.Named(name) =>
        for
          citekey <- name.citekey.toRight(NonEmptyVector.one(Identifier.Problem.Unknown(name)))
          source <- sources.get(citekey)
          doi <- held(source).toRight(NonEmptyVector.one(Identifier.Problem.NoDoi(written, Identifier.Purpose.Lookup)))
          work <- scholarly.work(doi)
          found <- markedOne(work)
        yield found
      case identifier @ (Identifier.Doi(_) | Identifier.Arxiv(_)) =>
        identifier.resolved
          .toRight(NonEmptyVector.one(Identifier.Problem.Unrecognised(written)))
          .flatMap(doi => scholarly.work(doi).flatMap(markedOne))
    }

  def wikirefs(url: Work.Written): Either[Problems, Wikirefs] =
    for
      page <- Wikirefs.Page.of(url).toRight(NonEmptyVector.one(Problem.NoArticle(url)))
      article <- scholarly.article(page)
      holding <- holders(Wikirefs.cited(article, page, url, Set.empty).dois)
    yield Wikirefs.cited(article, page, url, holding.keySet)

  def deposited(written: Work.Written): Either[Problems, Deposited.Listed] =
    for
      aimed <- target(written)
      doi <- aimed.doi.toRight(NonEmptyVector.one(Identifier.Problem.NoDoi(written, Identifier.Purpose.References)))
      listed <- scholarly.references(doi)
    yield listed

  def references(written: Work.Written, mode: Mode, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Referenced] =
    for
      aimed <- target(written)
      doi <- aimed.doi.toRight(NonEmptyVector.one(Identifier.Problem.NoDoi(written, Identifier.Purpose.References)))
      listed <- scholarly.references(doi)
      holding <- holders(listed.references.flatMap(_.doi))
      citekeys <- sources.citekeys
      resolved = Deposited.resolved(listed.references, holding, citekeys.toSet)
      added <- aimed.writable(mode) match
        case Some(from) =>
          linked(
            from,
            resolved.flatMap(_.citekey).distinct.filterNot(_ == from).map(_ -> Edge.Kind.References),
            creator
          )
        case None => Right(Added.none)
    yield Referenced(written, doi, listed.backend, resolved, added)

  def followups(
      written: Work.Written,
      since: Option[Year],
      limit: Option[Scholarly.Limit],
      mode: Mode,
      creator: Creator
  )(using Granted.LibraryWrite): Either[Problems, Followed] =
    for
      (aimed, reported) <- listing(written, since, limit)
      added <- aimed.writable(mode) match
        case Some(to) => citing(to, reported.followups, creator)
        case None     => Right(Added.none)
    yield Followed(written, reported.doi, reported.backend, reported.followups, added)

  def proposed(written: Work.Written, since: Option[Year], limit: Option[Scholarly.Limit]): Either[Problems, Followed] =
    listing(written, since, limit).map((_, reported) => reported)

  private def listing(
      written: Work.Written,
      since: Option[Year],
      limit: Option[Scholarly.Limit]
  ): Either[Problems, (Target, Followed)] =
    for
      aimed <- target(written)
      doi <- aimed.doi.toRight(NonEmptyVector.one(Identifier.Problem.NoDoi(written, Identifier.Purpose.Citations)))
      work = scholarly.work(doi).getOrElse(Work.empty(doi))
      listed <- scholarly.citing(
        work,
        since,
        Scholarly.Limit.within(asked = limit, fallback = settings.followupsLimit, largest = settings.largest)
      )
      ranked = Followup.ranked(listed.followups)
      holding <- holders(ranked.flatMap(_.doi))
      proposed = ranked.map(followup =>
        Followup.Proposed(followup, followup.proposed(work.year), followup.doi.flatMap(holding.get))
      )
    yield (aimed, Followed(written, doi, listed.backend, proposed, Added.none))

  def assess(written: Work.Written, mode: Mode, force: Assessment.Force, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Assessment] =
    checked(written).flatMap(settled(_, mode, force, creator))

  def checked(written: Work.Written)(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, Assessment] =
    for
      aimed <- target(written)
      doi <- aimed.doi.toRight(NonEmptyVector.one(Identifier.Problem.NoDoi(written, Identifier.Purpose.Assessment)))
      notices <- assessments.noticed(doi)
      updates = scholarly.updates(doi).getOrElse(Vector.empty)
      work = scholarly.work(doi).toOption
      citedBy = work.flatMap(_.citedBy).orElse(aimed.source.flatMap(_.citedBy).map(Work.Count.lift.carried(_)))
      year = work.flatMap(_.year).orElse(aimed.source.flatMap(_.year))
      verdict = Assessment.verdict(
        notices = notices,
        updates = updates,
        standing = work.fold(Work.Standing.Standing)(_.standing),
        citedBy = citedBy,
        year = year,
        settings = settings.assessment
      )
      influential = aimed.source.flatMap(_.influential)
    yield Assessment(
      asked = written,
      doi = doi,
      citekey = aimed.citekey,
      year = year,
      citedBy = citedBy,
      influential = influential,
      verdict = verdict,
      notices = notices,
      updates = updates,
      checked = None,
      applied = None,
      kept = None
    )

  def settled(report: Assessment, mode: Mode, force: Assessment.Force, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Assessment] =
    publication.settle(report, mode, force, creator)

  private def target(written: Work.Written): Either[Problems, Target] =
    Identifier.parse(written).flatMap {
      case Identifier.Named(name) =>
        name.citekey match
          case None          => Right(Target(None, None))
          case Some(citekey) =>
            sources.get(citekey) match
              case Right(source)                                       => Right(Target(held(source), Some(source)))
              case Left(problems) if problems.toVector.forall(missing) => Right(Target(None, None))
              case Left(problems)                                      => Left(problems)
      case identifier @ (Identifier.Doi(_) | Identifier.Arxiv(_)) =>
        identifier.resolved.fold[Either[Problems, Target]](Right(Target(None, None)))(doi =>
          holders(Vector(doi)).flatMap(holding =>
            holding.get(doi) match
              case None          => Right(Target(Some(doi), None))
              case Some(citekey) => sources.get(citekey).map(source => Target(Some(doi), Some(source)))
          )
        )
    }

  private def missing(problem: KernelProblem): Boolean = problem match
    case Source.Problem.Missing(_) => true
    case _                         => false

  private def markedOne(work: Work): Either[Problems, Work.Found] =
    for
      holding <- holders(work.doi.toVector)
      citekeys <- sources.citekeys
    yield Work.Found.marked(work, holding, citekeys.toSet)

  private def marked(works: Vector[Work]): Either[Problems, Vector[Work.Found]] =
    for
      holding <- holders(works.flatMap(_.doi))
      citekeys <- sources.citekeys
    yield works.map(Work.Found.marked(_, holding, citekeys.toSet))

  private def holders(dois: Vector[Work.Doi]): Either[Problems, Map[Work.Doi, Citekey]] =
    sources
      .holdingDois(dois.map(Source.Doi.lift.carried(_)).toSet)
      .map(_.map((doi, citekey) => Work.Doi.lift.carried(doi) -> citekey))

  private def linked(from: Citekey, wanted: Vector[(Citekey, Edge.Kind)], creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Added] =
    if wanted.isEmpty then Right(Added.none)
    else
      sources.edges(from).flatMap { wired =>
        val fresh = wanted.filterNot((to, kind) => wired.outgoing.contains(Edge.Outgoing(Edge.Name.of(to), kind)))
        if fresh.isEmpty then Right(Added.none)
        else
          val inputs = fresh.map((to, kind) => Edge.Input(Edge.Name.of(to), kind, None))
          sources.patch(from, edgePatch(inputs), creator).map(_ => Added.of(fresh))
      }

  private def citing(to: Citekey, proposed: Vector[Followup.Proposed], creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Added] =
    @tailrec def each(left: List[(Citekey, Edge.Kind)], total: Added): Either[Problems, Added] = left match
      case Nil                  => Right(total)
      case (from, kind) :: rest =>
        linked(from, Vector(to -> kind), creator) match
          case Left(problems) => Left(problems)
          case Right(added)   => each(rest, Added.sum(one = total, two = added))
    each(
      proposed.flatMap(found => found.citekey.filterNot(_ == to).map(_ -> found.kind.edge)).distinct.toList,
      Added.none
    )

object Discovery:
  final case class Settings(
      since: Year,
      searchLimit: Scholarly.Limit,
      followupsLimit: Scholarly.Limit,
      largest: Scholarly.Limit,
      assessment: Assessment.Settings
  )

  enum Held derives CanEqual:
    case All, Missing

  enum Mode derives CanEqual:
    case Apply, Report

  type Added = Added.T
  object Added extends Newtype[Int, Pure]:
    def none: Added = carry(0)
    def of[A](written: Vector[A]): Added = carry(written.size)
    def sum(one: Added, two: Added): Added = carry(unwrap(one) + unwrap(two))

  final case class Asked(
      query: Work.Written,
      since: Option[Year],
      sort: Scholarly.Sort,
      limit: Option[Scholarly.Limit],
      held: Held
  )

  final case class Searched(query: Work.Written, works: Vector[Work.Found])

  final case class Referenced(
      asked: Work.Written,
      doi: Work.Doi,
      backend: Deposited.Backend,
      references: Vector[Deposited.Resolved],
      added: Added
  )

  final case class Followed(
      asked: Work.Written,
      doi: Work.Doi,
      backend: Followup.Backend,
      followups: Vector[Followup.Proposed],
      added: Added
  )

  final case class Target(doi: Option[Work.Doi], source: Option[Source]):
    def citekey: Option[Citekey] = source.map(_.citekey)
    def writable(mode: Mode): Option[Citekey] = citekey.filter(_ => mode == Mode.Apply)

  enum Problem extends KernelProblem derives CanEqual:
    case QueryBlank
    case NoArticle(url: Work.Written)
    case Changed(citekey: Citekey)

    def outcome: Outcome = this match
      case Changed(_)                => Outcome.Conflict
      case QueryBlank | NoArticle(_) => Outcome.Usage

  private def held(source: Source): Option[Work.Doi] =
    source.doi.flatMap(_.present).flatMap(doi => Work.Doi.parsed(Work.Written.lift.carried(doi)))

  private[acquisition] def statusPatch(status: Source.Status): Patch =
    blank.modify(_.metadata).setTo(Patch.Metadata.unchanged.modify(_.status).setTo(Some(status)))

  private def edgePatch(inputs: Vector[Edge.Input]): Patch =
    blank.modify(_.edges).setTo(Some(Patch.Edges(add = inputs, remove = Vector.empty)))

  private[acquisition] def blank: Patch = Patch(
    metadata = Patch.Metadata.unchanged,
    summary = None,
    body = None,
    notes = None,
    topics = None,
    regions = None,
    period = Patch.Edit.Kept,
    tags = None,
    findings = None,
    edges = None,
    expected = None
  )

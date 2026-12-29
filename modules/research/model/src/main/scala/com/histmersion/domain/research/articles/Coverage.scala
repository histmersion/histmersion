package com.histmersion
package domain.research.articles

import domain.catalogue.events.Event
import domain.kernel.paging.Paging
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.Citekey
import domain.library.citations.{Cited, Edge}
import domain.library.search.{Filter, Search as Selecting}
import domain.library.sources.Source
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.Ordering.Implicits.infixOrderingOps

final case class Coverage(
    slug: Slug,
    filter: Article.Filter,
    total: Coverage.Count,
    checked: Coverage.Count,
    cited: Vector[Source],
    notUsed: Vector[Coverage.Entry],
    citedOutside: Vector[Citekey],
    statuses: Vector[Coverage.Tally],
    edges: Vector[Cited.Graph.Link],
    searches: Vector[Coverage.Search],
    reasons: Vector[Coverage.Reason],
    drift: Vector[Coverage.Drift],
    critiques: Vector[Critique]
)

object Coverage:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of(total: Paging.Total): Count = lift.carried(total)
    private[articles] def counted(all: Vector[?]): Count = carry(all.size)

  final case class Entry(source: Source, reason: Option[Article.Rationale])

  final case class Tally(status: Source.Status, count: Count)

  final case class Search(query: Article.Filter.Query, total: Count, cited: Vector[Citekey])

  final case class Reason(target: Article.Target, text: Article.Rationale)

  final case class Drift(kind: Drift.Kind, targets: Vector[Article.Target])

  object Drift:
    enum Kind derives CanEqual:
      case Unplaced, ReasonForCited, ReasonOutside

  trait Nearby:
    def events(asked: Event.Lead.Nearby.Asked): Either[Problems, Vector[Event.Lead.Nearby]]

  object Nearby:
    def none: Nearby = new Nearby:
      def events(asked: Event.Lead.Nearby.Asked): Either[Problems, Vector[Event.Lead.Nearby]] = Right(Vector.empty)

    def asked(coverage: Coverage, body: Article.Body): Event.Lead.Nearby.Asked =
      Event.Lead.Nearby.Asked(
        citekeys =
          (coverage.cited.map(_.citekey) ++ coverage.notUsed.map(_.source.citekey) ++ coverage.citedOutside).distinct
            .map(Event.Citekey.lift.carried(_)),
        period = for
          from <- coverage.filter.from
          to <- coverage.filter.to
        yield Event.Lead.Nearby.Period(start = from, end = to),
        text = Event.Lead.Nearby.Text.lift.carried(body)
      )

  final case class Read(
      selection: Selecting.Selection,
      inFilter: Set[Citekey],
      cited: Vector[Citekey],
      edges: Vector[Cited.Graph.Link],
      searches: Vector[Search],
      critiques: Vector[Critique]
  )

  enum Problem extends KernelProblem derives CanEqual:
    case Unrecorded(slug: Slug)
    case UnknownStatus(slug: Slug, status: Article.Filter.Status)

    def outcome: Outcome = this match
      case Unrecorded(_)       => Outcome.NotFound
      case UnknownStatus(_, _) => Outcome.Fault

  def selecting(slug: Slug, filter: Article.Filter): Either[Problems, Filter] =
    val words = filter.status.flatMap(status => Filter.StatusWord.listed(Filter.StatusWord.lift.carried(status)))
    val unknown = filter.status.filter(status =>
      Filter.StatusWord.listed(Filter.StatusWord.lift.carried(status)).exists(Filter.StatusWord.status(_).isEmpty)
    )
    NonEmptyVector.from(unknown.map(status => Problem.UnknownStatus(slug, status))) match
      case Some(problems) => Left(problems)
      case None           =>
        val bounds = (filter.from, filter.to) match
          case (Some(from), Some(to)) if to < from => Filter.Bounds(lower = Some(to), upper = Some(from))
          case (from, to)                          => Filter.Bounds(lower = from, upper = to)
        Right(
          Filter(
            words = filter.query.map(Filter.Words.lift.carried(_)).flatMap(Filter.Words.trimmed),
            title = None,
            tags = filter.tags.flatMap(tag => Filter.Tag.listed(Filter.Tag.lift.carried(tag))),
            authors =
              filter.authors.flatMap(author => Filter.AuthorPart.listed(Filter.AuthorPart.lift.carried(author))),
            places = filter.places.flatMap(place => Filter.PlaceWord.listed(Filter.PlaceWord.lift.carried(place))),
            topics = filter.topics.flatMap(topic => Filter.Topic.listed(Filter.Topic.lift.carried(topic))),
            statuses = words.flatMap(Filter.StatusWord.status),
            years = Filter.Bounds.open,
            span = bounds,
            box = None,
            goal = None,
            sort = Filter.Sort.Relevance
          )
        )

  def searching(query: Article.Filter.Query): Filter =
    Filter(
      words = Filter.Words.trimmed(Filter.Words.lift.carried(query)),
      title = None,
      tags = Vector.empty,
      authors = Vector.empty,
      places = Vector.empty,
      topics = Vector.empty,
      statuses = Vector.empty,
      years = Filter.Bounds.open,
      span = Filter.Bounds.open,
      box = None,
      goal = None,
      sort = Filter.Sort.Relevance
    )

  def computed(article: Article, filter: Article.Filter, read: Read): Coverage =
    val citedSet = read.cited.toSet
    val citedTargets = read.cited.map(Article.Target.lift.carried(_)).toSet
    val checked = read.selection.sources.distinctBy(_.citekey).sortBy(_.citekey)
    val checkedSet = checked.map(_.citekey).toSet
    val checkedTargets = checked.map(source => Article.Target.lift.carried(source.citekey)).toSet
    val notUsed = checked
      .filterNot(source => citedSet(source.citekey))
      .map(source => Entry(source, article.reasons.get(Article.Target.lift.carried(source.citekey))))
    val total = Count.of(read.selection.total)
    val capped = Count.counted(checked) < total
    val reasoned = article.reasons.keys.toVector.sorted
    val drift = Vector(
      Drift(
        Drift.Kind.Unplaced,
        notUsed.filter(_.reason.isEmpty).map(entry => Article.Target.lift.carried(entry.source.citekey))
      ),
      Drift(Drift.Kind.ReasonForCited, reasoned.filter(citedTargets)),
      Drift(
        Drift.Kind.ReasonOutside,
        if capped then Vector.empty
        else reasoned.filterNot(target => checkedTargets(target) || citedTargets(target))
      )
    ).filter(_.targets.nonEmpty)
    Coverage(
      slug = article.slug,
      filter = filter,
      total = total,
      checked = Count.counted(checked),
      cited = checked.filter(source => citedSet(source.citekey)),
      notUsed = notUsed,
      citedOutside = read.cited.distinct.filterNot(citekey => read.inFilter(citekey) || checkedSet(citekey)),
      statuses = Source.Status.values.toVector.flatMap { status =>
        val counted = checked.filter(_.status == status)
        Option.when(counted.nonEmpty)(Tally(status, Count.counted(counted)))
      },
      edges = read.edges
        .filter(edge => edge.kind.stance == Edge.Stance.Disagrees && (citedSet(edge.from) || citedSet(edge.to)))
        .distinct
        .sortBy(edge => (edge.from, edge.kind, edge.to)),
      searches = read.searches,
      reasons = reasoned.flatMap(target => article.reasons.get(target).map(text => Reason(target, text))),
      drift = drift,
      critiques = read.critiques
    )

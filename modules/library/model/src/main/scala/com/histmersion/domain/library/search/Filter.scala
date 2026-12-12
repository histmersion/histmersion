package com.histmersion
package domain.library.search

import domain.kernel.geo.{Latitude, LatLon, Longitude}
import domain.kernel.time.{Period, Year}
import domain.library.sources.Source
import domain.library.verified.search.{
  Bounds as ProvedBounds,
  Filter as Proved,
  Moment,
  Sort as ProvedSort,
  Token,
  Tokens
}
import kernel.{Newtype, Words as Folded}

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.annotation.tailrec
import scala.math.Ordering.Implicits.infixOrderingOps

final case class Filter(
    words: Option[Filter.Words],
    title: Option[Filter.TitlePart],
    tags: Vector[Filter.Tag],
    authors: Vector[Filter.AuthorPart],
    places: Vector[Filter.PlaceWord],
    topics: Vector[Filter.Topic],
    statuses: Vector[Source.Status],
    years: Filter.Bounds,
    span: Filter.Bounds,
    box: Option[Filter.Box],
    sort: Filter.Sort
):
  private[library] def findingCriteria: Boolean =
    span.bounded || box.isDefined || places.nonEmpty || tags.nonEmpty

  private[library] def placeCriteria: Boolean = box.isDefined || places.nonEmpty || tags.nonEmpty

  def narrowing: Option[Filter] =
    Option.when(
      words.isDefined || title.isDefined || tags.nonEmpty || authors.nonEmpty || places.nonEmpty || topics.nonEmpty ||
        statuses.nonEmpty || years.bounded || span.bounded || box.isDefined
    )(this)

  def untitled: Filter =
    Filter(
      words = words,
      title = None,
      tags = tags,
      authors = authors,
      places = places,
      topics = topics,
      statuses = statuses,
      years = years,
      span = span,
      box = box,
      sort = sort
    )

  private[library] def spanning(bounds: Filter.Bounds): Filter =
    Filter(
      words = words,
      title = title,
      tags = tags,
      authors = authors,
      places = places,
      topics = topics,
      statuses = statuses,
      years = years,
      span = bounds,
      box = box,
      sort = sort
    )

  private[library] def sourceOnly: Filter =
    Filter(
      words = words,
      title = title,
      tags = Vector.empty,
      authors = authors,
      places = Vector.empty,
      topics = topics,
      statuses = statuses,
      years = years,
      span = Filter.Bounds.open,
      box = None,
      sort = sort
    )

object Filter:
  type Words = Words.T
  object Words extends Newtype[String, Pure]:
    def trimmed(asked: Words): Option[Words] = Some(unwrap(asked).trim).filter(_.nonEmpty).map(carry)

    extension (words: Words)
      def terms: Terms =
        Terms.carried(
          unwrap(words)
            .split("\\s+")
            .toVector
            .map(_.replace("\"", "").trim)
            .filterNot(term =>
              term.isEmpty || term.startsWith("-") || Terms.joiners.contains(term.toLowerCase(Locale.ROOT))
            )
        )

  type Terms = Terms.T
  object Terms extends Newtype[String, Pure]:
    private[search] def joiners: Set[String] = Set("or", "and")
    private[search] def carried(terms: Vector[String]): Terms = carry(terms.mkString(" "))
    extension (terms: Terms)
      private[library] def isEmpty: Boolean = unwrap(terms).isEmpty
      private[library] def foundAcross(texts: Vector[Folded.Text]): Boolean =
        !isEmpty && Folded.of(terms).found(Vector(texts))(identity).nonEmpty
      private[library] def foundIn[A](texts: Vector[A])(using lift: Newtype.Lift[A, String, ?]): Boolean =
        !isEmpty && texts.exists(text => Folded.of(terms).found(Vector(text))(one => Vector(Folded.text(one))).nonEmpty)

  type TitlePart = TitlePart.T
  object TitlePart extends Newtype[String, Pure]:
    def trimmed(asked: TitlePart): Option[TitlePart] = Some(unwrap(asked).trim).filter(_.nonEmpty).map(carry)

  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]:
    def listed(asked: Tag): Vector[Tag] = pieces(unwrap(asked)).map(carry)

  type AuthorPart = AuthorPart.T
  object AuthorPart extends Newtype[String, Pure]:
    def listed(asked: AuthorPart): Vector[AuthorPart] = pieces(unwrap(asked)).map(carry)

  type PlaceWord = PlaceWord.T
  object PlaceWord extends Newtype[String, Pure]:
    def listed(asked: PlaceWord): Vector[PlaceWord] = pieces(unwrap(asked)).map(carry)
    def trimmed(asked: PlaceWord): Option[PlaceWord] = Some(unwrap(asked).trim).filter(_.nonEmpty).map(carry)

  type Topic = Topic.T
  object Topic extends Newtype[String, Pure]:
    def listed(asked: Topic): Vector[Topic] = pieces(unwrap(asked)).map(carry)

  type StatusWord = StatusWord.T
  object StatusWord extends Newtype[String, Pure]:
    def listed(asked: StatusWord): Vector[StatusWord] = pieces(unwrap(asked)).map(carry)

    def status(word: StatusWord): Option[Source.Status] = unwrap(word).toLowerCase(Locale.ROOT) match
      case "foundational" => Some(Source.Status.Foundational)
      case "current"      => Some(Source.Status.Current)
      case "contested"    => Some(Source.Status.Contested)
      case "superseded"   => Some(Source.Status.Superseded)
      case "debunked"     => Some(Source.Status.Debunked)
      case "retracted"    => Some(Source.Status.Retracted)
      case "unassessed"   => Some(Source.Status.Unassessed)
      case _              => None

  type SortWord = SortWord.T
  object SortWord extends Newtype[String, Pure]:
    def sort(word: SortWord): Option[Sort] = unwrap(word).trim.toLowerCase(Locale.ROOT).replace("_", "") match
      case "relevance" | "rank"              => Some(Sort.Relevance)
      case "cited" | "citations"             => Some(Sort.Cited)
      case "period" | "periodstart" | "time" => Some(Sort.PeriodStart)
      case "year" | "newest"                 => Some(Sort.Newest)
      case "oldest"                          => Some(Sort.Oldest)
      case "title"                           => Some(Sort.Title)
      case _                                 => None

  private def pieces(asked: String): Vector[String] = asked.split(",").toVector.map(_.trim).filter(_.nonEmpty)

  final case class Bounds(lower: Option[Year], upper: Option[Year]):
    private[library] def bounded: Boolean = lower.isDefined || upper.isDefined

    private[library] def admits(year: Option[Year]): Boolean =
      !bounded || year.exists(found => lower.forall(_ <= found) && upper.forall(found <= _))

    private[library] def meets(period: Period): Boolean =
      bounded && lower.forall(_ <= period.end) && upper.forall(period.start <= _)

  object Bounds:
    def open: Bounds = Bounds(lower = None, upper = None)

  final case class Box(west: Longitude, south: Latitude, east: Longitude, north: Latitude):
    private[library] def crossesAntimeridian: Boolean = east < west

    private[library] def holds(point: LatLon): Boolean =
      val latitude = south <= point.latitude && point.latitude <= north
      val longitude =
        if crossesAntimeridian then west <= point.longitude || point.longitude <= east
        else west <= point.longitude && point.longitude <= east
      latitude && longitude

  enum Sort derives CanEqual:
    case Relevance, Cited, PeriodStart, Newest, Oldest, Title

  def everything: Filter =
    Filter(
      words = None,
      title = None,
      tags = Vector.empty,
      authors = Vector.empty,
      places = Vector.empty,
      topics = Vector.empty,
      statuses = Vector.empty,
      years = Bounds.open,
      span = Bounds.open,
      box = None,
      sort = Sort.Relevance
    )

  def normalised(filter: Filter): Filter =
    val tags = Ranked(filter.tags)(tag => Folded.text(tag))
    val authors = Ranked(filter.authors)(author => Folded.text(author))
    val places = Ranked(filter.places)(identity)
    val topics = Ranked(filter.topics)(topic => Folded.text(topic))
    val statuses = Ranked(filter.statuses)(_.ordinal)
    val years = Moments(filter.years)
    val span = Moments(filter.span)
    val normal = Proved.normalised(
      Proved.of(
        worded = filter.words.isDefined,
        tags = tags.tokens,
        authors = authors.tokens,
        places = places.tokens,
        topics = topics.tokens,
        statuses = statuses.tokens,
        years = years.bounds,
        span = span.bounds,
        sort = proved(filter.sort)
      )
    )
    Filter(
      words = filter.words,
      title = filter.title,
      tags = tags.kept(normal.tags),
      authors = authors.kept(normal.authors),
      places = places.kept(normal.places),
      topics = topics.kept(normal.topics),
      statuses = statuses.kept(normal.statuses),
      years = years.kept(normal.years),
      span = span.kept(normal.span),
      box = filter.box,
      sort = sorted(normal.sort)
    )

  private def proved(sort: Sort): ProvedSort = sort match
    case Sort.Relevance   => ProvedSort.Relevance
    case Sort.Cited       => ProvedSort.Cited
    case Sort.PeriodStart => ProvedSort.PeriodStart
    case Sort.Newest      => ProvedSort.Newest
    case Sort.Oldest      => ProvedSort.Oldest
    case Sort.Title       => ProvedSort.Title

  private def sorted(sort: ProvedSort): Sort = sort match
    case ProvedSort.Relevance   => Sort.Relevance
    case ProvedSort.Cited       => Sort.Cited
    case ProvedSort.PeriodStart => Sort.PeriodStart
    case ProvedSort.Newest      => Sort.Newest
    case ProvedSort.Oldest      => Sort.Oldest
    case ProvedSort.Title       => Sort.Title

  final private class Ranked[A, K: Ordering](values: Vector[A])(key: A -> K):
    private val keys: Vector[K] = values.map(key).distinct.sorted
    private val first: Map[K, A] = values.reverse.map(value => key(value) -> value).toMap

    def tokens: Tokens = added(values.toList, Tokens.none)

    @tailrec private def added(rest: List[A], tokens: Tokens): Tokens = rest match
      case value :: more => added(more, Tokens.adding(tokens, token(keys.indexOf(key(value)))))
      case Nil           => tokens

    def kept(normal: Tokens): Vector[A] =
      keys.indices.toVector.filter(rank => Tokens.holds(normal, token(rank))).flatMap(rank => first.get(keys(rank)))

    private def token(rank: Int): Token = Token(BigInt(rank))

  final private class Moments(asked: Bounds):
    private val years: Vector[Year] = (asked.lower.toVector ++ asked.upper.toVector).distinct.sorted

    def bounds: ProvedBounds = (asked.lower, asked.upper) match
      case (Some(lower), Some(upper)) => ProvedBounds.between(lower = moment(lower), upper = moment(upper))
      case (Some(lower), None)        => ProvedBounds.from(moment(lower))
      case (None, Some(upper))        => ProvedBounds.until(moment(upper))
      case (None, None)               => ProvedBounds.open

    def kept(normal: ProvedBounds): Bounds =
      Bounds(
        lower = Option.when(ProvedBounds.hasLower(normal))(year(ProvedBounds.lowerOr(normal, Moment(-1L)))).flatten,
        upper = Option.when(ProvedBounds.hasUpper(normal))(year(ProvedBounds.upperOr(normal, Moment(-1L)))).flatten
      )

    private def moment(year: Year): Moment = Moment(years.indexOf(year).toLong)

    private def year(moment: Moment): Option[Year] = years.lift(moment.year.toInt)

package com.histmersion
package domain.library.search

import domain.catalogue.places.Place
import domain.kernel.database.ReadTx
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.findings.Finding
import domain.library.sources.Source
import kernel.{Newtype, Words}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.{Not, Pure}
import io.github.iltotore.iron.constraint.numeric.{Negative, Positive}

object Search:
  type Snippet = Snippet.T
  object Snippet extends Newtype[String, Pure]

  type Heading = Heading.T
  object Heading extends Newtype[String, Pure]

  type SnippetWords = SnippetWords.T
  object SnippetWords extends Newtype[Int, Pure]:
    private[search] def counted(chars: Int): SnippetWords = carry((chars / 6).max(1))

  type SnippetChars = SnippetChars.T
  object SnippetChars extends Newtype[Int, Pure]:
    extension (chars: SnippetChars) def words: SnippetWords = SnippetWords.counted(unwrap(chars))

  type Points = Points.T
  object Points extends Newtype[Int, Positive]:
    extension (points: Points)
      private[search] def capped(size: Paging.Size): Paging.Size =
        Paging.Size.lift.parsed(points).toOption.fold(size)(Ordering[Paging.Size].min(_, size))

  final case class Limits(page: Paging.Size, most: Paging.Size, snippet: SnippetChars, points: Points):
    def paging(limit: Option[Paging.Asked], from: Option[Paging.Asked]): Paging =
      Paging(size = Ordering[Paging.Size].min(Paging.Asked.size(limit, page), most), from = offset(from))

    def feed(limit: Option[Paging.Asked], from: Option[Paging.Asked]): Paging =
      Paging(size = points.capped(Ordering[Paging.Size].min(Paging.Asked.size(limit, most), most)), from = offset(from))

    private def offset(from: Option[Paging.Asked]): Paging.Offset =
      from.flatMap(asked => Paging.Offset.lift.parsed(asked).toOption).getOrElse(Paging.Offset(0))

  enum Text derives CanEqual:
    case Unmatched
    case Matched(snippet: Option[Snippet], heading: Option[Heading])

  final case class Row(source: Source, text: Text)

  final case class Placed(finding: Finding, places: Vector[Place.Id])

  enum Reach derives CanEqual:
    case Within(label: Place.Label, ids: Vector[Place.Id])
    case Named(ids: Vector[Place.Id])

  type Generation = Generation.T
  object Generation extends Newtype[Long, Pure]

  type Ord = Ord.T
  object Ord extends Newtype[String, Pure]

  type Rank = Rank.T
  object Rank extends Newtype[String, Pure]

  final case class Chunk(citekey: Citekey, ord: Ord, rank: Rank, top: Rank)

  enum Chunks derives CanEqual:
    case Unread
    case Read(best: Vector[Chunk])

  enum Linked derives CanEqual:
    case Anything
    case Only(citekeys: Vector[Citekey])

  object Linked:
    extension (linked: Linked)
      private[library] def admits(citekey: Citekey): Boolean = linked match
        case Anything       => true
        case Only(citekeys) => citekeys.contains(citekey)

  trait Goals:
    def linked(goal: Filter.Goal): Either[Problems, Vector[Citekey]]

  object Goals:
    extension (goals: Goals)
      def restriction(goal: Option[Filter.Goal]): Either[Problems, Linked] =
        goal.fold[Either[Problems, Linked]](Right(Linked.Anything))(one =>
          goals.linked(one).map(citekeys => Linked.Only(citekeys.distinct.sorted))
        )

  final case class Scope(
      places: Map[Filter.PlaceWord, Reach],
      chunks: Chunks = Chunks.Unread,
      linked: Linked = Linked.Anything
  ):
    private[library] def labelOf(word: Filter.PlaceWord): Place.Label = places.get(word) match
      case Some(Reach.Within(label, _)) => label
      case Some(Reach.Named(_)) | None  => Place.Label.lift.carried(word)

  enum Why derives CanEqual:
    case TitleMatches(words: Filter.Words)
    case SummaryMatches(words: Filter.Words)
    case TextMatches(words: Filter.Words)
    case Tagged(tag: Filter.Tag)
    case Authored(author: Source.Author)
    case InRegion(region: Source.Region)
    case OnTopic(topic: Filter.Topic)
    case HasStatus(status: Source.Status)
    case Published(year: Year)
    case InPeriod(period: Period)

  final case class Match(finding: Finding, places: Vector[Place.Label], why: Vector[Match.Why])

  object Match:
    enum Why derives CanEqual:
      case InPeriod, InBox
      case AtPlace(label: Place.Label)
      case Tagged(tag: Filter.Tag)

  final case class Hit(source: Source, text: Text, matched: Vector[Match], why: Vector[Why])

  final case class Found(hits: Vector[Hit], total: Paging.Total, from: Paging.Offset)

  final case class Selection(total: Paging.Total, sources: Vector[Source])

  object Selection:
    type Most = Most.T
    object Most extends Newtype[Int, Not[Negative]]:
      extension (most: Most) def first[A](all: Vector[A]): Vector[A] = all.take(unwrap(most))

  final case class Membership(total: Paging.Total, members: Set[Citekey])

  trait Repository:
    def selection(filter: Filter, scope: Scope, most: Selection.Most)(using ReadTx): Either[Problems, Selection]
    def membership(filter: Filter, scope: Scope, citekeys: Vector[Citekey])(using
        ReadTx
    ): Either[Problems, Membership]
    def sources(filter: Filter, scope: Scope, page: Paging, words: SnippetWords)(using
        ReadTx
    ): Either[Problems, Paging.Paged[Row]]
    def findings(citekeys: Vector[Citekey])(using ReadTx): Either[Problems, Vector[Placed]]
    def spots(filter: Filter, scope: Scope, page: Paging)(using ReadTx): Either[Problems, Paging.Paged[Spot]]
    def links(using ReadTx): Either[Problems, Vector[SourcePlaces.Link]]
    def periods(unit: Histogram.Unit, filter: Filter, scope: Scope)(using
        ReadTx
    ): Either[Problems, Vector[Histogram.Span]]
    def facets(field: Facet.Field, filter: Filter, scope: Scope)(using ReadTx): Either[Problems, Vector[Facet.Counted]]
    def generation(using ReadTx): Either[Problems, Generation]
    def chunks(words: Filter.Words)(using ReadTx): Either[Problems, Vector[Chunk]]
    def rows(unit: Histogram.Unit, filter: Filter, scope: Scope, places: Tree.Places)(using
        ReadTx
    ): Either[Problems, Vector[Tree.Row]]
    def undated(unit: Histogram.Unit, filter: Filter, scope: Scope)(using ReadTx): Either[Problems, Histogram.Count]

  def relevant(wanted: Filter, placed: Vector[Placed], scope: Scope): Vector[Placed] =
    val asked = askedOf(wanted)
    if !asked.findingCriteria then Vector.empty
    else
      val reach = reachOf(scope)
      placed.filter(one => findingWhy(asked, one, reach, scope).nonEmpty)

  def found(
      wanted: Filter,
      rows: Paging.Paged[Row],
      placed: Vector[Placed],
      labelled: Vector[Place],
      scope: Scope,
      page: Paging
  ): Found =
    val asked = askedOf(wanted)
    val reach = reachOf(scope)
    val ranked = labelled.zipWithIndex.map((place, rank) => place.id -> (rank, place.label)).toMap
    val bySource = placed.groupBy(_.finding.citekey)
    Found(
      hits = rows.items.map { row =>
        Hit(
          source = row.source,
          text = row.text,
          matched =
            if !asked.findingCriteria then Vector.empty
            else
              bySource
                .getOrElse(row.source.citekey, Vector.empty)
                .flatMap { one =>
                  val why = findingWhy(asked, one, reach, scope)
                  Option.when(why.nonEmpty)(Match(finding = one.finding, places = labels(one, ranked), why = why))
                }
          ,
          why = why(asked, row)
        )
      },
      total = rows.total,
      from = page.from
    )

  private def labels(placed: Placed, ranked: Map[Place.Id, (Int, Place.Label)]): Vector[Place.Label] =
    placed.places.distinct.flatMap(ranked.get).sortBy((rank, _) => rank).map((_, label) => label)

  private def reachOf(scope: Scope): Map[Filter.PlaceWord, Set[Place.Id]] =
    scope.places.collect { case (word, Reach.Within(_, ids)) => word -> ids.toSet }

  private def askedOf(wanted: Filter): Filter =
    val normal = Filter.normalised(wanted)
    wanted.modify(_.years).setTo(normal.years).modify(_.span).setTo(normal.span).modify(_.sort).setTo(normal.sort)

  private def same[A, B](one: A, other: B)(using Newtype.Lift[A, String, ?], Newtype.Lift[B, String, ?]): Boolean =
    Ordering[Words.Text].equiv(Words.text(one), Words.text(other))

  private def holding[A, Q](texts: Vector[A], part: Q)(using
      Newtype.Lift[A, String, ?],
      Newtype.Lift[Q, String, ?]
  ): Option[A] =
    Words.whole(part).found(texts)(text => Vector(Words.text(text))).headOption

  def why(asked: Filter, row: Row): Vector[Why] =
    val source = row.source
    val text = asked.words.toVector.flatMap { words =>
      val terms = words.terms
      Vector(
        Option.when(terms.foundIn(Vector(source.title)))(Why.TitleMatches(words)),
        Option.when(terms.foundIn(source.summary.toVector))(Why.SummaryMatches(words)),
        Option.when(row.text != Text.Unmatched)(Why.TextMatches(words))
      ).flatten
    }
    text ++
      asked.tags.filter(tag => source.tags.exists(same(_, tag))).map(Why.Tagged(_)) ++
      asked.authors.flatMap(part => holding(source.authors, part)).map(Why.Authored(_)) ++
      asked.places.flatMap(word => holding(source.regions, word)).map(Why.InRegion(_)) ++
      asked.topics.filter(topic => source.topics.exists(same(_, topic))).map(Why.OnTopic(_)) ++
      asked.statuses.filter(_ == source.status).map(Why.HasStatus(_)) ++
      source.year.filter(year => asked.years.bounded && asked.years.admits(Some(year))).map(Why.Published(_)) ++
      source.period.filter(asked.span.meets).map(Why.InPeriod(_))

  private def findingWhy(
      asked: Filter,
      placed: Placed,
      reach: Map[Filter.PlaceWord, Set[Place.Id]],
      scope: Scope
  ): Vector[Match.Why] =
    val finding = placed.finding
    Option.when(finding.period.exists(asked.span.meets))(Match.Why.InPeriod).toVector ++
      Option.when(asked.box.exists(box => finding.point.exists(box.holds)))(Match.Why.InBox).toVector ++
      asked.places
        .filter(word =>
          reach.get(word).exists(ids => placed.places.exists(ids.contains)) ||
            holding(finding.region.toVector, word).isDefined
        )
        .map(word => Match.Why.AtPlace(scope.labelOf(word))) ++
      asked.tags.filter(tag => finding.tags.exists(same(_, tag))).map(Match.Why.Tagged(_))

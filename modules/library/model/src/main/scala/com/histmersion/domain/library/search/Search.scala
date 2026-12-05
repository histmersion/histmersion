package com.histmersion.domain.library.search

import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.{Newtype, Words}
import io.github.iltotore.iron.constraint.any.Pure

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

  final case class Limits(page: Paging.Size, most: Paging.Size, snippet: SnippetChars):
    def paging(limit: Option[Paging.Asked], from: Option[Paging.Asked]): Paging =
      Paging(
        size = Ordering[Paging.Size].min(Paging.Asked.size(limit, page), most),
        from = from.flatMap(asked => Paging.Offset.lift.parsed(asked).toOption).getOrElse(Paging.Offset(0))
      )

  enum Text derives CanEqual:
    case Unmatched
    case Matched(snippet: Option[Snippet], heading: Option[Heading])

  final case class Row(source: Source, text: Text)

  final case class Placed(finding: Finding, places: Vector[Place.Id])

  enum Reach derives CanEqual:
    case Within(label: Place.Label, ids: Vector[Place.Id])
    case Named(ids: Vector[Place.Id])

  final case class Scope(places: Map[Filter.PlaceWord, Reach]):
    private[library] def within(word: Filter.PlaceWord): Option[Vector[Place.Id]] = places.get(word).collect {
      case Reach.Within(_, ids) => ids
    }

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

  trait Repository:
    def sources(filter: Filter, scope: Scope, page: Paging, words: SnippetWords)(using
        ReadTx
    ): Either[Problems, Paging.Paged[Row]]
    def findings(citekeys: Vector[Citekey])(using ReadTx): Either[Problems, Vector[Placed]]

  def found(
      wanted: Filter,
      rows: Paging.Paged[Row],
      placed: Vector[Placed],
      labelled: Vector[Place],
      scope: Scope,
      page: Paging
  ): Found =
    val normal = Filter.normalised(wanted)
    val asked = Filter(
      words = wanted.words,
      title = wanted.title,
      tags = wanted.tags,
      authors = wanted.authors,
      places = wanted.places,
      topics = wanted.topics,
      statuses = wanted.statuses,
      years = normal.years,
      span = normal.span,
      box = wanted.box,
      sort = normal.sort
    )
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
                .map(one => matched(asked, one, labelled, scope))
                .filter(_.why.nonEmpty)
          ,
          why = why(asked, row)
        )
      },
      total = rows.total,
      from = page.from
    )

  private def matched(asked: Filter, placed: Placed, labelled: Vector[Place], scope: Scope): Match =
    Match(
      finding = placed.finding,
      places = labelled.filter(place => placed.places.contains(place.id)).map(_.label),
      why = findingWhy(asked, placed, scope)
    )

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

  def findingWhy(asked: Filter, placed: Placed, scope: Scope): Vector[Match.Why] =
    val finding = placed.finding
    Option.when(finding.period.exists(asked.span.meets))(Match.Why.InPeriod).toVector ++
      Option.when(asked.box.exists(box => finding.point.exists(box.holds)))(Match.Why.InBox).toVector ++
      asked.places
        .filter(word =>
          scope.within(word).exists(ids => placed.places.exists(ids.contains)) ||
            holding(finding.region.toVector, word).isDefined
        )
        .map(word => Match.Why.AtPlace(scope.labelOf(word))) ++
      asked.tags.filter(tag => finding.tags.exists(same(_, tag))).map(Match.Why.Tagged(_))

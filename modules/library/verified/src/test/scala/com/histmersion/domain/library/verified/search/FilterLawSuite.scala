package com.histmersion
package domain.library.verified.search

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}
import stainless.collection.{Cons, List as Items, Nil}
import stainless.lang.{None as Absent, Option as Maybe, Some as Present}

final class FilterLawSuite extends FunSuite:
  private def items[A](values: List[A]): Items[A] =
    values.foldRight[Items[A]](Nil[A]())((head, tail) => Cons(head, tail))

  private def scalaItems[A](values: Items[A]): List[A] = values match
    case Cons(head, tail) => head :: scalaItems(tail)
    case _                => List.empty

  private def maybe[A](value: Option[A]): Maybe[A] = value.fold[Maybe[A]](Absent[A]())(Present(_))

  private def token: Gen[Token] = Gen.choose(0, 6).map(id => Token(BigInt(id)))
  private def tokenList: Gen[List[Token]] = Gen.choose(0, 5).flatMap(Gen.listOfN(_, token))
  private def tokens: Gen[Tokens] = tokenList.map(values => Tokens(items(values)))
  private def moment: Gen[Moment] = Gen.choose(-5L, 5L).map(Moment(_))
  private def bounds: Gen[Bounds] =
    for
      lower <- Gen.option(moment)
      upper <- Gen.option(moment)
    yield Bounds(lower = maybe(lower), upper = maybe(upper))
  private def interval: Gen[Interval] =
    for
      start <- moment
      length <- Gen.choose(0L, 4L)
    yield Interval(start = start, end = Moment(start.year + length))

  private def filters: Gen[Filter] =
    for
      words <- Gen.option(token)
      title <- Gen.option(token)
      tags <- tokens
      authors <- tokens
      places <- tokens
      topics <- tokens
      statuses <- tokens
      years <- bounds
      span <- bounds
      box <- Gen.option(token)
      sort <- Gen.oneOf(Sort.values.toIndexedSeq)
    yield Filter(
      words = maybe(words),
      title = maybe(title),
      tags = tags,
      authors = authors,
      places = places,
      topics = topics,
      statuses = statuses,
      years = years,
      span = span,
      box = maybe(box),
      sort
    )

  private def candidates: Gen[Candidate] =
    for
      wordHits <- tokenList
      titleHits <- tokenList
      tags <- tokenList
      authorHits <- tokenList
      placeHits <- tokenList
      topics <- tokenList
      status <- token
      year <- Gen.option(moment)
      periods <- Gen.choose(0, 3).flatMap(Gen.listOfN(_, interval))
      boxHits <- tokenList
    yield Candidate(
      wordHits = items(wordHits),
      titleHits = items(titleHits),
      tags = items(tags),
      authorHits = items(authorHits),
      placeHits = items(placeHits),
      topics = items(topics),
      status,
      maybe(year),
      items(periods),
      boxHits = items(boxHits)
    )

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(5_000), property)
    assert(result.passed, result.status.toString)

  private def plain(filter: Filter, candidate: Candidate): Boolean =
    def year(moment: Maybe[Moment]): Option[Long] = moment match
      case Present(value) => Some(value.year)
      case _              => None
    def ordered(bounds: Bounds): (Option[Long], Option[Long]) =
      (year(bounds.lower), year(bounds.upper)) match
        case (Some(a), Some(b)) => (Some(a.min(b)), Some(a.max(b)))
        case other              => other
    def admits(bounds: Bounds, year: Option[Long]): Boolean = ordered(bounds) match
      case (None, None)   => true
      case (lower, upper) => year.exists(y => lower.forall(_ <= y) && upper.forall(y <= _))
    def meets(bounds: Bounds, periods: List[Interval]): Boolean = ordered(bounds) match
      case (None, None)   => true
      case (lower, upper) =>
        periods.exists(p => lower.forall(_ <= p.end.year) && upper.forall(p.start.year <= _))
    def present(criterion: Maybe[Token], hits: Items[Token]): Boolean = criterion match
      case Present(value) => scalaItems(hits).contains(value)
      case _              => true
    def all(criterion: Tokens, hits: Items[Token]): Boolean =
      scalaItems(criterion.items).forall(scalaItems(hits).contains)
    def any(criterion: Tokens, hits: Items[Token]): Boolean =
      val wanted = scalaItems(criterion.items)
      wanted.isEmpty || wanted.exists(scalaItems(hits).contains)
    present(filter.words, candidate.wordHits) && present(filter.title, candidate.titleHits) &&
    all(filter.tags, candidate.tags) && any(filter.authors, candidate.authorHits) &&
    any(filter.places, candidate.placeHits) && all(filter.topics, candidate.topics) &&
    any(filter.statuses, Cons(candidate.status, Nil())) && admits(filter.years, year(candidate.year)) &&
    meets(filter.span, scalaItems(candidate.periods)) && present(filter.box, candidate.boxHits)

  test("normalisation is idempotent and its result is normal"):
    holds(Prop.forAll(filters) { filter =>
      val normal = Filter.normalised(filter)
      Filter.isNormal(normal) && Filter.normalised(normal).equals(normal)
    })

  test("a normal filter is its own normal form"):
    holds(Prop.forAll(filters)(filter => !Filter.isNormal(filter) || Filter.normalised(filter).equals(filter)))

  test("normalisation selects the same sources"):
    holds(Prop.forAll(filters, candidates) { (filter, candidate) =>
      Filter.selects(Filter.normalised(filter), candidate) == Filter.selects(filter, candidate)
    })

  test("the selection is what the criteria say, read plainly"):
    holds(
      Prop.forAll(filters, candidates)((filter, candidate) =>
        Filter.selects(filter, candidate) == plain(filter, candidate)
      )
    )

  test("normalisation keeps the order"):
    holds(Prop.forAll(filters)(filter => Filter.ordering(Filter.normalised(filter)).equals(Filter.ordering(filter))))

  test("examples: repeated tags collapse in order, reversed years turn round, relevance without words is cited"):
    val raw = Filter(
      words = Absent(),
      title = Absent(),
      tags = Tokens(items(List(Token(BigInt(3)), Token(BigInt(1)), Token(BigInt(3))))),
      authors = Tokens(Nil()),
      places = Tokens(Nil()),
      topics = Tokens(Nil()),
      statuses = Tokens(Nil()),
      years = Bounds(lower = Present(Moment(2000L)), upper = Present(Moment(1990L))),
      span = Bounds(lower = Absent(), upper = Present(Moment(-1200L))),
      box = Absent(),
      sort = Sort.Relevance
    )
    val normal = Filter.normalised(raw)
    assertEquals(scalaItems(normal.tags.items), List(Token(BigInt(1)), Token(BigInt(3))))
    assertEquals(normal.years, Bounds(lower = Present(Moment(1990L)), upper = Present(Moment(2000L))))
    assertEquals(normal.span, raw.span)
    assertEquals(normal.sort, Sort.Cited)

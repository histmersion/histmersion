package com.histmersion
package domain.library.verified.search

import stainless.collection.{Cons, List, Nil}
import stainless.lang.{None, Option, Some}
import stainless.lang.StaticChecks.*

final case class Filter(
    words: Option[Token],
    title: Option[Token],
    tags: Tokens,
    authors: Tokens,
    places: Tokens,
    topics: Tokens,
    statuses: Tokens,
    years: Bounds,
    span: Bounds,
    box: Option[Token],
    sort: Sort
):
  private[search] def sameAs(other: Filter): Boolean =
    Filter.sameToken(token = words, other = other.words) && Filter.sameToken(token = title, other = other.title) &&
      tags.sameAs(other.tags) && authors.sameAs(other.authors) && places.sameAs(other.places) &&
      topics.sameAs(other.topics) && statuses.sameAs(other.statuses) && years.sameAs(other.years) &&
      span.sameAs(other.span) && Filter.sameToken(token = box, other = other.box) &&
      Sort.same(sort = sort, other = other.sort)

object Filter:
  def of(
      worded: Boolean,
      tags: Tokens,
      authors: Tokens,
      places: Tokens,
      topics: Tokens,
      statuses: Tokens,
      years: Bounds,
      span: Bounds,
      sort: Sort
  ): Filter = {
    Filter(
      words = if worded then Some(Token(BigInt(0))) else None[Token](),
      title = None[Token](),
      tags = tags,
      authors = authors,
      places = places,
      topics = topics,
      statuses = statuses,
      years = years,
      span = span,
      box = None[Token](),
      sort = sort
    )
  }.ensuring(result =>
    result.words.isDefined == worded && result.title.isEmpty && result.box.isEmpty &&
      Sort.same(sort = result.sort, other = sort)
  )

  def normalised(filter: Filter): Filter = {
    Filter(
      words = filter.words,
      title = filter.title,
      tags = Tokens.normalised(filter.tags),
      authors = Tokens.normalised(filter.authors),
      places = Tokens.normalised(filter.places),
      topics = Tokens.normalised(filter.topics),
      statuses = Tokens.normalised(filter.statuses),
      years = Bounds.normalised(filter.years),
      span = Bounds.normalised(filter.span),
      box = filter.box,
      sort = Sort.effective(filter.sort, filter.words)
    )
  }.ensuring(result => isNormal(result) && (!isNormal(filter) || result.sameAs(filter)))

  def selects(filter: Filter, candidate: Candidate): Boolean = {
    assert(Tokens.allKept(filter.tags, candidate.tags))
    assert(Tokens.anyKept(filter.authors, candidate.authorHits))
    assert(Tokens.anyKept(filter.places, candidate.placeHits))
    assert(Tokens.allKept(filter.topics, candidate.topics))
    assert(Tokens.anyKept(filter.statuses, Cons(candidate.status, Nil[Token]())))
    assert(Bounds.meetsKept(filter.span, candidate.periods))
    matches(filter, candidate)
  }.ensuring(result => result == matches(filter, candidate) && result == matches(normalised(filter), candidate))

  def ordering(filter: Filter): Sort = {
    Sort.effective(filter.sort, filter.words)
  }.ensuring(result =>
    Sort.same(sort = result, other = Sort.effective(normalised(filter).sort, normalised(filter).words))
  )

  private[search] def isNormal(filter: Filter): Boolean =
    Tokens.isNormal(filter.tags) && Tokens.isNormal(filter.authors) && Tokens.isNormal(filter.places) &&
      Tokens.isNormal(filter.topics) && Tokens.isNormal(filter.statuses) && Bounds.isNormal(filter.years) &&
      Bounds.isNormal(filter.span) && Sort.same(sort = Sort.effective(filter.sort, filter.words), other = filter.sort)

  private def sameToken(token: Option[Token], other: Option[Token]): Boolean = (token, other) match
    case (Some(one), Some(another)) => one.id == another.id
    case _                          => token.isEmpty && other.isEmpty

  private def matches(filter: Filter, candidate: Candidate): Boolean =
    holds(filter.words, candidate.wordHits) && holds(filter.title, candidate.titleHits) &&
      Tokens.admitsAll(filter.tags, candidate.tags) && Tokens.admitsAny(filter.authors, candidate.authorHits) &&
      Tokens.admitsAny(filter.places, candidate.placeHits) && Tokens.admitsAll(filter.topics, candidate.topics) &&
      Tokens.admitsAny(filter.statuses, Cons(candidate.status, Nil[Token]())) &&
      Bounds.admits(filter.years, candidate.year) && Bounds.meetsAny(filter.span, candidate.periods) &&
      holds(filter.box, candidate.boxHits)

  private def holds(criterion: Option[Token], hits: List[Token]): Boolean = criterion match
    case Some(token) => hits.contains(token)
    case _           => true

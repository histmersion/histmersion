package com.histmersion.domain.library.verified.search

import stainless.lang.{Option, Some}
import stainless.lang.StaticChecks.*

enum Sort:
  case Relevance, Cited, PeriodStart, Newest, Oldest, Title

object Sort:
  def effective(sort: Sort, words: Option[Token]): Sort = {
    sort match
      case Sort.Relevance =>
        words match
          case Some(_) => Sort.Relevance
          case _       => Sort.Cited
      case Sort.Cited       => Sort.Cited
      case Sort.PeriodStart => Sort.PeriodStart
      case Sort.Newest      => Sort.Newest
      case Sort.Oldest      => Sort.Oldest
      case Sort.Title       => Sort.Title
  }.ensuring(result =>
    byRelevance(result) == (byRelevance(sort) && words.isDefined) &&
      (byRelevance(sort) || same(sort = result, other = sort))
  )

  private[search] def same(sort: Sort, other: Sort): Boolean = rank(sort) == rank(other)

  private def byRelevance(sort: Sort): Boolean = rank(sort) == BigInt(0)

  private def rank(sort: Sort): BigInt = sort match
    case Sort.Relevance   => BigInt(0)
    case Sort.Cited       => BigInt(1)
    case Sort.PeriodStart => BigInt(2)
    case Sort.Newest      => BigInt(3)
    case Sort.Oldest      => BigInt(4)
    case Sort.Title       => BigInt(5)

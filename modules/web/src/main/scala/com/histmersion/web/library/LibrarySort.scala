package com.histmersion
package web.library

import web.explore.Filter

enum LibrarySort(val order: Filter.Order, val label: String) derives CanEqual:
  case Relevance extends LibrarySort(Filter.Order.Relevance, "Relevance")
  case Newest extends LibrarySort(Filter.Order.Published, "Newest publication")
  case Oldest extends LibrarySort(Filter.Order.Oldest, "Oldest publication")
  case Title extends LibrarySort(Filter.Order.Title, "Title")
  case PeriodStart extends LibrarySort(Filter.Order.Period, "Period start")

  def word: String = order.word

object LibrarySort:
  def of(order: Option[Filter.Order]): LibrarySort =
    order.flatMap(chosen => values.find(_.order == chosen)).getOrElse(Relevance)

  def chosen(word: String): Option[Filter.Order] =
    values.find(_.word == word).map(_.order).filterNot(_ == Filter.Order.Relevance)

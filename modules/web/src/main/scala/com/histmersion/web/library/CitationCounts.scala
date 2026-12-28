package com.histmersion
package web.library

import api.library.citations.{Edge, Neighbor}

final case class CitationCounts(cites: Int, answers: Int)

object CitationCounts:
  def of(neighbors: Vector[Neighbor]): CitationCounts =
    CitationCounts(
      cites = neighbors.count(_.direction == Edge.Direction.Out),
      answers = neighbors.filter(ReadingPane.answering).map(_.citekey).distinct.size
    )

  def articles(count: Int): String = if count == 1 then "Cited in 1 article" else s"Cited in $count articles"

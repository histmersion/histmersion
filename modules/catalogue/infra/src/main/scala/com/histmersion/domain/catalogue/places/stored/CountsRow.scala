package com.histmersion.domain.catalogue.places.stored

final case class CountsRow(
    sources: Int,
    findings: Int,
    articles: Int,
    events: Int
)

object CountsRow:
  type Tuple = (Int, Int, Int, Int)
  def fromTuple(tuple: Tuple): CountsRow =
    CountsRow(sources = tuple._1, findings = tuple._2, articles = tuple._3, events = tuple._4)

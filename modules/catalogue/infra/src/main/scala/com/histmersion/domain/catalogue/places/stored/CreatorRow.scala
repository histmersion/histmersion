package com.histmersion.domain.catalogue.places.stored

final case class CreatorRow(
    creator: Option[String],
    createdAt: Option[String]
)

object CreatorRow:
  type Tuple = (Option[String], Option[String])
  def fromTuple(tuple: Tuple): CreatorRow =
    CreatorRow(creator = tuple._1, createdAt = tuple._2)

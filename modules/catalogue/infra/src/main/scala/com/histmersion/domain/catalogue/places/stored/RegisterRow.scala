package com.histmersion.domain.catalogue.places.stored

final case class RegisterRow(
    key: String,
    value: String
)

object RegisterRow:
  type Tuple = (String, String)
  def fromTuple(tuple: Tuple): RegisterRow =
    RegisterRow(key = tuple._1, value = tuple._2)

package com.histmersion.domain.catalogue.places.stored

final case class DescriptionRow(
    text: String,
    lang: LangText,
    importSource: String,
    importRef: String,
    importVersion: Option[String]
)

object DescriptionRow:
  type Tuple = ((String, LangText, String), (String, Option[String]))
  def fromTuple(tuple: Tuple): DescriptionRow =
    DescriptionRow(
      text = tuple._1._1,
      lang = tuple._1._2,
      importSource = tuple._1._3,
      importRef = tuple._2._1,
      importVersion = tuple._2._2
    )

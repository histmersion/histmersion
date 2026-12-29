package com.histmersion
package util.basemap

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

enum BaseMapSource(val word: BaseMapSource.Word) derives CanEqual:
  case Local extends BaseMapSource(BaseMapSource.Word("local"))
  case Online extends BaseMapSource(BaseMapSource.Word("online"))

object BaseMapSource:
  type Word = Word.T
  object Word extends Newtype[String, Pure]:
    private[basemap] def normal(word: Word): Word = carry(unwrap(word).trim.toLowerCase(Locale.ROOT))

  def chosen(asked: Word, status: Option[Basemap.Status]): BaseMapSource =
    values.find(_.word == Word.normal(asked)).getOrElse {
      val drawable = status.exists(found =>
        found.available == Basemap.Status.Available.Available && found.styles.exists(_.missing.isEmpty)
      )
      if drawable then Local else Online
    }

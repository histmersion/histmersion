package com.histmersion.domain.catalogue.places.stored

import com.histmersion.domain.catalogue.places.Place
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type LangText = LangText.T
object LangText extends Newtype[String, Pure]:
  def of(lang: Option[Place.Name.Lang]): LangText = carry(lang.fold("")(Place.Name.Lang.rawOf))

  extension (text: LangText) def lang: Option[Place.Name.Lang] = Place.Name.Lang.stored(unwrap(text))

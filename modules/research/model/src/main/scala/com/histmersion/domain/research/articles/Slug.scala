package com.histmersion.domain.research.articles

import com.histmersion.kernel.{Newtype, Refusal}
import io.github.iltotore.iron.constraint.string.Match
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale

type Slug = Slug.T

object Slug extends Newtype[String, Match["[a-z0-9][a-z0-9_.-]{0,120}"]]:
  type Asked = Asked.T
  object Asked extends Newtype[String, Pure]:
    def normalized(asked: Asked): Asked = carry(unwrap(asked).trim.toLowerCase(Locale.ROOT))

  def parsed(text: Asked): Either[Refusal[Slug], Slug] = Slug.lift.parsed(Asked.normalized(text))

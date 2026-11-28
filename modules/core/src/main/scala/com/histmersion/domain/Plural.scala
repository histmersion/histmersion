package com.histmersion
package domain

import io.github.iltotore.iron.constraint.any.Pure

object Plural:
  type Count = Count.T
  object Count extends Newtype[Long, Pure]

  type Noun = Noun.T
  object Noun extends Newtype[String, Pure]:
    extension (singular: Noun)
      def form(count: Long, plural: Noun = Noun("")): Noun =
        if count == 1 then singular
        else if plural.value.nonEmpty then plural
        else Noun(singular.value + "s")

      def counted(count: Long, plural: Noun = Noun("")): Noun =
        Noun(s"$count ${singular.form(count, plural).value}")

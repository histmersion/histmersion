package com.histmersion
package domain.media

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

object Asset:

  type Uid = Uid.T

  object Uid extends Newtype[java.util.UUID, Pure]

  object LinkTarget:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    val Event: Wire = Wire("event")
    val Finding: Wire = Wire("finding")
    val Place: Wire = Wire("place")
    val Source: Wire = Wire("source")
    val Article: Wire = Wire("article")
    val all: List[Wire] = List(Event, Finding, Place, Source, Article)

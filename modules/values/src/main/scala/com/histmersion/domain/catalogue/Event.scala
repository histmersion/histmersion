package com.histmersion
package domain.catalogue

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.string.Match
import com.histmersion.lint.{tolerated, LintRule}

object Event:

  type Id = Id.T

  object Id extends Newtype[String, Match["[a-z0-9][a-z0-9_.-]{0,120}"]]

  type Uid = Uid.T

  object Uid extends Newtype[java.util.UUID, Pure]

  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object EdgeKind:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    val Before: Wire = Wire("before")
    val Meets: Wire = Wire("meets")
    val Overlaps: Wire = Wire("overlaps")
    val During: Wire = Wire("during")
    val Starts: Wire = Wire("starts")
    val Finishes: Wire = Wire("finishes")
    val Equals: Wire = Wire("equals")
    val Causes: Wire = Wire("causes")
    val Enables: Wire = Wire("enables")
    val Triggers: Wire = Wire("triggers")
    val RespondsTo: Wire = Wire("responds_to")
    val FallsWithin: Wire = Wire("falls_within")
    val allen: Set[Wire] =
      Set(Before, Meets, Overlaps, During, Starts, Finishes, Equals)
    val causal: Set[Wire] = Set(Causes, Enables, Triggers, RespondsTo, FallsWithin)
    val all: List[Wire] =
      List(
        Before,
        Meets,
        Overlaps,
        During,
        Starts,
        Finishes,
        Equals,
        Causes,
        Enables,
        Triggers,
        RespondsTo,
        FallsWithin
      )

  object LinkStatus:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    val Proposed = "proposed"
    val Confirmed = "confirmed"
    val Rejected = "rejected"
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    val all: List[Wire] = List(Wire(Proposed), Wire(Confirmed), Wire(Rejected))

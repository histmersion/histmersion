package com.histmersion
package domain.automation

import io.github.iltotore.iron.constraint.any.Pure

object Manager:

  enum Kind(val wire: Kind.Wire) derives CanEqual:
    case Review extends Kind(Kind.Wire("review"))
    case Seed extends Kind(Kind.Wire("seed"))
    case Watch extends Kind(Kind.Wire("watch"))
    case Enrich extends Kind(Kind.Wire("enrich"))

  object Kind:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase(java.util.Locale.ROOT))

    def parse(s: Wire): Option[Kind] = values.find(_.wire == s.normalised)

  enum State(val wire: State.Wire) derives CanEqual:
    case Active extends State(State.Wire("active"))
    case Paused extends State(State.Wire("paused"))
    case Stopped extends State(State.Wire("stopped"))

  object State:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase(java.util.Locale.ROOT))

    def parse(s: Wire): Option[State] = values.find(_.wire == s.normalised)

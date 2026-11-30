package com.histmersion
package api.automation

import com.histmersion.api.given
import com.histmersion.api.json.Schema
import com.histmersion.api.json.NewtypeCodecs.given
import com.histmersion.util.json.JsonCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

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

  final case class Status(kind: Status.Wire, detail: Status.Detail) derives JsonCodec, KindlingsSchema, Schema

  object Status:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    type Detail = Detail.T
    object Detail extends Newtype[String, Pure]

    enum Kind(val wire: Wire, val prefix: String, val exact: Boolean) derives CanEqual:
      @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
      case Stopped extends Kind(Wire("stopped"), "stopped", true)
      @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
      case Paused extends Kind(Wire("paused"), "paused", false)
      @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
      case Budget extends Kind(Wire("budget"), "budget: ", false)
      @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
      case Starved extends Kind(Wire("starved"), "starved: ", false)
      @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
      case AtCapacity extends Kind(Wire("at-capacity"), "at capacity", false)
      @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
      case Idle extends Kind(Wire("idle"), "idle", true)
      @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
      case Queued extends Kind(Wire("queued"), "focus:", false)
      @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
      case Other extends Kind(Wire("other"), "", false)

      def matches(text: String): Boolean = if exact then text == prefix else text.startsWith(prefix)

    object Kind:
      def parse(s: Wire): Option[Kind] = values.find(_.wire == s)

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def apply(kind: Kind, detail: String = ""): Status = Status(kind.wire, Detail(detail))

    extension (s: Status)
      def is: Kind = Kind.parse(s.kind).getOrElse(Kind.Other)

      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def render: String = s"${s.is.prefix}${s.detail}"

      def appended(suffix: String): Status = parse(s.render + suffix)

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def parse(text: String): Status =
      val kind = Kind.values.find(k => k != Kind.Other && k.matches(text)).getOrElse(Kind.Other)
      Status(kind.wire, Detail(text.drop(kind.prefix.length)))

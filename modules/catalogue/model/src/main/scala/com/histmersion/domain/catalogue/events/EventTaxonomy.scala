package com.histmersion
package domain.catalogue.events

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

object EventTaxonomy:
  enum Group derives CanEqual:
    case Natural, Human

    def wire: Group.Wire = this match
      case Natural => Group.Wire.Natural
      case Human   => Group.Wire.Human

  object Group:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Wire = carry(raw)
      private[catalogue] def rawOf(value: Wire): String = unwrap(value)
      val Natural: Wire = carry("natural")
      val Human: Wire = carry("human")

  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Label = carry(raw)
    private[catalogue] def rawOf(value: Label): String = unwrap(value)

  private def pairs: Vector[(Event.Kind, Group)] = Vector(
    (Event.Kind.lifted("eruption"), Group.Natural),
    (Event.Kind.lifted("earthquake"), Group.Natural),
    (Event.Kind.lifted("tsunami"), Group.Natural),
    (Event.Kind.lifted("flood"), Group.Natural),
    (Event.Kind.lifted("drought"), Group.Natural),
    (Event.Kind.lifted("climate_event"), Group.Natural),
    (Event.Kind.lifted("epidemic"), Group.Natural),
    (Event.Kind.lifted("famine"), Group.Natural),
    (Event.Kind.lifted("natural_disaster"), Group.Natural),
    (Event.Kind.lifted("battle"), Group.Human),
    (Event.Kind.lifted("naval_battle"), Group.Human),
    (Event.Kind.lifted("siege"), Group.Human),
    (Event.Kind.lifted("war"), Group.Human),
    (Event.Kind.lifted("revolt"), Group.Human),
    (Event.Kind.lifted("treaty"), Group.Human),
    (Event.Kind.lifted("polity_formation"), Group.Human),
    (Event.Kind.lifted("collapse"), Group.Human),
    (Event.Kind.lifted("destruction"), Group.Human),
    (Event.Kind.lifted("migration"), Group.Human),
    (Event.Kind.lifted("invasion"), Group.Human),
    (Event.Kind.lifted("technological_change"), Group.Human),
    (Event.Kind.lifted("cultural_shift"), Group.Human),
    (Event.Kind.lifted("era"), Group.Human),
    (Event.Kind.lifted("construction"), Group.Human),
    (Event.Kind.lifted("founding"), Group.Human),
    (Event.Kind.lifted("event"), Group.Human)
  )

  private def byKind: Map[String, Group] =
    pairs.map((kind, group) => (Event.Kind.rawOf(kind), group)).toMap

  private def aliases: Map[String, String] = Map(
    "rebellion" -> "revolt",
    "uprising" -> "revolt",
    "revolt" -> "revolt",
    "naval_battle" -> "naval_battle",
    "sea_battle" -> "naval_battle",
    "volcanic_eruption" -> "eruption",
    "plague" -> "epidemic",
    "pandemic" -> "epidemic",
    "climate_change" -> "climate_event",
    "climatic_event" -> "climate_event",
    "reign" -> "era",
    "period" -> "era",
    "diplomatic_era" -> "era"
  )

  def canonical(kind: Event.Kind): Event.Kind = {
    val k = EventScale.normKind(Event.Kind.rawOf(kind))
    Event.Kind.lifted(aliases.getOrElse(k, if k.endsWith("_era") then "era" else k))
  }

  def group(kind: Event.Kind): Group = {
    val k = canonical(kind)
    byKind.getOrElse(Event.Kind.rawOf(k), Group.Human)
  }

  def label(kind: Event.Kind): Label =
    Label.lifted(Event.Kind.rawOf(canonical(kind)).replace('_', ' '))

  private[catalogue] def known: Vector[Event.Kind] = pairs.map(_._1).distinct

  def condition(filter: Option[Event.Query.Kind]): Option[Condition] =
    filter
      .map(f => Event.Query.Kind.rawOf(f).trim.toLowerCase(Locale.ROOT))
      .filter(_.nonEmpty)
      .map { f =>
        val natural: Vector[Event.Kind] =
          (pairs.collect { case (kind, group) if group == Group.Natural => Event.Kind.rawOf(kind) } ++
            aliases.collect {
              case (alias, target) if byKind.get(target).contains(Group.Natural) => alias
            }).distinct.sorted.map(Event.Kind.lifted)
        if f == "natural" then Condition(natural, negate = Condition.Negated.lifted(raw = false))
        else if f == "human" then Condition(natural, negate = Condition.Negated.lifted(raw = true))
        else
          val c = canonical(Event.Kind.lifted(f))
          Condition(
            (Vector(Event.Kind.rawOf(c)) ++ aliases.collect {
              case (alias, target) if target == Event.Kind.rawOf(c) => alias
            }).distinct.sorted.map(Event.Kind.lifted),
            negate = Condition.Negated.lifted(raw = false)
          )
      }

  final case class Condition(kinds: Vector[Event.Kind], negate: Condition.Negated)

  object Condition:
    type Negated = Negated.T
    object Negated extends Newtype[Boolean, Pure]:
      private[catalogue] def lifted(raw: Boolean): Negated = carry(raw)
      private[catalogue] def rawOf(value: Negated): Boolean = unwrap(value)

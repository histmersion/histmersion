package com.histmersion
package domain.catalogue.places

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

object PointAreas:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Count = carry(raw)
    private[catalogue] def rawOf(value: Count): Int = unwrap(value)
    def none: Count = carry(0)
    private[places] def sum(counts: Vector[Count]): Count = carry(counts.map(unwrap).sum)

  type Source = Source.T
  object Source extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Source = carry(raw)
    private[places] def rawOf(value: Source): String = unwrap(value)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[catalogue] def rawOf(value: Text): String = unwrap(value)
    private[places] def lifted(raw: String): Text = carry(raw)

  enum Dating derives CanEqual:
    case Dated, EndOnly, Undated

    private[places] def wire: String = this match
      case Dated   => "dated"
      case EndOnly => "end-only"
      case Undated => "undated"

  object Dating:
    private[catalogue] def of(startUnknown: Boolean, lowerOpen: Boolean, upperOpen: Boolean): Dating =
      if startUnknown then EndOnly else if lowerOpen && upperOpen then Undated else Dated

  final case class Group(source: Source, kind: Place.Kind, dating: Dating, places: Count)

  final case class Listed(
      id: Place.Id,
      label: Place.Label,
      source: Source,
      kind: Place.Kind,
      dating: Dating,
      findings: Count = Count.none,
      alone: Count = Count.none,
      pinned: Count = Count.none
  ):
    def detail: Text =
      val held = Count.rawOf(findings)
      val only = Count.rawOf(alone)
      val what = s"${Place.Label.rawOf(label)} (${Source.rawOf(source)} ${Place.Kind.rawOf(kind)}, ${dating.wire})"
      val holding =
        if held == 0 then ""
        else if only == 0 then
          s": ${counted(held, "finding")}, ${if held == 1 then "also" else "each also"} at another place"
        else if held == 1 then ": 1 finding, at no other place"
        else s": ${counted(held, "finding")}, $only of them at no other place"
      val kept =
        if Count.rawOf(pinned) > 0 then
          s" — kept: named by ${Count.rawOf(pinned)} attestation(s)/asset link(s)/place override(s); " +
            "move or reset those first"
        else ""
      Text.lifted(what + holding + kept)

  final case class Item(target: Text, detail: Text)

  final case class Listing(count: Count, items: Vector[Item])

  final case class Removal(removed: Count, remaining: Count, findings: Count, sources: Count):
    def line: Text =
      val matched =
        if Count.rawOf(findings) > 0 then
          s", ${counted(Count.rawOf(findings), "finding")} of ${counted(Count.rawOf(sources), "source")} " +
            "matched to places again"
        else ""
      val left = if Count.rawOf(remaining) > 0 then s", ${Count.rawOf(remaining)} still to remove" else ""
      Text.lifted(
        s"place-imported-point-area: ${Count.rawOf(removed)} point-only imported area(s) removed$matched$left"
      )

  object Removal:
    def none: Removal =
      Removal(removed = Count.none, remaining = Count.none, findings = Count.none, sources = Count.none)

  private[places] def counted(n: Int, singular: String): String =
    if n == 1 then s"1 $singular" else s"$n ${singular}s"

  def listing(groups: Vector[Group], holders: Vector[Listed], sample: Vector[Listed], limit: Count): Listing =
    val total = Count.sum(groups.map(_.places))
    if Count.rawOf(total) == 0 then Listing(Count.none, Vector.empty)
    else
      val groupItems = groups
        .sortBy(g => (Source.rawOf(g.source), Place.Kind.rawOf(g.kind), g.dating.ordinal))
        .map(g =>
          Item(
            target = Text.lifted(s"${Source.rawOf(g.source)} · ${Place.Kind.rawOf(g.kind)} · ${g.dating.wire}"),
            detail = Text.lifted(counted(Count.rawOf(g.places), "place"))
          )
        )
      val must = holders.sortBy(h => (-Count.rawOf(h.findings), Place.Id.rawOf(h.id)))
      val seen = must.map(_.id).toSet
      val room = (Count.rawOf(limit) - groupItems.size - must.size).max(0)
      val rest = sample.filterNot(listed => seen.contains(listed.id)).take(room)
      Listing(
        total,
        groupItems ++ (must ++ rest).map(l => Item(target = Text.lifted(Place.Id.rawOf(l.id)), detail = l.detail))
      )

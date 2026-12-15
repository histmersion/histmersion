package com.histmersion
package util.data.verified.exchange

import stainless.annotation.ghost
import stainless.lang.StaticChecks.*

final case class Ancestry(
    foreign: Mapping.Key,
    localized: Mapping.Key,
    current: Ancestry.Revision,
    previous: Ancestry.Revision,
    after: Ancestry.Revision,
    own: Boolean,
    deleted: Boolean,
    tombstone: Boolean
)

object Ancestry:
  sealed abstract class Revision
  object Revision:
    case object Absent extends Revision
    final case class Present(key: Mapping.Key) extends Revision

  sealed abstract class Decision
  object Decision:
    case object Insert extends Decision
    case object FastForward extends Decision
    case object Unchanged extends Decision
    case object KeepLocal extends Decision
    case object Conflict extends Decision
    case object SkipDeleted extends Decision
    case object Delete extends Decision
    case object RecordTombstone extends Decision

  def decide(input: Ancestry): Decision = {
    val result = classified(input)
    assert(deterministic(one = input, other = input))
    result
  }.ensuring(result =>
    if input.tombstone then
      input.current match
        case Revision.Absent =>
          if input.deleted then code(result) == 2 else code(result) == 7
        case Revision.Present(current) =>
          if input.own || same(one = input.previous, other = Revision.Present(input.foreign)) &&
            absent(input.after)
          then code(result) == 3
          else if same(one = input.after, other = Revision.Present(current)) then code(result) == 6
          else code(result) == 4
    else
      input.current match
        case Revision.Absent =>
          if input.deleted then code(result) == 5 else code(result) == 0
        case Revision.Present(current) =>
          if current.rank == input.localized.rank then code(result) == 2
          else if input.own || same(one = input.previous, other = Revision.Present(input.foreign)) then
            code(result) == 3
          else if same(one = input.after, other = Revision.Present(current)) then code(result) == 1
          else code(result) == 4
  )

  private def classified(input: Ancestry): Decision =
    val result: Decision = input.current match
      case Revision.Absent =>
        if input.tombstone then
          if input.deleted then (Decision.Unchanged: Decision) else (Decision.RecordTombstone: Decision)
        else if input.deleted then (Decision.SkipDeleted: Decision)
        else (Decision.Insert: Decision)
      case Revision.Present(current) =>
        if input.tombstone then
          if input.own || same(one = input.previous, other = Revision.Present(input.foreign)) && absent(input.after)
          then (Decision.KeepLocal: Decision)
          else if same(one = input.after, other = Revision.Present(current)) then (Decision.Delete: Decision)
          else (Decision.Conflict: Decision)
        else if current.rank == input.localized.rank then (Decision.Unchanged: Decision)
        else if input.own || same(one = input.previous, other = Revision.Present(input.foreign)) then
          (Decision.KeepLocal: Decision)
        else if same(one = input.after, other = Revision.Present(current)) then (Decision.FastForward: Decision)
        else (Decision.Conflict: Decision)
    result

  private def absent(value: Revision): Boolean = value match
    case Revision.Absent     => true
    case Revision.Present(_) => false

  private def same(one: Revision, other: Revision): Boolean = (one, other) match
    case (Revision.Absent, Revision.Absent)                                              => true
    case (Revision.Present(a), Revision.Present(b))                                      => a.rank == b.rank
    case (Revision.Absent, Revision.Present(_)) | (Revision.Present(_), Revision.Absent) => false

  private def code(value: Decision): BigInt = value match
    case Decision.Insert          => BigInt(0)
    case Decision.FastForward     => BigInt(1)
    case Decision.Unchanged       => BigInt(2)
    case Decision.KeepLocal       => BigInt(3)
    case Decision.Conflict        => BigInt(4)
    case Decision.SkipDeleted     => BigInt(5)
    case Decision.Delete          => BigInt(6)
    case Decision.RecordTombstone => BigInt(7)

  @ghost private def deterministic(one: Ancestry, other: Ancestry): Boolean = {
    require(
      one.foreign.rank == other.foreign.rank && one.localized.rank == other.localized.rank &&
        same(one = one.current, other = other.current) && same(one = one.previous, other = other.previous) &&
        same(one = one.after, other = other.after) && one.own == other.own && one.deleted == other.deleted &&
        one.tombstone == other.tombstone
    )
    true
  }.ensuring(result => result && code(classified(one)) == code(classified(other)))

package com.histmersion
package api.catalogue

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.api.json.TwoStates

final case class RegionNode(
    id: RegionNode.Id,
    label: RegionNode.Label,
    kind: RegionNode.Kind,
    period: Option[Period] = None,
    contested: RegionNode.Contested = RegionNode.Contested.Settled,
    withdrawn: RegionNode.Withdrawn = RegionNode.Withdrawn.Current
)

object RegionNode:
  type RootKindsText = RootKindsText.T
  object RootKindsText extends Newtype[String, Pure]

  type RootKinds = RootKindsValue
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type RootKindsValue = RootKindsText
  val RootKindsValue: RootKindsText.type = RootKindsText

  type Id = Id.T
  object Id extends Newtype[String, Pure]
  export Place.Label
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
  enum Contested derives CanEqual:
    case Contested, Settled
  object Contested extends TwoStates[Contested]:
    extension (contested: Contested) def contested: Boolean = contested == Contested
  enum Withdrawn derives CanEqual:
    case Withdrawn, Current
  object Withdrawn extends TwoStates[Withdrawn]:
    extension (withdrawn: Withdrawn) def withdrawn: Boolean = withdrawn == Withdrawn

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val RootKinds: Set[RootKinds] = Set(
    RootKindsText(Place.Kind.Region),
    RootKindsText(Place.Kind.Polity),
    RootKindsText("continent")
  )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def uncertainLabel(label: Label): Boolean =
    val l = (label).value.trim
    (l.startsWith("*") || l.contains("?") || l.toLowerCase(java.util.Locale.ROOT).startsWith("withdrawn"))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def rootEligible(n: RegionNode): Boolean =
    RootKinds.contains(RootKindsText((n.kind).value)) && !((n.withdrawn) == Withdrawn.Withdrawn) && !((uncertainLabel(
      n.label
    )) == (true))

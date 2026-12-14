package com.histmersion
package domain.catalogue.periods

import domain.kernel.time.Year
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class PeriodSearch(
    text: Option[PeriodSearch.Text],
    region: Option[PeriodSearch.Region],
    from: Option[Year],
    to: Option[Year]
)

object PeriodSearch:
  private[periods] def matches(asked: PeriodSearch, period: HistoricalPeriod): Boolean =
    asked.text.forall(text => Text.matches(text, period.label)) &&
      asked.region.forall(region => Region.matches(region, period.region)) &&
      asked.from.forall(from => period.period.end.forall(end => !from.follows(end))) &&
      asked.to.forall(to => period.period.start.forall(start => !start.follows(to)))

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def like(text: Text): Option[Like] =
      val asked = unwrap(text).trim
      if asked.isEmpty then None else Some(Like.lift.carried(carry("%" + escaped(asked) + "%")))

    private[periods] def matches(text: Text, label: HistoricalPeriod.Label): Boolean =
      val asked = folded(unwrap(text).trim)
      asked.isEmpty || folded(unwrap(Text.lift.carried(label))).contains(asked)

    private def escaped(raw: String): String =
      raw.flatMap {
        case '\\'      => "\\\\"
        case '%'       => "\\%"
        case '_'       => "\\_"
        case character => character.toString
      }

    private def folded(raw: String): String = raw.toLowerCase(Locale.ROOT)

  type Like = Like.T
  object Like extends Newtype[String, Pure]

  type Region = Region.T
  object Region extends Newtype[String, Pure]:
    def trimmed(region: Region): Option[Region] =
      val raw = unwrap(region).trim
      if raw.isEmpty then None else Some(carry(raw))

    private[periods] def matches(region: Region, stored: Option[HistoricalPeriod.Region]): Boolean =
      val asked = folded(unwrap(region).trim)
      asked.isEmpty || stored.exists(place => folded(unwrap(Region.lift.carried(place))) == asked)

    private def folded(raw: String): String = raw.toLowerCase(Locale.ROOT)

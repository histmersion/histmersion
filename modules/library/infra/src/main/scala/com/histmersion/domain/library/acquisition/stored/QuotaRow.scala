package com.histmersion.domain.library.acquisition.stored

import com.histmersion.domain.library.acquisition.CoreQuota
import java.time.LocalDate

final case class QuotaRow(
    day: LocalDate,
    lookups: CoreQuota.Count,
    searches: CoreQuota.Count,
    until: Option[CoreQuota.Time],
    why: Option[CoreQuota.Reason],
    limit: Option[CoreQuota.Count],
    remaining: Option[CoreQuota.Count],
    at: Option[CoreQuota.Time]
):
  def state: CoreQuota.State =
    CoreQuota.State(
      day = day,
      lookupTokens = lookups,
      searchTokens = searches,
      block = until.map(CoreQuota.Block(_, why.getOrElse(CoreQuota.Reason("asked to wait")))),
      window = at.map(time => CoreQuota.Window(limit = limit, remaining = remaining, at = time)),
      recent = Vector.empty,
      grants = CoreQuota.Count(0L),
      download = None
    )

object QuotaRow:
  type Tuple = (
      (LocalDate, CoreQuota.Count, CoreQuota.Count, Option[CoreQuota.Time]),
      (Option[CoreQuota.Reason], Option[CoreQuota.Count], Option[CoreQuota.Count], Option[CoreQuota.Time])
  )
  def fromTuple(tuple: Tuple): QuotaRow =
    QuotaRow(
      day = tuple._1._1,
      lookups = tuple._1._2,
      searches = tuple._1._3,
      until = tuple._1._4,
      why = tuple._2._1,
      limit = tuple._2._2,
      remaining = tuple._2._3,
      at = tuple._2._4
    )

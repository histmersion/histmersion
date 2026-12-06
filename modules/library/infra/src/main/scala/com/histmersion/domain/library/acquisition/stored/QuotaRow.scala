package com.histmersion.domain.library.acquisition.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.library.acquisition.CoreQuota
import com.histmersion.kernel.boundary.db.NewtypeDb.given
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
) derives DbCodec:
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

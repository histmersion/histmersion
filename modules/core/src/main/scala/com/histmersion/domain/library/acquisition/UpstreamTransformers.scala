package com.histmersion
package domain.library.acquisition

import java.time.Instant
import com.histmersion.api.library.UpstreamQuota
import com.histmersion.lint.{tolerated, LintRule}

object UpstreamTransformers:
  extension (s0: State)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def view(limits: Ceilings, now: Instant): UpstreamQuota =
      val s = s0.onDay(now)
      val b = s.block.filter(_.until.isAfter(now))
      UpstreamQuota(
        UpstreamQuota.Upstream("core"),
        UpstreamQuota.Day(s.day.toString),
        UpstreamQuota.LookupTokens(s.lookupTokens.value),
        UpstreamQuota.SearchTokens(s.searchTokens.value),
        UpstreamQuota.DailyTokens(limits.dailyTokens.value),
        UpstreamQuota.SearchDailyTokens(limits.searchDailyTokens.value),
        UpstreamQuota.PerMinute(limits.perMinute.value),
        b.map(x => UpstreamQuota.BlockedUntil(x.until.toString)),
        b.map(x => UpstreamQuota.BlockedBy(x.why.said)),
        s.window.flatMap(_.limit).map(l => UpstreamQuota.RateLimit(l.value)),
        s.window.flatMap(_.remaining).map(m => UpstreamQuota.RateRemaining(m.value)),
        s.window.map(w => UpstreamQuota.ObservedAt(w.at.toString))
      )

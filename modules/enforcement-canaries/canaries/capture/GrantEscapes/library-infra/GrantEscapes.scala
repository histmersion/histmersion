package com.histmersion.domain.library.canary

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.operations.canary.Grants

final class GrantEscapes:
  def leak(): Granted.SettingsWrite =
    val later = Grants.withGrant(() => summon[Granted.SettingsWrite])
    later()

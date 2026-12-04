package com.histmersion.domain.library.canary

import com.histmersion.canary.capability.{Granted, Grants}

final class GrantEscapes:
  def leak(): Boolean =
    val later = Grants.withGrant(() => summon[Granted].check())
    later()

package com.histmersion.domain.library.canary

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal

final class Wrapped:
  inline def minted(principal: Principal): Granted.SettingsWrite = Granted.SettingsWrite(principal)

  def write(principal: Principal): Principal = minted(principal).principal

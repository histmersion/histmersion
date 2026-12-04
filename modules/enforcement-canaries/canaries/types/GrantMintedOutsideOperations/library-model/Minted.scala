package com.histmersion.domain.library.canary

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal

final class Minted:
  def write(principal: Principal): Principal = Granted.SettingsWrite(principal).principal

package com.histmersion.domain.library.canary

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal

final class Supplied:
  def write(principal: Principal): Principal = Granted.SettingsWrite(principal)(using ???).principal

package com.histmersion.domain.library.canary

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal

final class Constructed:
  def write(principal: Principal): Principal = new Granted.SettingsWrite(principal).principal

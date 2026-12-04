package com.histmersion.domain.library.canary

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal

final class Produced:
  def write(principal: Principal): Principal = Granted.SettingsWrite.fromProduct(Tuple1(principal)).principal

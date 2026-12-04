package com.histmersion.domain.library.canary

import com.histmersion.domain.kernel.grant.{Granted, Permission}
import com.histmersion.domain.kernel.principal.Principal

final class Subclassed:
  def write(owner: Principal): Principal =
    val grant = new Granted[Permission.SettingsWrite]:
      def principal: Principal = owner
    grant.principal

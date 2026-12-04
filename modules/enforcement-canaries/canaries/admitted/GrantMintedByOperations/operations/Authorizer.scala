package com.histmersion.operations.canary

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal

final class Authorizer:
  def writing[A](principal: Principal)(work: Granted.SettingsWrite ?=> A): A =
    work(using Granted.SettingsWrite(principal))

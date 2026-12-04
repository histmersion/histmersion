package com.histmersion.operations.canary

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal

object Grants:
  def withGrant[A](work: Granted.SettingsWrite ?=> A): A = work(using Granted.SettingsWrite(Principal.Anonymous))

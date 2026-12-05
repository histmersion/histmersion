package com.histmersion.operations.registry

import com.histmersion.api.kernel.operation.{Permission, Requires}

enum Probe[I, O]:
  case Everywhere extends Probe[Unit, Unit] with Requires[Permission.InstanceRead]
  case McpOnly extends Probe[Unit, Unit] with Requires[Permission.SettingsWrite]

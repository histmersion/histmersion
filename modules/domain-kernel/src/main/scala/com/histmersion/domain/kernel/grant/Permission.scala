package com.histmersion.domain.kernel.grant

sealed trait Permission

object Permission:
  sealed trait InstanceRead extends Permission
  sealed trait SettingsRead extends Permission
  sealed trait SettingsWrite extends Permission

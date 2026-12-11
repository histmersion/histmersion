package com.histmersion.domain.kernel.grant

sealed trait Permission

object Permission:
  sealed trait InstanceRead extends Permission
  sealed trait SettingsRead extends Permission
  sealed trait SettingsWrite extends Permission
  sealed trait ResearchRead extends Permission
  sealed trait ResearchWrite extends Permission
  sealed trait PersonalRead extends Permission
  sealed trait PersonalWrite extends Permission
  sealed trait LibraryRead extends Permission
  sealed trait LibraryWrite extends Permission
  sealed trait CatalogueRead extends Permission
  sealed trait CatalogueWrite extends Permission

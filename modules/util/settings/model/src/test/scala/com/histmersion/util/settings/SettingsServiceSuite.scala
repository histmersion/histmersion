package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.Problems

final class SettingsServiceSuite extends SettingsServiceContract:
  def service(state: SettingsService.State): SettingsService =
    SettingsService(
      new SettingsSource:
        def catalogue: Catalogue = state.catalogue
        def file: Page.File = state.header.file
        def setup: Page.Setup = state.header.setup
        def readings: Either[Problems, Vector[Setting.Reading]] = Right(state.readings)
      ,
      state.header.restart
    )

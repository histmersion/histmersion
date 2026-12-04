package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.Problems

final class SettingsServiceSuite extends SettingsServiceContract:
  def service(state: SettingsService.State): SettingsService =
    SettingsService(new SettingsSource:
      def catalogue: Catalogue = state.catalogue
      def readings: Either[Problems, Vector[Setting.Reading]] = Right(state.readings))

package com.histmersion
package util.settings

import util.database.SharedState

final class InMemorySettingsServiceSuite extends SettingsServiceContract:
  def service(state: SettingsService.State): SettingsService = SettingsService.InMemory(SharedState(state))

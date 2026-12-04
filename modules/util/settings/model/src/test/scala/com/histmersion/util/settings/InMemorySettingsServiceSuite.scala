package com.histmersion.util.settings

import java.util.concurrent.atomic.AtomicReference

final class InMemorySettingsServiceSuite extends SettingsServiceContract:
  def service(state: SettingsService.State): SettingsService = SettingsService.InMemory(AtomicReference(state))

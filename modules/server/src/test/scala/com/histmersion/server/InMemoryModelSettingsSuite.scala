package com.histmersion
package server

import domain.automation.models.{ModelSettings, ModelSettingsService}
import util.database.SharedMemory

final class InMemoryModelSettingsSuite extends ModelSettingsServiceContract:
  protected def withSettings[A](use: ModelSettingsService => A): A =
    use(ModelSettingsService.InMemory(SharedMemory().cell(ModelSettings.none)))

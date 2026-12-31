package com.histmersion
package server

import api.settings.instance.UiConfig
import domain.automation.agents.RunSupervisor
import util.basemap.{BasemapService, BaseMapSource}
import util.runtime.Live
import util.settings.instance.PageReadings

import hearth.kindlings.optics.syntax.*

final class ServerPageReadings(basemap: BasemapService, supervision: Option[Live[RunSupervisor.Settings]])
    extends PageReadings:
  def read(page: UiConfig): UiConfig =
    val chosen =
      BaseMapSource.chosen(BaseMapSource.Word.lift.carried(page.baseMapSource), basemap.status(None).toOption)
    val agents = supervision.exists(_.current.enabled == RunSupervisor.Enabled.On)
    page
      .modify(_.baseMapSource)
      .setTo(UiConfig.BaseMapSource.lift.carried(chosen.word))
      .modify(_.agentsEnabled)
      .setTo(if agents then UiConfig.AgentsEnabled(literal = true) else UiConfig.AgentsEnabled(literal = false))

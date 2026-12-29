package com.histmersion
package util.settings.instance

import api.settings.instance.UiConfig

import scala.caps.SharedCapability

trait PageReadings extends SharedCapability:
  def read(page: UiConfig): UiConfig

object PageReadings:
  def asConfigured: PageReadings = new PageReadings:
    def read(page: UiConfig): UiConfig = page

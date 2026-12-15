package com.histmersion
package server

import java.time.Clock

object Example:
  def boot(clock: Clock) = PluginBoot(loader, settings, environment, clock)
  def host(clock: Clock) = PluginHost(guard, logs, http, processes)
  def named(clock: Clock) = PluginBoot(loader, settings, environment, clock, supplied)

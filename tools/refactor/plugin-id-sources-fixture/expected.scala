package com.histmersion
package server

import domain.kernel.entity.IdSource

import java.time.Clock

object Example:
  def boot(clock: Clock) = PluginBoot(loader, settings, environment, clock, IdSource.counting(clock.instant()))
  def host(clock: Clock) = PluginHost(guard, logs, http, processes, IdSource.counting(clock.instant()))
  def named(clock: Clock) = PluginBoot(loader, settings, environment, clock, supplied)

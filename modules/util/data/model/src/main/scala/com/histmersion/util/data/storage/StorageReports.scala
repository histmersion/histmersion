package com.histmersion
package util.data.storage

import domain.kernel.grant.Granted
import util.data.registry.{Contribution, Registry}
import util.storage.{Location, Root}

import scala.caps.SharedCapability

trait StorageReports extends SharedCapability:
  def read()(using Granted.SettingsRead): StorageReport

object StorageReports:
  final case class Target(location: Location, root: Root, installed: Option[Contribution.Store] = None)
      derives CanEqual:
    def store(registry: Registry): Option[Contribution.Store] = registry.at(location).orElse(installed)

  final case class Discovery(caches: Option[Root], data: Option[Root]) derives CanEqual

  object Discovery:
    def none: Discovery = Discovery(caches = None, data = None)

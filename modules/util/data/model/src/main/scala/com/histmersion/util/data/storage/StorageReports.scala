package com.histmersion
package util.data.storage

import domain.kernel.grant.Granted
import util.storage.{Location, Root}

import scala.caps.SharedCapability

trait StorageReports extends SharedCapability:
  def read()(using Granted.SettingsRead): StorageReport

object StorageReports:
  final case class Target(location: Location, root: Root) derives CanEqual

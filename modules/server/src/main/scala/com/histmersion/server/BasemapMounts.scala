package com.histmersion
package server

import config.basemap.BasemapConfig
import domain.kernel.problem.Problems
import kernel.boundary.config.NewtypeConfig.given
import kernel.boundary.text.Show.shown
import util.basemap.{BasemapStore, StorageBasemapStore}
import util.nonempty.NonEmptyVector
import util.settings.Setting
import util.storage.{Location, Root}

import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.ConfigValueFactory

object BasemapMounts:
  def dirOf(environment: Map[String, String], userHome: String, conf: BasemapConfig): String =
    val cacheHome = environment
      .get("XDG_CACHE_HOME")
      .filter(_.nonEmpty)
      .getOrElse(s"$userHome/.cache")
    if conf.dir.shown.isEmpty then s"$cacheHome/histmersion/basemap" else conf.dir.shown

  def rootOf(environment: Map[String, String], userHome: String, conf: BasemapConfig): Either[Problems, Root] =
    val dir = dirOf(environment, userHome, conf)
    ConfigReader[Root].from(ConfigValueFactory.fromAnyRef(dir)) match
      case Left(_) =>
        Left(
          NonEmptyVector.one(
            Setting.Problem.Malformed(Setting.Key.lift.carried(ServerText.lifted("histmersion.basemap.dir")))
          )
        )
      case Right(root) => Right(root)

  def at(root: Root): Either[Problems, BasemapStore] = StorageBasemapStore.mount(Location.Basemap, root)

  def of(environment: Map[String, String], userHome: String, conf: BasemapConfig): Either[Problems, BasemapStore] =
    rootOf(environment, userHome, conf) match
      case Left(problems) => Left(problems)
      case Right(root)    =>
        at(root) match
          case Right(store)   => Right(store)
          case Left(problems) => Left(problems)

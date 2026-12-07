package com.histmersion.server

import com.histmersion.config.basemap.BasemapConfig
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.basemap.{BasemapStore, StorageBasemapStore}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.settings.Setting
import com.histmersion.util.storage.{Location, Root}
import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.ConfigValueFactory

object BasemapMounts:
  def dirOf(environment: Map[String, String], userHome: String, conf: BasemapConfig): String =
    val cacheHome = environment
      .get("XDG_CACHE_HOME")
      .filter(_.nonEmpty)
      .getOrElse(s"$userHome/.cache")
    if conf.dir.shown.isEmpty then s"$cacheHome/histmersion/basemap" else conf.dir.shown

  def of(environment: Map[String, String], userHome: String, conf: BasemapConfig): Either[Problems, BasemapStore] =
    val dir = dirOf(environment, userHome, conf)
    ConfigReader[Root].from(ConfigValueFactory.fromAnyRef(dir)) match
      case Left(_) =>
        Left(
          NonEmptyVector.one(
            Setting.Problem.Malformed(Setting.Key.lift.carried(ServerText.lifted("histmersion.basemap.dir")))
          )
        )
      case Right(root) =>
        StorageBasemapStore.mount(Location.Basemap, root) match
          case Right(store)   => Right(store)
          case Left(problems) => Left(problems)

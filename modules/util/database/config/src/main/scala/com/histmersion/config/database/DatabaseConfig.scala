package com.histmersion.config.database

import com.histmersion.kernel.Secret
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.database.{DatabaseSettings, Instance}
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class DatabaseConfig(
    url: DatabaseSettings.Url,
    user: DatabaseSettings.Login,
    password: DatabaseSettings.Password,
    pool: DatabaseConfig.Pool,
    instanceLockSpace: Instance.Key.Space,
    instanceLockServer: Instance.Key.Server,
    instanceLockCheckSeconds: DatabaseSettings.LockCheck
) derives ConfigReader:
  def settings: DatabaseSettings =
    DatabaseSettings(
      url = url,
      login = user,
      password = Secret(password),
      poolSize = pool.max,
      instance = Instance.Key(instanceLockSpace, instanceLockServer),
      lockCheck = instanceLockCheckSeconds
    )

object DatabaseConfig:
  final case class Pool(max: DatabaseSettings.PoolSize) derives ConfigReader

  final case class Block(db: DatabaseConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, DatabaseSettings] =
    ConfigReader[Root].from(root.root).map(_.histmersion.db.settings)

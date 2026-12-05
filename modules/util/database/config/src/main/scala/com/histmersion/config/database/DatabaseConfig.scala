package com.histmersion.config.database

import com.histmersion.kernel.Secret
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.database.{DatabaseSettings, Instance, Statement}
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
  def settings(query: DatabaseConfig.Query): DatabaseSettings =
    DatabaseSettings(
      url = url,
      login = user,
      password = Secret(password),
      poolSize = pool.max,
      instance = Instance.Key(instanceLockSpace, instanceLockServer),
      lockCheck = instanceLockCheckSeconds,
      query = query.settings
    )

object DatabaseConfig:
  final case class Pool(max: DatabaseSettings.PoolSize) derives ConfigReader

  final case class Query(
      user: DatabaseSettings.Login,
      password: DatabaseSettings.Password,
      timeoutMs: Statement.Timeout,
      maxRows: Statement.Rows,
      maxCellChars: Statement.CellChars
  ) derives ConfigReader:
    def settings: DatabaseSettings.Query =
      DatabaseSettings.Query(
        login = user,
        password = Secret(password),
        limits = Statement.Limits(timeout = timeoutMs, rows = maxRows, cellChars = maxCellChars)
      )

  final case class Block(db: DatabaseConfig, query: Query) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, DatabaseSettings] =
    ConfigReader[Root].from(root.root).map(read => read.histmersion.db.settings(read.histmersion.query))

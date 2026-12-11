package com.histmersion
package config.database

import kernel.Secret
import kernel.boundary.config.NewtypeConfig.given
import util.database.{DatabaseSettings, Instance, Statement}

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.{Config, ConfigValueType}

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
    def settings: DatabaseSettings.Query = DatabaseSettings.Query(
      login = user,
      password = Secret(password),
      limits = Statement.Limits(timeout = timeoutMs, rows = maxRows, cellChars = maxCellChars)
    )

  final case class Block(db: DatabaseConfig, query: Query) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  enum Refusal:
    case Unset
    case Unreadable(refused: ConfigDecodingError)

    def sentence: String = this match
      case Unset =>
        "histmersion.db.url is not set: the server uses only a database it is told to use " +
          "(histmersion.db.url in histmersion.conf, or HISTMERSION_DB_URL); there is no default"
      case Unreadable(refused) => refused.toString

  def settings(root: Config): Either[Refusal, DatabaseSettings] =
    if !root.hasPath(urlPath) || blank(root) then Left(Refusal.Unset)
    else
      ConfigReader[Root]
        .from(root.root)
        .map(read => read.histmersion.db.settings(read.histmersion.query))
        .left
        .map(Refusal.Unreadable(_))

  private def urlPath = "histmersion.db.url"

  private def blank(root: Config): Boolean =
    root.getValue(urlPath).valueType match
      case ConfigValueType.STRING => root.getString(urlPath).isBlank
      case _                      => false

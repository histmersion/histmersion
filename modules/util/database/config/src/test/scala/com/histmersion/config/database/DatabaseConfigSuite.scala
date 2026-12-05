package com.histmersion.config.database

import com.histmersion.util.database.{DatabaseSettings, Instance, Statement}
import hearth.kindlings.sconfigderivation.ConfigDecodingError
import java.time.Duration
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class DatabaseConfigSuite extends FunSuite:
  private def block(pool: String): String =
    s"""histmersion {
       |  server { host = "localhost" }
       |  db {
       |    url = "jdbc:postgresql://localhost/histmersion"
       |    user = "histmersion"
       |    password = "histmersion"
       |    pool { max = $pool }
       |    instance-lock-check-seconds = 30
       |    instance-lock-space = 1213420621
       |    instance-lock-server = 1
       |  }
       |  query {
       |    user = "histmersion_query"
       |    password = "histmersion_query"
       |    timeout-ms = 10000
       |    max-rows = 500
       |    max-cell-chars = 2000
       |  }
       |}""".stripMargin

  private def read(text: String): Either[ConfigDecodingError, DatabaseSettings] =
    DatabaseConfig.settings(ConfigFactory.parseString(text))

  test("histmersion.db reads into the database settings, the lock's keys among them, the password hidden"):
    read(block("8")) match
      case Right(settings) =>
        assertEquals(settings.url, DatabaseSettings.Url("jdbc:postgresql://localhost/histmersion"))
        assertEquals(settings.login, DatabaseSettings.Login("histmersion"))
        assertEquals(settings.poolSize, DatabaseSettings.PoolSize(8))
        assertEquals(settings.instance, Instance.Key(Instance.Key.Space(1213420621), Instance.Key.Server(1)))
        assertEquals(settings.lockCheck, DatabaseSettings.LockCheck(30))
        assertEquals(settings.lockCheck.every, Duration.ofSeconds(30))
        assertEquals(settings.password.toString, "Secret(hidden)")
      case Left(refused) => fail(refused.getMessage)

  test("histmersion.query reads into the read-only role's login and the statement's limits"):
    read(block("8")) match
      case Right(settings) =>
        assertEquals(settings.query.login, DatabaseSettings.Login("histmersion_query"))
        assertEquals(settings.query.password.toString, "Secret(hidden)")
        assertEquals(
          settings.query.limits,
          Statement.Limits(Statement.Timeout(10000), Statement.Rows(500), Statement.CellChars(2000))
        )
      case Left(refused) => fail(refused.getMessage)

  test("a pool of no connections is refused under its key"):
    read(block("0")) match
      case Left(refused) => assert(refused.getMessage.contains("histmersion.db.pool.max"), refused.getMessage)
      case Right(read)   => fail(read.toString)

  test("a missing key is refused, naming it"):
    read("histmersion { db { url = \"jdbc:postgresql://localhost/x\" } }") match
      case Left(refused) => assert(refused.getMessage.contains("user"), refused.getMessage)
      case Right(read)   => fail(read.toString)

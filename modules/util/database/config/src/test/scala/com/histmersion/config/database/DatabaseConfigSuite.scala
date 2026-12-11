package com.histmersion
package config.database

import util.database.{DatabaseSettings, Instance, Statement}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.Duration

final class DatabaseConfigSuite extends FunSuite:
  private def url = "url = \"jdbc:postgresql://localhost/histmersion\""

  private def block(pool: String): String =
    s"""histmersion {
       |  server { host = "localhost" }
       |  db {
       |    $url
       |    user = "histmersion"
       |    password = "histmersion"
       |    pool { max = $pool }
       |    instance-lock-check-seconds = 30
       |    instance-lock-space = 1213420621
       |    instance-lock-server = 1
       |  }
       |  query { user = "histmersion_query", password = "query-password",
       |    timeout-ms = 5000, max-rows = 2000, max-cell-chars = 4000 }
       |}""".stripMargin

  private def read(text: String): Either[DatabaseConfig.Refusal, DatabaseSettings] =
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
        assertEquals(settings.query.login, DatabaseSettings.Login("histmersion_query"))
        assertEquals(settings.query.password.toString, "Secret(hidden)")
        assertEquals(
          settings.query.limits,
          Statement.Limits(
            timeout = Statement.Timeout(5000),
            rows = Statement.Rows(2000),
            cellChars = Statement.CellChars(4000)
          )
        )
      case Left(refused) => fail(refused.sentence)

  test("a pool of no connections is refused under its key"):
    read(block("0")) match
      case Left(refused) => assert(refused.sentence.contains("histmersion.db.pool.max"), refused.sentence)
      case Right(read)   => fail(read.toString)

  test("a missing key is refused, naming it"):
    read("histmersion { db { url = \"jdbc:postgresql://localhost/x\" } }") match
      case Left(refused) => assert(refused.sentence.contains("user"), refused.sentence)
      case Right(read)   => fail(read.toString)

  test("no database URL, or a blank one, is refused: there is no default database"):
    List(block("8").replace(url, ""), block("8").replace(url, "url = \"  \"")).foreach { text =>
      read(text) match
        case Left(DatabaseConfig.Refusal.Unset) => ()
        case other                              => fail(other.toString)
    }
    assert(DatabaseConfig.Refusal.Unset.sentence.startsWith("histmersion.db.url is not set"))

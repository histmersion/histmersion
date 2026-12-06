package com.histmersion.util.database

import com.histmersion.kernel.Secret
import java.sql.DriverManager
import java.util.Locale
import munit.Assertions.fail
import scala.io.Source

object TestDatabase:
  private val resource = "histmersion/test-database.tsv"

  private def table: Map[String, String] =
    val source = Source.fromResource(resource)
    try
      source
        .getLines()
        .map(_.split("\t", 2).toList)
        .collect { case key :: value :: Nil => key -> value }
        .toMap
    finally source.close()

  private def setting(key: String): String =
    table.getOrElse(
      key,
      fail(
        "no test database: set HISTMERSION_TEST_DB_URL to a *_test database (scripts/dev/test-db.sh up); a DB suite never skips"
      )
    )

  private def adminUrl: String =
    val url = setting("url")
    val name = url.takeWhile(_ != '?').reverse.takeWhile(_ != '/').reverse
    if !name.endsWith("_test") then fail(s"$name is not a *_test database: the DB suites write to it")
    url

  private def withDatabase(url: String, database: String): String =
    val (path, query) = url.span(_ != '?')
    s"${path.reverse.dropWhile(_ != '/').reverse}$database$query"

  private def execute(statement: String): Unit =
    val connection = DriverManager.getConnection(adminUrl, setting("login"), "")
    try
      val _ = connection.createStatement().execute(statement)
    finally connection.close()

  def queryRole: DatabaseSettings.Query =
    DatabaseSettings.Query(
      login = DatabaseSettings.Login("histmersion_query"),
      password = Secret(DatabaseSettings.Password("histmersion_query")),
      limits = Statement.Limits(Statement.Timeout(2000), Statement.Rows(50), Statement.CellChars(200))
    )

  def opened[A](settings: DatabaseSettings, application: Instance.Holder)(use: Database => A): A =
    Database
      .open(settings, application)(use)
      .fold(problems => fail(s"the test database did not open: ${problems.toString}"), a => a)

  private def scratchName(suite: String): String = s"util_database_${suite.toLowerCase(Locale.ROOT)}_test"

  def scripted(suite: String, script: String): Unit =
    val connection =
      DriverManager.getConnection(withDatabase(url = adminUrl, database = scratchName(suite)), setting("login"), "")
    try
      val _ = connection.createStatement().execute(script)
    finally connection.close()

  def scratch[A](suite: String, query: DatabaseSettings.Query = queryRole)(use: DatabaseSettings => A): A =
    val name = scratchName(suite)
    execute(s"DROP DATABASE IF EXISTS $name WITH (FORCE)")
    execute(s"CREATE DATABASE $name")
    try
      use(
        DatabaseSettings(
          url = DatabaseSettings.Url.written(withDatabase(url = adminUrl, database = name)),
          login = DatabaseSettings.Login.written(setting("login")),
          password = Secret(DatabaseSettings.Password("")),
          poolSize = DatabaseSettings.PoolSize(4),
          instance = Instance.Key(Instance.Key.Space(4242), Instance.Key.Server(1)),
          lockCheck = DatabaseSettings.LockCheck(30),
          query = query
        )
      )
    finally execute(s"DROP DATABASE IF EXISTS $name WITH (FORCE)")

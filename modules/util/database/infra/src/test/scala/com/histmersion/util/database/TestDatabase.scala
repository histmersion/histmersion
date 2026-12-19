package com.histmersion
package util.database

import domain.kernel.problem.Problems
import kernel.Secret

import munit.Assertions.fail

import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.sql.DriverManager
import java.util.{HexFormat, Locale}

import scala.io.Source

object TestDatabase:
  def quiet[A](work: Writes.Quiet ?=> A): A =
    val guard = QuietGate()
    val quiet = new Writes.Quiet:
      def apply[B](body: => B): Either[Problems, B] = guard(body)
    try work(using quiet)
    finally guard.retire()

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
    checkedTarget(url)
    url

  def checkedTarget(url: String): Unit =
    val target = URI.create(url.stripPrefix("jdbc:"))
    require(
      target.getScheme == "postgresql" && Set("127.0.0.1", "localhost", "[::1]").contains(target.getHost) &&
        Option(target.getPath).exists(path => path.endsWith("_test") && !path.drop(1).contains('/')) &&
        Option(target.getQuery).isEmpty && Option(target.getFragment).isEmpty && Option(target.getUserInfo).isEmpty,
      "DB suites require a local *_test database without options or credentials"
    )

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

  private[database] def scopedName(suite: String, location: String): String =
    val normalized = suite.toLowerCase(Locale.ROOT)
    val prefix = normalized.take(24).map { character =>
      if character >= 'a' && character <= 'z' || character >= '0' && character <= '9' || character == '_' then character
      else '_'
    }
    val digest = MessageDigest.getInstance("SHA-256").digest(s"$location|$normalized".getBytes(UTF_8))
    s"util_database_${prefix}_${HexFormat.of().formatHex(digest, 0, 8)}_test"

  private def scratchName(suite: String): String =
    scopedName(suite = suite, location = getClass.getProtectionDomain.getCodeSource.getLocation.toExternalForm)

  def emptying(tables: Vector[String]): String =
    if tables.isEmpty then ""
    else
      val listed = tables.map(table => s"'public.$table'").mkString(", ")
      s"""DO $$emptied$$
        |DECLARE
        |  target regclass;
        |  owned regclass;
        |  first bigint;
        |BEGIN
        |  FOR target IN
        |    WITH RECURSIVE reached(relation) AS (
        |      SELECT listed::regclass::oid FROM unnest(ARRAY[$listed]::text[]) AS listed
        |      UNION
        |      SELECT c.conrelid FROM pg_constraint c JOIN reached ON c.confrelid = reached.relation WHERE c.contype = 'f'
        |    )
        |    SELECT relation::regclass FROM reached ORDER BY relation::regclass::text COLLATE "C"
        |  LOOP
        |    EXECUTE format('DELETE FROM %s', target);
        |    FOR owned, first IN
        |      SELECT d.objid::regclass, s.seqstart FROM pg_depend d JOIN pg_sequence s ON s.seqrelid = d.objid
        |      WHERE d.classid = 'pg_class'::regclass AND d.refclassid = 'pg_class'::regclass
        |        AND d.refobjid = target AND d.deptype IN ('a', 'i')
        |      ORDER BY d.objid::regclass::text COLLATE "C"
        |    LOOP
        |      PERFORM setval(owned, first, false);
        |    END LOOP;
        |  END LOOP;
        |END
        |$$emptied$$;""".stripMargin

  def scripted(suite: String, script: String): Unit =
    val connection =
      DriverManager.getConnection(withDatabase(url = adminUrl, database = scratchName(suite)), setting("login"), "")
    try
      val _ = connection.createStatement().execute(script)
    finally connection.close()

  def contents(settings: DatabaseSettings, excluded: Set[String]): Map[String, Vector[String]] =
    val url = DatabaseSettings.Url.text(settings.url)
    checkedTarget(url)
    val connection = DriverManager.getConnection(url, setting("login"), "")
    try
      def rows(statement: String): Vector[String] =
        val query = connection.createStatement()
        try
          val result = query.executeQuery(statement)
          try
            val found = Vector.newBuilder[String]
            while result.next() do
              val _ = found.addOne(Option(result.getString(1)).getOrElse(fail("null snapshot row")))
            found.result()
          finally result.close()
        finally query.close()
      def quoted(name: String): String = "public.\"" + name.replace("\"", "\"\"") + "\""
      val tables = rows("""SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p')
        AND NOT EXISTS (SELECT 1 FROM pg_depend d WHERE d.classid = 'pg_class'::regclass
                        AND d.objid = c.oid AND d.deptype = 'e') ORDER BY c.relname""")
      val sequences = rows("SELECT sequencename FROM pg_sequences WHERE schemaname = 'public' ORDER BY sequencename")
      tables
        .filterNot(excluded)
        .map(name =>
          name -> rows(s"SELECT to_jsonb(t)::text FROM ${quoted(name)} t ORDER BY to_jsonb(t)::text COLLATE \"C\"")
        )
        .toMap ++ sequences.map(name =>
        s"sequence:$name" -> rows(s"SELECT last_value::text || ':' || is_called::text FROM ${quoted(name)}")
      )
    finally connection.close()

  def scratchQuery[A](suite: String, collation: Collation = Collation.Cluster)(use: DatabaseSettings => A): A =
    val login = s"histmersion_query_${scratchName(suite).stripPrefix("util_database_").stripSuffix("_test")}"
    val connection = DriverManager.getConnection(adminUrl, setting("login"), "")
    try
      val statement = connection.prepareStatement("SELECT 1 FROM pg_roles WHERE rolname = ?")
      try
        statement.setString(1, login)
        val result = statement.executeQuery()
        try if result.next() then fail(s"the query fixture needs an absent role: $login")
        finally result.close()
      finally statement.close()
    finally connection.close()
    val query = DatabaseSettings.Query(
      login = DatabaseSettings.Login.written(login),
      password = queryRole.password,
      limits = queryRole.limits
    )
    try scratch(suite, query, collation)(use)
    finally execute(s"DROP ROLE IF EXISTS $login")

  enum Collation derives CanEqual:
    case Cluster, Linguistic

  def scratch[A](suite: String, query: DatabaseSettings.Query = queryRole, collation: Collation = Collation.Cluster)(
      use: DatabaseSettings => A
  ): A =
    val name = scratchName(suite)
    execute(s"DROP DATABASE IF EXISTS $name WITH (FORCE)")
    collation match
      case Collation.Cluster    => execute(s"CREATE DATABASE $name")
      case Collation.Linguistic =>
        execute(s"CREATE DATABASE $name TEMPLATE template0 LOCALE_PROVIDER icu ICU_LOCALE 'en' LOCALE 'C'")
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

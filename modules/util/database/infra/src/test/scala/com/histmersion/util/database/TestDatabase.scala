package com.histmersion
package util.database

import domain.kernel.problem.Problems
import kernel.Secret

import munit.Fixture
import munit.Assertions.fail
import org.flywaydb.core.Flyway

import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.sql.{Connection, DriverManager}
import java.util.{HexFormat, Locale}
import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec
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

  def migratedTo(settings: DatabaseSettings, target: Schema.Version): Unit =
    opened(settings, Instance.Holder("migrated-to")) { database =>
      val _ = Flyway
        .configure()
        .configuration(Migrator.configured(database.dataSource).getConfiguration)
        .target(Schema.Version.text(target))
        .load()
        .migrate()
    }

  private[database] def scopedName(suite: String, location: String, base: String): String =
    val normalized = suite.toLowerCase(Locale.ROOT)
    val prefix = normalized.take(24).map { character =>
      if character >= 'a' && character <= 'z' || character >= '0' && character <= '9' || character == '_' then character
      else '_'
    }
    val digest = MessageDigest.getInstance("SHA-256").digest(s"$base|$location|$normalized".getBytes(UTF_8))
    s"util_database_${prefix}_${HexFormat.of().formatHex(digest, 0, 8)}_test"

  private[database] def baseOf(url: String): String = URI.create(url.stripPrefix("jdbc:")).getPath.drop(1)

  private def scratchName(suite: String): String =
    scopedName(
      suite = suite,
      location = getClass.getProtectionDomain.getCodeSource.getLocation.toExternalForm,
      base = baseOf(adminUrl)
    )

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

  def scratchQuery[A](suite: String, collation: Collation = Collation.Cluster, start: Start = Start.Migrated)(
      use: DatabaseSettings => A
  ): A =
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
    try scratch(suite, query, collation, start)(use)
    finally execute(s"DROP ROLE IF EXISTS $login")

  enum Collation derives CanEqual:
    case Cluster, Linguistic

  enum Start derives CanEqual:
    case Migrated, Empty

  private val templateLock = 4242117001L
  private val keptStaleTemplates = 3
  private val templateAge = "1 hour"

  private def migrationDigest: String =
    val digest = MessageDigest.getInstance("SHA-256")
    Migrator.names.foreach { name =>
      digest.update(name.getBytes(UTF_8))
      val stream = Option(Migrator.getClass.getClassLoader.getResourceAsStream(s"db/migration/$name"))
        .getOrElse(fail(s"the indexed migration is missing: $name"))
      try digest.update(stream.readAllBytes())
      finally stream.close()
    }
    HexFormat.of().formatHex(digest.digest(), 0, 8)

  private[database] def templateName(collation: Collation): String =
    s"util_database_template_${collation.toString.toLowerCase(Locale.ROOT)}_${migrationDigest}_test"

  private def administered[A](work: Connection => A): A =
    val connection = DriverManager.getConnection(adminUrl, setting("login"), "")
    try work(connection)
    finally connection.close()

  private def run(connection: Connection, statement: String): Unit =
    val prepared = connection.createStatement()
    try
      val _ = prepared.execute(statement)
    finally prepared.close()

  private def names(connection: Connection, query: String, parameter: String): Vector[String] =
    val statement = connection.prepareStatement(query)
    try
      statement.setString(1, parameter)
      val result = statement.executeQuery()
      try
        val found = Vector.newBuilder[String]
        while result.next() do
          val _ = found.addOne(result.getString(1))
        found.result()
      finally result.close()
    finally statement.close()

  private def ready(connection: Connection, template: String): Boolean =
    names(
      connection,
      query = s"""SELECT datname FROM pg_database
                  WHERE datistemplate AND datname = ?
                    AND shobj_description(oid, 'pg_database')::timestamptz > now() - interval '$templateAge'""",
      parameter = template
    ).nonEmpty

  private def created(connection: Connection, name: String, collation: Collation): Unit =
    collation match
      case Collation.Cluster    => run(connection, s"CREATE DATABASE $name")
      case Collation.Linguistic =>
        run(connection, s"CREATE DATABASE $name TEMPLATE template0 LOCALE_PROVIDER icu ICU_LOCALE 'en' LOCALE 'C'")

  private def built(connection: Connection, template: String, collation: Collation): Unit =
    names(
      connection,
      query = s"""SELECT datname FROM pg_database
          WHERE datistemplate AND datname LIKE 'util\\_database\\_template\\_%\\_test'
            AND datname NOT LIKE '%' || ?::text
          ORDER BY oid DESC OFFSET $keptStaleTemplates""",
      parameter = s"_${migrationDigest}_test"
    ).foreach { stale =>
      run(connection, s"ALTER DATABASE $stale WITH IS_TEMPLATE false")
      run(connection, s"DROP DATABASE $stale WITH (FORCE)")
    }
    if names(
        connection,
        query = "SELECT datname FROM pg_database WHERE datistemplate AND datname = ?",
        parameter = template
      ).nonEmpty
    then run(connection, s"ALTER DATABASE $template WITH IS_TEMPLATE false")
    run(connection, s"DROP DATABASE IF EXISTS $template WITH (FORCE)")
    created(connection, template, collation)
    opened(settingsOf(template, queryRole), Instance.Holder("test-database-template"))(
      _.migrate().fold(problems => fail(s"the template did not migrate: ${problems.toString}"), _ => ())
    )
    run(connection, s"ALTER DATABASE $template WITH ALLOW_CONNECTIONS false IS_TEMPLATE true")
    run(
      connection,
      s"DO $$$$ BEGIN EXECUTE format('COMMENT ON DATABASE %I IS %L', '$template', now()::text); END $$$$"
    )

  private def cloned(connection: Connection, name: String, collation: Collation): Unit =
    val template = templateName(collation)
    @tailrec def attempt(left: Int): Unit =
      run(connection, s"SELECT pg_advisory_lock_shared($templateLock)")
      val done =
        try
          if ready(connection, template) then
            run(connection, s"CREATE DATABASE $name TEMPLATE $template")
            true
          else false
        finally run(connection, s"SELECT pg_advisory_unlock_shared($templateLock)")
      if !done then
        if left == 0 then fail(s"the template $template was dropped before every clone")
        run(connection, s"SELECT pg_advisory_lock($templateLock)")
        try if !ready(connection, template) then built(connection, template, collation)
        finally run(connection, s"SELECT pg_advisory_unlock($templateLock)")
        attempt(left - 1)
    attempt(3)

  private def settingsOf(name: String, query: DatabaseSettings.Query): DatabaseSettings =
    DatabaseSettings(
      url = DatabaseSettings.Url.written(withDatabase(url = adminUrl, database = name)),
      login = DatabaseSettings.Login.written(setting("login")),
      password = Secret(DatabaseSettings.Password("")),
      poolSize = DatabaseSettings.PoolSize(4),
      instance = Instance.Key(Instance.Key.Space(4242), Instance.Key.Server(1)),
      lockCheck = DatabaseSettings.LockCheck(30),
      query = query
    )

  def scratch[A](
      suite: String,
      query: DatabaseSettings.Query = queryRole,
      collation: Collation = Collation.Cluster,
      start: Start = Start.Migrated
  )(use: DatabaseSettings => A): A =
    val name = scratchName(suite)
    administered { connection =>
      run(connection, s"DROP DATABASE IF EXISTS $name WITH (FORCE)")
      start match
        case Start.Migrated => cloned(connection, name, collation)
        case Start.Empty    => created(connection, name, collation)
    }
    try
      if start == Start.Migrated then reidentified(name)
      use(settingsOf(name, query))
    finally retired(name)

  private def retired(name: String): Unit =
    execute(s"DROP DATABASE IF EXISTS $name WITH (FORCE)")
    Replacement.Name.of(settingsOf(name, queryRole).url).foreach { live =>
      val restoring = Replacement.Names.of(live)
      discard(Replacement.Name.text(restoring.scratch))
      discard(Replacement.Name.text(restoring.replaced))
    }

  final class Shared(suite: String, application: Instance.Holder) extends Fixture[DatabaseSettings](suite):
    private val held = AtomicReference(Option.empty[DatabaseSettings])

    def apply(): DatabaseSettings = held.get().getOrElse(fail(s"the shared database of $suite is not open"))

    def emptied(tables: Vector[String]): DatabaseSettings =
      scripted(suite = suite, script = emptying(tables))
      apply()

    override def beforeAll(): Unit =
      val name = scratchName(suite)
      administered { connection =>
        run(connection, s"DROP DATABASE IF EXISTS $name WITH (FORCE)")
        cloned(connection, name, Collation.Cluster)
      }
      reidentified(name)
      val settings = settingsOf(name, queryRole)
      opened(settings, application)(
        _.migrate().fold(problems => fail(s"the migration chain did not apply: ${problems.toString}"), _ => ())
      )
      held.set(Some(settings))

    override def afterAll(): Unit =
      held.set(None)
      retired(scratchName(suite))

  def discard(name: String): Unit =
    require(name.endsWith("_test") && name.forall(c => c.isLetterOrDigit || c == '_'), s"not a test database: $name")
    execute(s"DROP DATABASE IF EXISTS $name WITH (FORCE)")

  def nameOf(settings: DatabaseSettings): String = baseOf(DatabaseSettings.Url.text(settings.url))

  def on(settings: DatabaseSettings, name: String): DatabaseSettings = settingsOf(name, settings.query)

  def answer(settings: DatabaseSettings, statement: String): Vector[String] =
    val url = DatabaseSettings.Url.text(settings.url)
    checkedTarget(url)
    val connection = DriverManager.getConnection(url, setting("login"), "")
    try
      val running = connection.createStatement()
      try
        if running.execute(statement) then
          val result = running.getResultSet
          val found = Vector.newBuilder[String]
          while result.next() do
            val _ = found.addOne(result.getString(1))
          found.result()
        else Vector.empty
      finally running.close()
    finally connection.close()

  private def reidentified(name: String): Unit =
    val clone = DriverManager.getConnection(withDatabase(url = adminUrl, database = name), setting("login"), "")
    try
      run(clone, "SET session_replication_role = replica")
      run(clone, "UPDATE public.instance SET id = uuidv7(), created_at = now()")
    finally clone.close()

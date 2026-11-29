package com.histmersion
package util.database
import com.histmersion.util.problem.External

import com.histmersion.util.problem.Problem

import com.histmersion.config.*
import com.histmersion.domain.*

import com.zaxxer.hikari.HikariDataSource
import org.postgresql.ds.PGSimpleDataSource
import java.sql.SQLException
import javax.sql.DataSource
import scala.util.control.NonFatal
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

/** Postgres connection pools from the HOCON config (see [[AppConfig]] / reference.conf).
  *
  * **Pooled.** `PGSimpleDataSource` opens a fresh TCP connection, TLS handshake and startup packet for every
  * `connect`/`transact` — i.e. for every repo call — which is most of the latency of a cheap query. HikariCP is
  * reflection-free enough for native-image (the tracing agent captures what it needs) and the pool is small on purpose:
  * the server is the only database client and only a handful of netty threads ever ask.
  *
  * **Owned, never cached.** Each call builds a NEW pool, and whoever asked for it owns it and closes it: the server's
  * hot component graph (`server/hot`, docs/research-plugins.md §3.6) holds its pools in the scope of the node that
  * built them, so a config reload can swap the database; a test suite holds its own in a fixture. There is no
  * process-wide pool — a static cache keyed by URL is exactly what made a change of database a restart.
  */
@atBoundary(BoundaryKind.Sql, "opens the Postgres connection pools")
object Db:
  type ActiveConnections = ActiveConnections.T
  object ActiveConnections extends Newtype[Int, Pure]:
    def total(each: Iterable[ActiveConnections]): ActiveConnections = ActiveConnections(each.iterator.map(_.value).sum)

    extension (c: ActiveConnections) def none: Boolean = c.value == 0
  type ApplicationName = ApplicationName.T
  object ApplicationName extends Newtype[String, Pure]
  type DatabaseName = DatabaseName.T
  object DatabaseName extends Newtype[String, Pure]
  type JdbcUrl = JdbcUrl.T
  object JdbcUrl extends Newtype[String, Pure]
  type Login = Login.T
  object Login extends Newtype[String, Pure]
  type Password = Password.T
  object Password extends Newtype[String, Pure]
  type PoolMax = PoolMax.T
  object PoolMax extends Newtype[Int, Pure]
  type PoolName = PoolName.T
  object PoolName extends Newtype[String, Pure]
  type SettingName = SettingName.T
  object SettingName extends Newtype[String, Pure]

  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type PooledUrl = JdbcUrl
  val PooledUrl: JdbcUrl.type = JdbcUrl
  type SettingValue = SettingValue.T
  object SettingValue extends Newtype[String, Pure]

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def pool(cfg: DbConfig): HikariDataSource =
    pooled(
      PooledUrl(cfg.url.value),
      Login(cfg.user.value),
      Password(cfg.password.value),
      PoolMax(cfg.pool.max.value),
      PoolName("histmersion")
    )

  /** Build a pool the way a NATIVE IMAGE can.
    *
    * Two things about HikariCP are reflective, and both are avoided here rather than papered over with reachability
    * metadata:
    *
    *   - `HikariDataSource(config)` copies the config with `copyStateTo`, which walks
    *     `HikariConfig.class.getDeclaredFields()`. Under native-image that array comes back EMPTY, so NOTHING is copied
    *     and the pool starts with a null DataSource, a null URL and a null pool name — `PoolBase.newConnection` then
    *     dies on an NPE before the server can bind. The no-arg `HikariDataSource` IS a `HikariConfig`, so configuring
    *     it directly copies nothing.
    *   - given a JDBC URL, Hikari resolves the driver through `DriverManager`/`ServiceLoader`. Handed a constructed
    *     `PGSimpleDataSource` it never looks one up.
    *
    * Neither is a workaround for a missing agent run: both are the shapes that have no reflection in them at all, which
    * is the rule this codebase already follows for everything else.
    */
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def pooled(url: PooledUrl, user: Login, password: Password, max: PoolMax, name: PoolName): HikariDataSource =
    val pg = unpooled(url, user, password)
    val ds = HikariDataSource()
    ds.setDataSource(pg)
    ds.setMaximumPoolSize(math.max(1, max.value))
    ds.setMinimumIdle(1)
    ds.setPoolName(s"$name@${databaseOf(url)}")
    ds

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  private def unpooled(url: PooledUrl, user: Login, password: Password): PGSimpleDataSource =
    val pg = PGSimpleDataSource()
    pg.setUrl(url.value)
    pg.setUser(user.value)
    pg.setPassword(password.value)
    pg

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def session(cfg: DbConfig, application: ApplicationName): java.sql.Connection =
    val pg = unpooled(PooledUrl(cfg.url.value), Login(cfg.user.value), Password(cfg.password.value))
    pg.setApplicationName(application.value)
    pg.setTcpKeepAlive(true)
    pg.getConnection()

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  private[histmersion] def databaseOf(url: JdbcUrl): DatabaseName =
    DatabaseName(url.value.takeWhile(_ != '?').reverse.takeWhile(_ != '/').reverse)

  def activeConnections(ds: DataSource): ActiveConnections =
    ActiveConnections(hikari(ds).flatMap(p => Option(p.getHikariPoolMXBean)).map(_.getActiveConnections).getOrElse(0))

  private def hikari(ds: DataSource): Option[HikariDataSource] =
    ds match
      case h: HikariDataSource => Some(h)
      case other               =>
        try Option.when(other.isWrapperFor(classOf[HikariDataSource]))(other.unwrap(classOf[HikariDataSource]))
        catch case _: SQLException => None

  private[histmersion] val databaseSettings: List[(SettingName, SettingValue)] =
    List(
      SettingName("random_page_cost") -> SettingValue("1.1"),
      SettingName("plan_cache_mode") -> SettingValue("force_custom_plan")
    )

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def ensureDatabaseSettings(ds: DataSource): Unit =
    val c = ds.getConnection()
    try
      val st = c.createStatement()
      try
        databaseSettings.foreach { (k, v) =>
          st.execute(s"DO $$$$ BEGIN EXECUTE format('ALTER DATABASE %I SET $k = $v', current_database()); END $$$$")
        }
      finally st.close()
    finally c.close()

  /** Tables the statistics collector has never seen analyzed. Postgres's cumulative statistics are reset by a crash
    * (e.g. a full disk), after which autovacuum has no row counts to act on and would leave these tables unanalyzed
    * until enough new writes accumulate.
    */
  @tolerated(LintRule.TotalOrder, "pg_stat_user_tables of one schema: relname is unique in it")
  private[histmersion] val staleStatsSql: String =
    "SELECT relname FROM pg_stat_user_tables" +
      " WHERE last_analyze IS NULL AND last_autoanalyze IS NULL AND schemaname = 'public'" +
      " ORDER BY relname"

  def analyzeStale(ds: DataSource): List[String] =
    val c = ds.getConnection()
    try
      val rs = c.createStatement().executeQuery(staleStatsSql)
      val names = Iterator.continually(rs).takeWhile(_.next()).map(_.getString(1)).toList
      names.foreach { t =>
        val st = c.createStatement()
        try st.execute(s"""ANALYZE "${t.replace("\"", "\"\"")}"""")
        finally st.close()
      }
      names
    finally c.close()

  def evict(ds: DataSource): Unit =
    hikari(ds).foreach { p =>
      try Option(p.getHikariPoolMXBean).foreach(_.softEvictConnections())
      catch case NonFatal(e) => scribe.warn(s"could not evict ${p.getPoolName}: ${e.getMessage}")
    }

  def canConnect(ds: DataSource): Either[Problem, Unit] =
    try
      val c = ds.getConnection
      try Right(())
      finally c.close()
    catch
      case NonFatal(e) =>
        Left(Problem.Io.Database(Problem.Io.DbOp.Connect, External.Reported.of(e)))

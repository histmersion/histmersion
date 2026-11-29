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

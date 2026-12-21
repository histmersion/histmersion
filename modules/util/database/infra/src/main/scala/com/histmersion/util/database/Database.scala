package com.histmersion
package util.database

import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import kernel.boundary.db.JdbcSource
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.faults.Faults
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{connect, sql, DbCon}
import com.zaxxer.hikari.{HikariConfig, HikariDataSource}

import java.sql.Connection
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import javax.sql.DataSource

import scala.util.Using
import scala.util.control.NonFatal

final class Database private (
    pool: HikariDataSource,
    session: HikariDataSource,
    gate: WriteGate,
    settings: DatabaseSettings,
    application: Instance.Holder,
    observer: Sql.Observer,
    transactions: PostgresTransactor.Context
):
  private val key: Instance.Key = settings.instance

  val transactor: Transactor & SharedTransactor & Savepoints =
    PostgresTransactor(pool, Some(gate), observer, transactions)
  val maintenance: Database.Maintenance = Database.Maintenance(pool, gate)

  def quiesce[A](patience: Duration)(work: Transactor => A): Either[Problems, A] =
    exclusively(patience)(work(summon[Database.Quiet].transactor))

  def exclusively[A](patience: Duration)(work: Database.Quiet ?=> A): Either[Problems, A] =
    gate.quiesce(patience) {
      val quietGate = QuietGate()
      val quiet =
        Database.Quiet(this, PostgresTransactor(pool, None, observer, transactions, Some(quietGate)), quietGate)
      try work(using quiet)
      finally quietGate.retire()
    }

  def migrate(): Either[Problems, Schema.Version] = Migrator.migrate(pool).flatMap { version =>
    try
      pool.getHikariPoolMXBean.softEvictConnections()
      Using.resource(pool.getConnection())(_ => ())
      Right(version)
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Disconnected(fault)))
  }

  private[database] def dataSource: DataSource = pool

  def queryAccess[A](use: QueryAccess => A): A = QueryAccess.opened(pool, settings, application, gate)(use)

  def worker(): Either[Problems, WriteGate.Lease] = gate.admit(gate.lease())

  def workers: Writes.Admission = new Writes.Admission:
    def lease(): Either[Problems, Writes.Lease] = worker()

  def restored(
      access: QueryAccess
  )(using quiet: Database.Quiet, held: Database.Held): Either[Problems, Schema.Version] =
    if !quiet.belongs(this) then Left(NonEmptyVector.one(DatabaseProblem.Quiescing))
    else
      quiet {
        try
          pool.getHikariPoolMXBean.softEvictConnections()
          val migrated = recovered(migrate())
          val configured = recovered(restoredSettings())
          val queries = recovered(access.restored())
          val locked = recovered(held.check())
          val problems =
            Vector(
              migrated.left.toOption,
              configured.left.toOption,
              queries.left.toOption,
              locked.left.toOption
            ).flatten
          problems.headOption match
            case Some(first) => Left(problems.drop(1).foldLeft(first)(_.concat(_)))
            case None        => migrated
        finally pool.getHikariPoolMXBean.softEvictConnections()
      }.flatten

  private def recovered[A](work: => Either[Problems, A]): Either[Problems, A] =
    try work
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Disconnected(fault)))

  private def restoredSettings(): Either[Problems, Unit] =
    try
      connect(pool) {
        val commands = Vector(
          sql"SELECT format('ALTER DATABASE %I SET random_page_cost = 1.1', current_database())",
          sql"SELECT format('ALTER DATABASE %I SET plan_cache_mode = force_custom_plan', current_database())"
        )
        commands.foreach(_.query[String].run().foreach { text =>
          val statement = summon[DbCon].connection.createStatement()
          try
            val _ = statement.execute(text)
          finally statement.close()
        })
      }
      Right(())
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Disconnected(fault)))

  def holding[A](work: Database.Held ?=> A): Either[Problems, A] =
    val held = Database.Held(session, key)
    held
      .taken()
      .map(_ =>
        try work(using held)
        finally held.let()
      )

object Database:
  final class Quiet private[Database] (database: Database, val transactor: Transactor, guard: QuietGate)
      extends Writes.Quiet:
    private[database] def belongs(other: Database): Boolean = database eq other
    def apply[A](work: => A): Either[Problems, A] = guard(work)

  final class Maintenance private[database] (pool: DataSource, gate: WriteGate) extends PhysicalStats:
    def database: Either[Problems, PhysicalStats.Database] =
      gate.admit {
        try
          connect(pool) {
            sql"SELECT current_database()::text, pg_database_size(current_database())"
              .query[(PhysicalStats.Name, Schema.Bytes)]
              .run()
              .headOption
              .map((name, bytes) => PhysicalStats.Database(name, bytes))
              .toRight(NonEmptyVector.one(DatabaseProblem.MissingStatistics))
          }
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Disconnected(fault)))
      }.flatten

    def tables: Either[Problems, Vector[PhysicalStats.Table]] =
      gate.admit {
        try
          Right(connect(pool) {
            sql"""SELECT c.relname::text, pg_total_relation_size(c.oid)
                    FROM pg_class c JOIN pg_namespace ns ON ns.oid = c.relnamespace
                   WHERE c.relkind IN ('r', 'm') AND ns.nspname NOT IN ('pg_catalog', 'information_schema')
                     AND ns.nspname NOT LIKE 'pg_toast%'
                   ORDER BY 2 DESC, c.relname::text COLLATE "C""""
              .query[(Schema.Table, Schema.Bytes)]
              .run()
              .toVector
              .map((name, bytes) => PhysicalStats.Table(name, bytes))
          })
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Disconnected(fault)))
      }.flatten

    def tables(registered: Set[Schema.Table]): Either[Problems, Set[Schema.Table]] =
      gate.admit {
        try
          Right(connect(pool) {
            sql"""SELECT tablename FROM pg_tables WHERE schemaname = 'public' ORDER BY tablename COLLATE "C""""
              .query[Schema.Table]
              .run()
              .toSet
              .intersect(registered)
          })
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Disconnected(fault)))
      }.flatten

    def state(table: Schema.Table, registered: Set[Schema.Table]): Either[Problems, Schema.Statistics] =
      if !registered.contains(table) then Left(NonEmptyVector.one(DatabaseProblem.UnregisteredMaintenanceTable(table)))
      else
        gate.admit {
          try
            connect(pool) {
              sql"""SELECT n_dead_tup, pg_total_relation_size(relid) FROM pg_stat_user_tables
                  WHERE schemaname = 'public' AND relname = $table ORDER BY relid"""
                .query[(Schema.DeadRows, Schema.Bytes)]
                .run()
                .headOption
                .map((dead, bytes) => Schema.Statistics(dead, bytes))
                .toRight(NonEmptyVector.one(DatabaseProblem.MissingMaintenanceTable(table)))
            }
          catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Disconnected(fault)))
        }.flatten

    def vacuum(table: Schema.Table, registered: Set[Schema.Table], analyze: Schema.Analyze): Either[Problems, Unit] =
      if !registered.contains(table) then Left(NonEmptyVector.one(DatabaseProblem.UnregisteredMaintenanceTable(table)))
      else
        gate.admit {
          try
            val exists = connect(pool) {
              sql"SELECT EXISTS (SELECT 1 FROM pg_tables WHERE schemaname = 'public' AND tablename = $table)"
                .query[Boolean]
                .run()
                .headOption
                .contains(true)
            }
            if !exists then Left(NonEmptyVector.one(DatabaseProblem.MissingMaintenanceTable(table)))
            else
              val connection = pool.getConnection()
              try
                connection.setAutoCommit(true)
                val statement = connection.createStatement()
                try
                  val _ = statement.execute(Schema.Table.vacuum(table, analyze))
                  Right(())
                finally statement.close()
              finally connection.close()
          catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Disconnected(fault)))
        }.flatten

  def open[A](
      settings: DatabaseSettings,
      application: Instance.Holder,
      observer: Sql.Observer = Sql.Observer.none,
      transactions: PostgresTransactor.Context = PostgresTransactor.Context()
  )(use: Database => A): Either[Problems, A] =
    def pooled(size: DatabaseSettings.PoolSize): Either[Problems, HikariDataSource] =
      try
        val config = HikariConfig(JdbcSource.pool(settings.url, settings.login, settings.password, application, size))
        config.setConnectionInitSql(PostgresSession.initialization)
        Right(HikariDataSource(config))
      catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Unreachable(settings.url, fault)))
    pooled(settings.poolSize).flatMap { pool =>
      try
        pooled(DatabaseSettings.PoolSize(1)).map { session =>
          try
            use(
              Database(
                pool = pool,
                session = session,
                gate = WriteGate(),
                settings = settings,
                application = application,
                observer = observer,
                transactions = transactions
              )
            )
          finally session.close()
        }
      finally pool.close()
    }

  final class Held private[database] (session: DataSource, key: Instance.Key):
    private val changing = ReentrantLock()
    private val holding = AtomicReference(Option.empty[Connection])

    def check(): Either[Problems, Unit] =
      changing.lock()
      try
        holding.get() match
          case Some(connection) if alive(connection) => Right(())
          case _                                     =>
            dropped()
            taken()
      finally changing.unlock()

    private[database] def taken(): Either[Problems, Unit] =
      reached(session.getConnection()).flatMap { connection =>
        reached(tried(connection)) match
          case Right(true) =>
            holding.set(Some(connection))
            Right(())
          case Right(false) =>
            closed(connection)
            reached(holder).flatMap(other => Left(NonEmptyVector.one(DatabaseProblem.Held(other))))
          case Left(problems) =>
            closed(connection)
            Left(problems)
      }

    private def reached[A](work: => A): Either[Problems, A] =
      try Right(work)
      catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Disconnected(fault)))

    private[database] def let(): Unit =
      changing.lock()
      try
        holding.get().filter(alive).foreach(connection => advisory(connection, "SELECT pg_advisory_unlock(?, ?)"))
        dropped()
      finally changing.unlock()

    private def dropped(): Unit = holding.getAndSet(None).foreach(closed)

    private def closed(connection: Connection): Unit =
      try connection.close()
      catch case NonFatal(_) => ()

    private def alive(connection: Connection): Boolean =
      try connection.isValid(Held.validSeconds)
      catch case NonFatal(_) => false

    private def tried(connection: Connection): Boolean = advisory(connection, "SELECT pg_try_advisory_lock(?, ?)")

    private def advisory(connection: Connection, statement: String): Boolean =
      Using.resource(connection.prepareStatement(statement)) { prepared =>
        prepared.setInt(1, Instance.Key.Space.number(key.space))
        prepared.setInt(2, Instance.Key.Server.number(key.server))
        Using.resource(prepared.executeQuery())(answer => answer.next() && answer.getBoolean(1))
      }

    private def holder: Instance.Holder =
      connect(session)(holderOf(key))

  object Held:
    private def validSeconds: Int = 5

  private def holderOf(key: Instance.Key)(using DbCon): Instance.Holder =
    sql"""SELECT coalesce(nullif(a.application_name, ''), 'a session with no name') || ', Postgres session ' ||
                 a.pid || ' from ' || coalesce(host(a.client_addr), 'a local socket')
            FROM pg_locks l JOIN pg_stat_activity a ON a.pid = l.pid
           WHERE l.locktype = 'advisory' AND l.granted AND l.objsubid = 2
             AND l.classid::bigint = ${key.space} AND l.objid::bigint = ${key.server}
             AND l.database = (SELECT oid FROM pg_database WHERE datname = current_database())
           ORDER BY a.pid"""
      .query[String]
      .run()
      .headOption
      .map(Instance.Holder.written)
      .getOrElse(Instance.Holder("a session that has ended since"))

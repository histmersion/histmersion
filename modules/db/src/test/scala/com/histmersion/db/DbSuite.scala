package com.histmersion
package db

import hearth.kindlings.optics.syntax.*

import com.histmersion.domain.library.search.QueryAccess

import com.histmersion.config.{DbConfig, QueryConfig}
import com.zaxxer.hikari.HikariDataSource

import javax.sql.DataSource
import scala.util.Try
import com.histmersion.util.database.{Db, Migrate}
import com.histmersion.util.database.given
import com.histmersion.lint.{tolerated, LintRule}

abstract class DbSuite extends munit.FunSuite:
  private val owned = scala.collection.mutable.LinkedHashMap.empty[(String, String), HikariDataSource]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  protected def testPool(cfg: DbConfig): DataSource = owned.synchronized {
    owned.getOrElseUpdate((cfg.url.value, cfg.user.value), Db.pool(cfg))
  }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  protected def testQueryPool(db: DbConfig, q: QueryConfig): DataSource = owned.synchronized {
    owned.getOrElseUpdate((db.url.value, q.user.value), QueryAccess.pool(db, q))
  }

  final protected class ScratchDatabases(prefix: String, cfg: DbConfig):
    private lazy val admin = testPool(cfg)
    private val made = scala.collection.mutable.ListBuffer.empty[String]

    private def exec(stmt: String): Unit =
      val c = admin.getConnection
      try {
        val st = c.createStatement();
        try { val _ = st.execute(stmt) }
        finally st.close()
      } finally c.close()

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def urlOf(name: String): DbConfig.Url = DbConfig.Url(cfg.url.value.replaceFirst("/[^/?]+(\\?|$)", s"/$name$$1"))

    private lazy val template: String =
      val t = s"${prefix}_template_test"
      exec(s"DROP DATABASE IF EXISTS $t WITH (FORCE)")
      exec(s"CREATE DATABASE $t")
      made += t
      val p = Db.pool(cfg.modify(_.url).setTo(urlOf(t)))
      try Migrate.run(p)
      finally p.close()
      t

    def apply(n: String): DataSource =
      val name = s"${prefix}_${n}_test"
      exec(s"DROP DATABASE IF EXISTS $name WITH (FORCE)")
      copyOf(template, name, attempts = 50)
      made += name
      val ds = testPool(cfg.modify(_.url).setTo(urlOf(name)))
      renew(ds)
      ds

    private def renew(ds: DataSource): Unit =
      val c = ds.getConnection
      try
        val st = c.createStatement()
        try
          val _ = st.execute("""DO $$
            DECLARE old uuid; fresh uuid := uuidv7(); t record;
            BEGIN
              SELECT id INTO old FROM instance;
              UPDATE instance SET id = fresh, created_at = now();
              FOR t IN SELECT c.table_name, c.column_name FROM information_schema.columns c
                       JOIN information_schema.tables x ON x.table_schema = c.table_schema AND x.table_name = c.table_name
                       WHERE c.table_schema = 'public' AND x.table_type = 'BASE TABLE' AND c.data_type = 'uuid'
                         AND c.column_name IN ('origin', 'uid') AND c.table_name <> 'instance' LOOP
                IF t.column_name = 'origin' THEN
                  EXECUTE format('UPDATE %I SET origin = $1 WHERE origin = $2', t.table_name) USING fresh, old;
                ELSE
                  EXECUTE format('UPDATE %I SET uid = uuidv7()', t.table_name);
                END IF;
              END LOOP;
            END $$""")
        finally st.close()
      finally c.close()

    private def copyOf(t: String, name: String, attempts: Int): Unit =
      try exec(s"CREATE DATABASE $name TEMPLATE $t")
      catch
        case e: java.sql.SQLException if attempts > 1 && Option(e.getMessage).exists(_.contains("being accessed")) =>
          Thread.sleep(100)
          copyOf(t, name, attempts - 1)

    def dropAll(): Unit = made.reverse.foreach(n => exec(s"DROP DATABASE IF EXISTS $n WITH (FORCE)"))

  protected def afterSuite(): Unit = ()

  final override def afterAll(): Unit =
    try afterSuite()
    finally closePools()

  protected def closePools(): Unit = owned.synchronized {
    owned.values.foreach(p => Try(p.close()))
    owned.clear()
  }

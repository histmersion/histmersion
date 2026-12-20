package com.histmersion
package util.database

import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql
import munit.FunSuite

final class TestDatabaseTemplateSuite extends FunSuite:
  private val application = Instance.Holder("test-database-template-suite")
  private val migrationTime = """\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?[+-]\d{2}:\d{2}""".r

  private def described(settings: DatabaseSettings, migrate: Boolean): Vector[String] =
    TestDatabase.opened(settings, application) { database =>
      if migrate then
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
      database.transactor
        .read(
          sql"""SELECT line FROM (
                  SELECT format('database %s %s %s %s', datlocprovider, datcollate, datctype, datlocale) AS line
                    FROM pg_database WHERE datname = current_database()
                  UNION ALL
                  SELECT format('extension %s %s', extname, extversion) FROM pg_extension
                  UNION ALL
                  SELECT format('relation %s %s %s', c.relname, c.relkind, c.relacl)
                    FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public'
                  UNION ALL
                  SELECT format(
                           'column %s.%s %s %s %s %s', c.relname, a.attname, format_type(a.atttypid, a.atttypmod),
                           a.attnotnull, pg_get_expr(d.adbin, d.adrelid), co.collname
                         )
                    FROM pg_attribute a JOIN pg_class c ON c.oid = a.attrelid
                    JOIN pg_namespace n ON n.oid = c.relnamespace
                    LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
                    LEFT JOIN pg_collation co ON co.oid = a.attcollation
                    WHERE n.nspname = 'public' AND a.attnum > 0 AND NOT a.attisdropped
                  UNION ALL
                  SELECT format('index %s', indexdef) FROM pg_indexes WHERE schemaname = 'public'
                  UNION ALL
                  SELECT format('constraint %s %s %s', conrelid::regclass, conname, pg_get_constraintdef(oid))
                    FROM pg_constraint WHERE connamespace = 'public'::regnamespace
                  UNION ALL
                  SELECT format('trigger %s', pg_get_triggerdef(oid)) FROM pg_trigger WHERE NOT tgisinternal
                  UNION ALL
                  SELECT format('function %s %s', p.oid::regprocedure, md5(pg_get_functiondef(p.oid)))
                    FROM pg_proc p WHERE p.pronamespace = 'public'::regnamespace AND p.prokind IN ('f', 'p')
                  UNION ALL
                  SELECT format('view %s %s', viewname, md5(definition)) FROM pg_views WHERE schemaname = 'public'
                  UNION ALL
                  SELECT format('history %s %s %s', version, checksum, success) FROM flyway_schema_history
                ) described ORDER BY line COLLATE "C"""".query[String].rows
        )
        .getOrElse(fail("the catalog is unreadable"))
    }

  private def same(collation: TestDatabase.Collation): Unit =
    val fresh = TestDatabase.scratch("template_fresh", collation = collation, start = TestDatabase.Start.Empty)(
      described(_, migrate = true)
    )
    val cloned = TestDatabase.scratch("template_cloned", collation = collation)(described(_, migrate = false))
    assert(fresh.exists(_.startsWith("history ")), "the fresh database was not migrated")
    assertEquals(cloned, fresh)

  test("a scratch cloned from the template has the schema a freshly migrated database has"):
    same(TestDatabase.Collation.Cluster)

  test("a Linguistic scratch cloned from its template has the schema and collation of a fresh Linguistic one"):
    same(TestDatabase.Collation.Linguistic)

  private def untimed(contents: Map[String, Vector[String]]): Map[String, List[String]] =
    contents.keySet.toList
      .map(table =>
        table -> contents.getOrElse(table, Vector.empty).toList.map(migrationTime.replaceAllIn(_, "<migrated at>"))
      )
      .toMap

  test("a cloned scratch starts with the rows and sequences a freshly migrated one has, up to the migration's time"):
    val excluded = Set("flyway_schema_history", "instance")
    val fresh = TestDatabase.scratch("template_fresh_rows", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, application)(database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
      )
      TestDatabase.contents(settings, excluded)
    }
    val cloned = TestDatabase.scratch("template_cloned_rows")(TestDatabase.contents(_, excluded))
    assert(fresh.values.exists(_.nonEmpty), "the migration seeded no rows to compare")
    val (clonedRows, freshRows) = (untimed(cloned), untimed(fresh))
    val differing = (clonedRows.keySet ++ freshRows.keySet).toList.sorted.filter(table =>
      clonedRows.get(table) != freshRows.get(table)
    )
    assertEquals(differing.map(table => (table, clonedRows.get(table), freshRows.get(table))), Nil)

  test("every scratch is a database of its own: a write to one never reaches the next clone"):
    TestDatabase.scratch("template_isolated") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.transactor.write(Right(sql"CREATE TABLE template_probe (n integer)".update.written))
      }
    }
    TestDatabase.scratch("template_isolated") { settings =>
      TestDatabase.opened(settings, application) { database =>
        assertEquals(
          database.transactor.read(
            sql"SELECT count(*) FROM pg_class WHERE relname = 'template_probe'".query[Long].rows
          ),
          Right(Vector(0L))
        )
      }
    }

  test("every clone is an instance of its own, as every freshly migrated database is"):
    def identity(suite: String): Vector[String] =
      TestDatabase.scratch(suite) { settings =>
        TestDatabase.opened(settings, application)(
          _.transactor
            .read(sql"SELECT id::text FROM instance ORDER BY id".query[String].rows)
            .getOrElse(fail("the instance is unreadable"))
        )
      }
    val first = identity("template_instance_first")
    val second = identity("template_instance_second")
    assertEquals((first.size, second.size), (1, 1))
    assertNotEquals(first, second)

  test("an empty scratch holds no schema of the application"):
    TestDatabase.scratch("template_empty", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, application) { database =>
        assertEquals(
          database.transactor.read(
            sql"SELECT count(*) FROM pg_class WHERE relname = 'flyway_schema_history'".query[Long].rows
          ),
          Right(Vector(0L))
        )
      }
    }

  test("the template's name follows the collation and keeps the *_test guard within the identifier limit"):
    val cluster = TestDatabase.templateName(TestDatabase.Collation.Cluster)
    val linguistic = TestDatabase.templateName(TestDatabase.Collation.Linguistic)
    assert(cluster.endsWith("_test") && linguistic.endsWith("_test"))
    assertNotEquals(cluster, linguistic)
    assert(cluster.length <= 63 && linguistic.length <= 63)

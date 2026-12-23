package com.histmersion
package util.database

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class ReplacingSuite extends FunSuite:
  private object Listing extends Newtype[String, Pure]:
    def of(lines: Seq[String]): Listing.T = carry(lines.mkString("\n"))

  private def listed(lines: String*): Replacement.Objects =
    Replacement.Objects.listed(Replacement.Toc.lift.carried(Listing.of(lines)))

  private def archive(extra: String*): Replacement.Objects =
    listed(
      Vector(
        ";",
        "; Archive created at 2026-12-23 10:00:00 UTC",
        "215; 1259 16390 TABLE public m_marker histmersion",
        "216; 1259 16391 TABLE public sources histmersion",
        "4012; 0 16390 TABLE DATA public m_marker histmersion",
        "3456; 2606 16500 CONSTRAINT public sources sources_pkey histmersion"
      ) ++ extra*
    )

  test("a scratch database is created, checked and swapped in; the replaced database is kept and marked"):
    TestDatabase.scratch("replacing_swap") { live =>
      val replacing = Replacing.of(live).fold(problems => fail(problems.toString), identity)
      val scratch = Replacement.Name.text(replacing.names.scratch)
      val replaced = Replacement.Name.text(replacing.names.replaced)
      assert(scratch.endsWith("_restoring_test") && replaced.endsWith("_replaced_test"), (scratch, replaced))
      val restored = TestDatabase.on(live, scratch)
      try
        val _ = TestDatabase.answer(live, "CREATE TABLE m_marker (v text); INSERT INTO m_marker VALUES ('live')")
        val _ = TestDatabase.answer(live, s"CREATE DATABASE $scratch")
        assertEquals(
          replacing.created().left.toOption.map(_.head),
          Some(Replacement.Refused.Occupied(replacing.names.scratch))
        )
        assertEquals(TestDatabase.answer(live, "SELECT v FROM m_marker"), Vector("live"))
        TestDatabase.discard(scratch)
        assertEquals(replacing.created(), Right(()))
        TestDatabase.opened(restored, Instance.Holder("replacing-scratch"))(database =>
          assert(database.migrate().isRight)
        )
        val _ =
          TestDatabase.answer(restored, "CREATE TABLE m_marker (v text); INSERT INTO m_marker VALUES ('restored')")
        val missing = listed("1; 1259 1 TABLE public never_restored histmersion").tables
        assertEquals(
          replacing
            .checked(archive("217; 1259 16392 TABLE public never_restored histmersion"))
            .left
            .toOption
            .map(_.head),
          Some(Replacement.Refused.Incomplete(missing))
        )
        assertEquals(replacing.checked(archive()), Right(Migrator.known))
        TestDatabase.opened(live, Instance.Holder("replacing-held")) { held =>
          assert(held.maintenance.database.isRight)
          assertEquals(replacing.swapped(), Right(()))
        }
        assertEquals(TestDatabase.answer(live, "SELECT v FROM m_marker"), Vector("restored"))
        assertEquals(TestDatabase.answer(TestDatabase.on(live, replaced), "SELECT v FROM m_marker"), Vector("live"))
        assertEquals(
          TestDatabase.answer(live, s"SELECT count(*) FROM pg_database WHERE datname = '$scratch'"),
          Vector("0")
        )
        assertEquals(
          TestDatabase
            .answer(live, s"SELECT shobj_description(oid, 'pg_database') FROM pg_database WHERE datname = '$replaced'"),
          Vector(Replacing.Mark.Replaced.statement)
        )
        assertEquals(replacing.created(), Right(()))
        TestDatabase.opened(restored, Instance.Holder("replacing-ahead"))(database =>
          assert(database.migrate().isRight)
        )
        val _ = TestDatabase.answer(
          restored,
          """CREATE TABLE m_marker (v text);
             INSERT INTO flyway_schema_history
             (installed_rank, version, description, type, script, installed_by, execution_time, success)
             VALUES (100000, '999', 'future', 'SQL', 'V999__future.sql', 'test', 0, true)"""
        )
        assertEquals(
          replacing.checked(archive()).left.toOption.map(_.head),
          Some(Replacement.Refused.SchemaAhead(found = Schema.Version("999"), known = Migrator.known))
        )
        assertEquals(replacing.discarded(), Right(()))
        assertEquals(TestDatabase.answer(live, "SELECT v FROM m_marker"), Vector("restored"))
        assertEquals(
          TestDatabase.answer(live, s"SELECT count(*) FROM pg_database WHERE datname = '$replaced'"),
          Vector("1")
        )
      finally
        TestDatabase.discard(scratch)
        TestDatabase.discard(replaced)
    }

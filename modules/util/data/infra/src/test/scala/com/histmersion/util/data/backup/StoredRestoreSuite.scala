package com.histmersion
package util.data.backup

import util.database.{Instance, PgTarget, Schema, TestDatabase}
import util.process.{Argument, ExitCode, Processes, Ran, Run, Tool}
import util.storage.{Content, Files, Key, Location}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

import scala.collection.mutable.ArrayBuffer

final class StoredRestoreSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-13T10:11:12Z"), ZoneOffset.UTC)
  private def limits: Run.Limits = Run.Limits(Run.Time(60000L), Run.Output(1048576), Run.Grace(1000L))
  private def file: Backup.File = Backup.File("fixture.dump")
  private def excluded: Vector[Schema.Table] =
    Vector(Schema.Table("log_events"), Schema.Table("log_writes"), Schema.Table("log_counts"))

  test("preflight, changed archive and one-shot execution are identical on mounted and memory files"):
    TestDatabase.scratch("m8_restore_contract") { settings =>
      def contract(files: Files): Unit =
        val calls = ArrayBuffer.empty[Vector[Argument]]
        val processes = Processes.scripted { (_, arguments) =>
          calls += arguments
          Right(Ran(ExitCode.Success, Content.utf8("directory")))
        }
        val restore = StoredRestore(files, processes, Tool("pg_restore"), settings, clock, Files.Count(1024L))
        assertEquals(restore.prepare(file).left.toOption.map(_.head), Some(Backup.Refused.Missing(file)))
        assertEquals(files.write(Key("fixture.dump"), Content.utf8("wrong")), Right(()))
        assertEquals(restore.prepare(file).left.toOption.map(_.head), Some(Backup.Refused.InvalidArchive(file)))
        assertEquals(calls.size, 0)
        assertEquals(files.write(Key("fixture.dump"), Content.utf8("PGDMP original")), Right(()))
        val ready = restore.prepare(file).fold(problems => fail(problems.toString), identity)
        assertEquals(calls.size, 1)
        assertEquals(calls.head.headOption, Some(Argument("--list")))
        assertEquals(files.write(Key("fixture.dump"), Content.utf8("PGDMP modified")), Right(()))
        assertEquals(ready.run().left.toOption.map(_.head), Some(Restore.Refused.Changed(file)))
        assertEquals(calls.size, 1)
        val fresh = restore.prepare(file).fold(problems => fail(problems.toString), identity)
        assert(fresh.run().isRight)
        val target = PgTarget.from(settings.url).fold(problems => fail(problems.toString), identity)
        assert(target.arguments.map(Argument.lift.carried(_)).forall(calls.last.contains))
        assert(!calls.last.contains(Argument("--exit-on-error")))
        assertEquals(fresh.run().left.toOption.map(_.head), Some(Restore.Refused.Reused))
        val failed = StoredRestore(
          files,
          Processes.scripted((_, _) => Right(Ran(ExitCode(1), Content.utf8("failed")))),
          Tool("pg_restore"),
          settings,
          clock,
          Files.Count(1024L)
        )
        assertEquals(failed.prepare(file).left.toOption.map(_.head), Some(Restore.Refused.ToolFailed(ExitCode(1))))
      contract(Files.inMemory(Location.Backups))
      Files.temporary(Location.Backups)(contract(summon[Files])).fold(problems => fail(problems.toString), identity)
    }

  test("a completed pg_restore summary retains warnings while a tool failure still refuses"):
    TestDatabase.scratch("m8_restore_warnings") { settings =>
      val files = Files.inMemory(Location.Backups)
      assert(files.write(Backup.File.key(file), Content.utf8("PGDMP warning fixture")).isRight)
      val warning =
        "pg_restore: error: unrecognized configuration parameter transaction_timeout\npg_restore: warning: errors ignored on restore: 1\n"
      val processes = Processes.scripted { (_, arguments) =>
        if arguments.contains(Argument("--list")) then Right(Ran(ExitCode.Success, Content.utf8("directory")))
        else Right(Ran(ExitCode(1), Content.utf8(warning)))
      }
      val source = StoredRestore(files, processes, Tool("pg_restore"), settings, clock, Files.Count(1024L))
      val ready = source.prepare(file).fold(problems => fail(problems.toString), identity)
      val restored = ready.restore().fold(problems => fail(problems.toString), identity)
      assertEquals(restored.warnings.size, 2)
      assertEquals(ready.restore().left.toOption.map(_.head), Some(Restore.Refused.Reused))
    }

  test("a real archive restores every application row and sequence losslessly into a separate test copy"):
    TestDatabase.scratch("m8_restore_source") { source =>
      val version = TestDatabase.opened(source, Instance.Holder("m8-restore-source"))(database =>
        database.migrate().fold(problems => fail(problems.toString), identity)
      )
      TestDatabase.scripted(
        suite = "m8_restore_source",
        script = """INSERT INTO sources
        (citekey, title, authors, ocr_markdown, uid, origin, creator) VALUES
        ('zqrestore', 'Żółć and Γραφή', ARRAY['Synthetic author'], E'first line\nsecond line',
         '00000000-0000-0000-0000-000000000101', '00000000-0000-0000-0000-000000000001', '{"kind":"unattributed","surface":"rest"}');
        CREATE TABLE m8_restore_values (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
          payload bytea, metadata jsonb, nullable text);
        INSERT INTO m8_restore_values (payload, metadata, nullable)
          VALUES (decode('0001ff0d0a', 'hex'), '{"nested":[null,true,"é"]}', NULL);
        INSERT INTO log_events (id, at, trace, kind, problem, event) VALUES
          ('00000000-0000-0000-0000-000000000201', now(),
           '00000000-0000-0000-0000-000000000202', 'fixture', false, '{"fixture":true}');"""
      )
      TestDatabase.scratch("m8_restore_copy") { copy =>
        TestDatabase.opened(copy, Instance.Holder("m8-restore-copy"))(database => assert(database.migrate().isRight))
        Files
          .temporary(Location.Backups) {
            val files = summon[Files]
            val processes = Processes.launching(Map(Tool("pg_dump") -> limits, Tool("pg_restore") -> limits))
            val dump = StoredArchives
              .postgres(processes, Tool("pg_dump"), source, excluded)
              .fold(problems => fail(problems.toString), identity)
            val archive = StoredArchives(files, dump, clock, Files.Count(65536L))
              .create(Backup.Time.now(clock), Backup.Keep(2))
              .fold(problems => fail(problems.toString), identity)
            val expected = TestDatabase.contents(source, Set("log_events", "log_writes", "log_counts"))
            assert(expected("sources").nonEmpty)
            assert(expected("m8_restore_values").head.contains("0001ff0d0a"))
            val restore = StoredRestore(files, processes, Tool("pg_restore"), copy, clock, Files.Count(65536L))
            val prepared = restore.prepare(archive.file).fold(problems => fail(problems.toString), identity)
            assert(prepared.run().isRight)
            assertEquals(TestDatabase.contents(copy, Set("log_events", "log_writes", "log_counts")), expected)
            val restored = TestDatabase.contents(copy, Set.empty)
            Vector("log_events", "log_writes", "log_counts").foreach(name => assertEquals(restored(name), Vector.empty))
            TestDatabase.opened(copy, Instance.Holder("m8-restored-validate"))(database =>
              assertEquals(database.migrate(), Right(version))
            )
            assertEquals(TestDatabase.contents(copy, Set("log_events", "log_writes", "log_counts")), expected)
          }
          .fold(problems => fail(problems.toString), identity)
      }
    }

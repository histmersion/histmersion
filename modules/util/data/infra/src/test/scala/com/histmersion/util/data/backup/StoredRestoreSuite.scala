package com.histmersion
package util.data.backup

import util.database.{
  DatabaseProblem,
  DatabaseSettings,
  Instance,
  Migrator,
  Replacement,
  Replacing,
  Schema,
  TestDatabase
}
import util.process.{Argument, ExitCode, Processes, Ran, Run, Tool}
import util.storage.{Content, Files, Key, Location}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

import scala.collection.mutable.ArrayBuffer
import scala.io.Source

final class StoredRestoreSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-13T10:11:12Z"), ZoneOffset.UTC)
  private def limits: Run.Limits = Run.Limits(Run.Time(60000L), Run.Output(16777216), Run.Grace(1000L))
  private def file: Backup.File = Backup.File("fixture.dump")
  private def jobs: Restore.Jobs = Restore.Jobs(2)
  private def excluded: Vector[Schema.Table] =
    Vector(Schema.Table("log_events"), Schema.Table("log_writes"), Schema.Table("log_counts"))

  private def masterRows: String =
    val rows = Source.fromResource("backup/master-v116-rows.sql")
    try rows.mkString
    finally rows.close()

  private def names(settings: DatabaseSettings): Replacement.Names =
    Replacing.of(settings).fold(problems => fail(problems.toString), _.names)

  private def cleared(settings: DatabaseSettings): Unit =
    val replacing = names(settings)
    TestDatabase.discard(replacing.scratch.toString)
    TestDatabase.discard(replacing.replaced.toString)

  private def databases(settings: DatabaseSettings, name: Replacement.Name): Vector[String] =
    TestDatabase.answer(
      settings,
      s"SELECT count(*) FROM pg_database WHERE datname = '$name'"
    )

  test("preflight, a changed archive and one-shot execution are identical on mounted and memory files"):
    TestDatabase.scratch("m8_restore_contract") { settings =>
      def contract(files: Files): Unit =
        val calls = ArrayBuffer.empty[Vector[Argument]]
        val processes = Processes.scripted { (_, arguments) =>
          calls += arguments
          Right(Ran(ExitCode.Success, Content.utf8("directory")))
        }
        val restore = StoredRestore(files, processes, Tool("pg_restore"), settings, jobs, clock, Files.Count(1024L))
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
        assertEquals(ready.run().left.toOption.map(_.head), Some(Restore.Refused.Reused))
        val failed = StoredRestore(
          files,
          Processes.scripted((_, _) => Right(Ran(ExitCode(1), Content.utf8("failed")))),
          Tool("pg_restore"),
          settings,
          jobs,
          clock,
          Files.Count(1024L)
        )
        assertEquals(failed.prepare(file).left.toOption.map(_.head), Some(Restore.Refused.ToolFailed(ExitCode(1))))
      contract(Files.inMemory(Location.Backups))
      Files.temporary(Location.Backups)(contract(summon[Files])).fold(problems => fail(problems.toString), identity)
    }

  test("a pg_restore error the classifier does not know fails the restore, discards the scratch, leaves live alone"):
    TestDatabase.scratch("m8_restore_failure") { settings =>
      val _ = TestDatabase.answer(settings, "CREATE TABLE m8_marker (v text); INSERT INTO m8_marker VALUES ('live')")
      val files = Files.inMemory(Location.Backups)
      assert(files.write(Backup.File.key(file), Content.utf8("PGDMP fixture")).isRight)
      val calls = ArrayBuffer.empty[Vector[Argument]]
      val failure =
        """pg_restore: error: could not execute query: ERROR:  could not extend file: No space left on device
          |Command was: COPY public.sources (citekey, title) FROM stdin;
          |pg_restore: warning: errors ignored on restore: 1
          |""".stripMargin
      val processes = Processes.scripted { (_, arguments) =>
        calls += arguments
        if arguments.contains(Argument("--list")) then Right(Ran(ExitCode.Success, Content.utf8("")))
        else Right(Ran(ExitCode(1), Content.utf8(failure)))
      }
      try
        val ready = StoredRestore(files, processes, Tool("pg_restore"), settings, jobs, clock, Files.Count(1024L))
          .prepare(file)
          .fold(problems => fail(problems.toString), identity)
        val refused = ready.restore().left.toOption.map(_.head)
        assert(
          refused.exists {
            case Restore.Refused.Failed(exit, errors) => exit == ExitCode(1) && errors.size == 1
            case _                                    => false
          },
          refused
        )
        val loading = calls.last
        assert(!loading.contains(Argument("--clean")), loading)
        assert(loading.containsSlice(Vector(Argument("--jobs"), Argument("2"))), loading)
        assert(loading.contains(Argument.lift.carried(names(settings).scratch)), loading)
        assertEquals(TestDatabase.answer(settings, "SELECT v FROM m8_marker"), Vector("live"))
        assertEquals(databases(settings, names(settings).scratch), Vector("0"))
        assertEquals(databases(settings, names(settings).replaced), Vector("0"))
      finally cleared(settings)
    }

  test("a real archive restores every application row into the live name; the replaced database is kept"):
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
        val _ = TestDatabase.answer(copy, "CREATE TABLE m8_marker (v text); INSERT INTO m8_marker VALUES ('newer')")
        try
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
              val restore =
                StoredRestore(files, processes, Tool("pg_restore"), copy, jobs, clock, Files.Count(65536L))
              val prepared = restore.prepare(archive.file).fold(problems => fail(problems.toString), identity)
              val completed = prepared.restore().fold(problems => fail(problems.toString), identity)
              assertEquals(completed.replaced, Some(names(copy).replaced))
              assertEquals(TestDatabase.contents(copy, Set("log_events", "log_writes", "log_counts")), expected)
              val restored = TestDatabase.contents(copy, Set.empty)
              Vector("log_events", "log_writes", "log_counts")
                .foreach(name => assertEquals(restored(name), Vector.empty))
              val kept = TestDatabase.on(copy, names(copy).replaced.toString)
              assertEquals(TestDatabase.answer(kept, "SELECT v FROM m8_marker"), Vector("newer"))
              TestDatabase.opened(copy, Instance.Holder("m8-restored-validate"))(database =>
                assertEquals(database.migrate(), Right(version))
              )
              assertEquals(TestDatabase.contents(copy, Set("log_events", "log_writes", "log_counts")), expected)
            }
            .fold(problems => fail(problems.toString), identity)
        finally cleared(copy)
      }
    }

  test("an archive master's schema (V116) wrote restores, migrates to the head and keeps every row and sequence"):
    TestDatabase.scratch("m8_restore_v116", start = TestDatabase.Start.Empty) { source =>
      TestDatabase.migratedTo(source, Schema.Version("116"))
      TestDatabase.scripted(suite = "m8_restore_v116", script = masterRows)
      val logs = Set("log_events", "log_writes", "log_counts")
      val history = "SELECT to_jsonb(h)::text FROM flyway_schema_history h ORDER BY installed_rank"
      val approvalsBesideProposal = "SELECT (to_jsonb(a) - 'proposal')::text FROM approvals a ORDER BY id"
      val otherProposals = "SELECT proposal::text FROM approvals WHERE kind <> 'article-plan' ORDER BY id"
      val expected = TestDatabase.contents(source, logs)
      val masterHistory = TestDatabase.answer(source, history)
      assertEquals(
        TestDatabase.answer(source, "SELECT max(version::int)::text FROM flyway_schema_history"),
        Vector("116")
      )
      Vector(
        "sources",
        "findings",
        "places",
        "events",
        "periods",
        "assets",
        "articles",
        "goals",
        "jobs",
        "agent_managers",
        "manager_items",
        "approvals",
        "queue_items",
        "acquire_attempts",
        "bookmarks",
        "notes",
        "tombstones",
        "merges"
      ).foreach(table => assert(expected(table).nonEmpty, table))
      TestDatabase.scratch("m8_restore_v116_live") { live =>
        val _ = TestDatabase.answer(live, "CREATE TABLE m8_marker (v text); INSERT INTO m8_marker VALUES ('head')")
        try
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
              val completed =
                StoredRestore(files, processes, Tool("pg_restore"), live, jobs, clock, Files.Count(65536L))
                  .prepare(archive.file)
                  .flatMap(_.restore())
                  .fold(problems => fail(problems.toString), identity)
              assertEquals(completed.replaced, Some(names(live).replaced))
              assertEquals(TestDatabase.contents(live, logs), expected)
              TestDatabase.opened(live, Instance.Holder("m8-restored-v116"))(database =>
                assertEquals(database.migrate(), Right(Migrator.known))
              )
              val migrated = TestDatabase.contents(live, logs)
              val rewritten = Set("flyway_schema_history", "approvals")
              val added = Set("source_places", "source_place_labels", "model_cooldowns")
              assertEquals(migrated.keySet -- expected.keySet, added)
              assertEquals(migrated -- rewritten -- added, expected -- rewritten)
              assertEquals(TestDatabase.answer(live, history).take(masterHistory.size), masterHistory)
              assertEquals(
                TestDatabase.answer(live, "SELECT bool_and(success)::text FROM flyway_schema_history"),
                Vector("true")
              )
              assertEquals(
                TestDatabase.answer(live, approvalsBesideProposal),
                TestDatabase.answer(source, approvalsBesideProposal)
              )
              assertEquals(TestDatabase.answer(live, otherProposals), TestDatabase.answer(source, otherProposals))
              assertEquals(
                TestDatabase
                  .answer(live, "SELECT proposal -> 'dropped' ->> 0 FROM approvals WHERE kind = 'article-plan'"),
                Vector("""{"case": "Text", "data": null, "text": "a dropped topic", "group": "Content"}""")
              )
              assertEquals(
                TestDatabase.answer(live, "SELECT citekey || ' ' || place_id || ' ' || label FROM source_places"),
                Vector("zqmaster zq-place Zq Harbour")
              )
              assertEquals(
                TestDatabase.answer(
                  live,
                  """INSERT INTO queue_items (list, text, actor, creator)
                     VALUES ('tasks', 'Written after the migration', 'person', '{"kind":"unattributed","surface":"rest"}')
                     RETURNING id::text"""
                ),
                Vector("3")
              )
              val _ = TestDatabase.answer(
                live,
                """INSERT INTO findings (id, citekey, claim, creator)
                   VALUES ('zq-finding-2', 'zqcited', 'Written after the migration.', '{"kind":"unattributed","surface":"rest"}');
                   INSERT INTO finding_places (finding_id, place_id) VALUES ('zq-finding-2', 'zq-place')"""
              )
              assertEquals(
                TestDatabase.answer(live, "SELECT citekey FROM source_places ORDER BY citekey"),
                Vector("zqcited", "zqmaster")
              )
            }
            .fold(problems => fail(problems.toString), identity)
        finally cleared(live)
      }
    }

  test("an archive whose schema this app cannot read is refused before the live database changes"):
    TestDatabase.scratch("m8_restore_old") { source =>
      val _ = TestDatabase.answer(source, "DELETE FROM flyway_schema_history WHERE version::int > 113")
      TestDatabase.scratch("m8_restore_target") { live =>
        val _ = TestDatabase.answer(live, "CREATE TABLE m8_marker (v text); INSERT INTO m8_marker VALUES ('live')")
        try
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
              val prepared = StoredRestore(files, processes, Tool("pg_restore"), live, jobs, clock, Files.Count(65536L))
                .prepare(archive.file)
                .fold(problems => fail(problems.toString), identity)
              assertEquals(
                prepared.restore().left.toOption.map(_.head),
                Some(DatabaseProblem.SchemaBehind(found = Schema.Version("113"), required = Schema.Version("116")))
              )
              assertEquals(TestDatabase.answer(live, "SELECT v FROM m8_marker"), Vector("live"))
              assertEquals(databases(live, names(live).scratch), Vector("0"))
            }
            .fold(problems => fail(problems.toString), identity)
        finally cleared(live)
      }
    }

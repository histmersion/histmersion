package com.histmersion
package server

import domain.automation.worklists.{PostgresQueueRepository, QueueFile, QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.Carried
import util.database.{Instance, SharedMemory, TestDatabase}
import util.identity.{Ids, Origin}
import util.runtime.Scope
import util.settings.Access

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.Uri
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.{Clock, Instant, ZoneOffset}
import java.util.{Random, UUID}

final class QueueFilesSuite extends FunSuite:
  private val tasks =
    "# Tasks\n\nWhat is left.\n\n---\n\n## Reading\n- [ ] re-read the survey\n  with the maps\n- [x] check the walls\n\n" +
      "Prose under reading.\n\n## Writing\n- [ ] draft the harbour\n"

  private object Fixture extends Newtype[String, Pure]:
    def file(raw: String): QueueFile.Text = QueueFile.Text.lift.carried(carry(raw))
    def text(file: QueueFile.Text): String = unwrap(lift.carried(file))

  private val clock = Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC)

  private def site: Carried.Site = Carried.Site(clock, Ids(clock, Random(31)), Id.of[Origin](UUID(1L, 9L)))

  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def contract(queues: QueueService): Unit =
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
    val parsed = QueueFile.parsed(QueueItem.List.Tasks, Fixture.file(tasks))
    val first = value(queues.replace(parsed, QueueFile.Mode.Replace))
    assertEquals(first, QueueFile.Imported(QueueFile.Count(3), QueueFile.Count(2), QueueFile.Count(0)))
    val stored = value(queues.listed(QueueItem.List.Tasks))
    assertEquals(stored.map(_.status), Vector(QueueItem.Status.Note) ++ parsed.entries.drop(1).map(_.status))
    assertEquals(stored.filter(_.status == QueueItem.Status.Done).map(_.doneAt.isDefined), Vector(true))
    assertEquals(Fixture.text(QueueFile.of(QueueItem.List.Tasks, stored).text), tasks)
    val merged = value(queues.replace(parsed, QueueFile.Mode.Merge))
    assertEquals(merged.replaced, QueueFile.Count(0))
    assertEquals(value(queues.listed(QueueItem.List.Tasks)).size, 10)
    val replaced = value(queues.replace(parsed, QueueFile.Mode.Replace))
    assertEquals(replaced.replaced, QueueFile.Count(10))
    assertEquals(value(queues.listed(QueueItem.List.Tasks)).size, 5)
    assertEquals(value(queues.listed(QueueItem.List.Log)), Vector.empty)

  test("a work list's file replaces or joins the list and renders back the same on the in-memory twin"):
    contract(QueueService.InMemory(SharedMemory().cell(Vector.empty), site))

  test("a work list's file replaces or joins the list and renders back the same on PostgreSQL"):
    TestDatabase.scratch("queuefiles") { settings =>
      TestDatabase.opened(settings, Instance.Holder("queue-files")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        contract(QueueService(database.transactor, PostgresQueueRepository(), site))
      }
    }

  test("the queue files are served, read back and mirrored under meta/"):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition
    val server = NettySyncServer(composition.options)
      .host("127.0.0.1")
      .port(0)
      .addEndpoints(composition.served.toList)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      def at(path: String): Uri = Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path")
      def got(path: String): (Int, String) =
        val answer = basicRequest.get(at(path)).send(client)
        (answer.code.code, answer.body.merge)
      def posted(path: String, body: String): (Int, String) =
        val answer = basicRequest.post(at(path)).header("Content-Type", "application/json").body(body).send(client)
        (answer.code.code, answer.body.merge)
      try
        val escaped = tasks.replace("\n", "\\n")
        assertEquals(
          posted(path = "/api/queue/tasks/import", body = s"""{"text":"$escaped"}"""),
          (200, """{"list":"tasks","items":3,"notes":2,"replaced":0}""")
        )
        assertEquals(got("/api/queue/tasks/export"), (200, tasks))
        assertEquals(got("/api/mirror/meta/TASKS"), (200, tasks))
        val (_, index) = got("/api/mirror")
        Vector("meta/ACQUIRE.md", "meta/TASKS.md", "meta/LOG.md").foreach(path => assert(index.contains(path), index))
        assert(got("/api/queue/log/export")._2.startsWith("# 📓 LOG — project worklog"))
        assertEquals(
          posted(path = "/api/queue/tasks/import", body = s"""{"text":"$escaped","replace":false}"""),
          (200, """{"list":"tasks","items":3,"notes":2,"replaced":0}""")
        )
        val (status, refused) = got("/api/queue/nonsense/export")
        assertEquals(status, 400, refused)
        assert(refused.contains("UnknownList"), refused)
      finally client.close()
    }

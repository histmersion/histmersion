package com.histmersion

import kernel.boundary.cli.NewtypeCli.spelled

package cli {
  import api.data.backup.BackupOperations
  import api.kernel.operation.Command
  import cli.kernel.{Exit, FileAccess, Shell, Transport}
  import util.console.Console
  import util.storage.{Content, Files, Key, Location}

  import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
  import munit.FunSuite

  import java.time.Instant
  import java.util.concurrent.atomic.AtomicInteger

  import scala.collection.mutable.ArrayBuffer

  final class BackupCommandSuite extends FunSuite:
    import BackupCommandSuite.{listing, status}

    final private class Recorded extends Console:
      val lines: ArrayBuffer[String] = ArrayBuffer.empty
      val problems: ArrayBuffer[String] = ArrayBuffer.empty
      def line(text: String): Unit = lines += text
      def problem(text: String): Unit = problems += text

    test("backup follows the same job, strips local options and downloads binary bytes only after completion"):
      Files
        .temporary(Location.Scratch) {
          val files = summon[Files]
          val requests: ArrayBuffer[Transport.Request] = ArrayBuffer.empty
          val pauses = AtomicInteger(0)
          val bytes = Vector[Byte](0, 1, -1, 13, 10)
          val transport = new Transport:
            override def pause(failures: Int): Unit =
              val _ = failures
              val _ = pauses.incrementAndGet()
            def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
              requests += request
              Right(
                Transport.Answer(
                  200,
                  if request.url.path.lastOption.contains("commands") then listing
                  else if request.method == Command.Method.Post then status("running")
                  else status("done")
                )
              )
            override def download(
                request: Transport.Request,
                sink: FileAccess.Binary^
            ): Either[Transport.Rejected, Unit] =
              requests += request
              sink
                .write(bytes.take(2))
                .flatMap(_ => sink.write(bytes.drop(2)))
                .left
                .map(reason => Transport.Rejected(Exit.Fault, reason))
          given recorded: Recorded = Recorded()
          val exit = Shell(
            transport,
            Shell.Reach(server = Some("http://127.0.0.1:1"), key = Some("token")),
            CatalogueRendering.every,
            ProjectionFiles()
          )
            .run(Vector("backup", "--output", files.path(Key("backup.dump")).spelled))
          assertEquals(exit, Exit.Done)
          assertEquals(pauses.get(), 1)
          assert(requests.forall(_.key.contains("token")))
          assertEquals(
            requests.toVector.map(_.url.toString.stripPrefix("http://127.0.0.1:1")),
            Vector("/api/commands", "/api/backup", "/api/backup/status", "/api/backups/fixture.dump")
          )
          assertEquals(files.read(Key("backup.dump")).map(_.toBytes.toVector), Right(bytes))
          assertEquals(files.list(Key.Root), Right(Vector(Key("backup.dump"))))
          assert(recorded.lines.exists(_.contains("Backup written")))
        }
        .fold(problems => fail(problems.toString), identity)

    test("a failed or replaced job never downloads and never resubmits creation"):
      Vector(status(state = "failed", file = "fixture.dump"), status(state = "done", file = "other.dump")).foreach {
        terminal =>
          val posts = AtomicInteger(0)
          val transport = new Transport:
            def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
              if request.method == Command.Method.Post then
                val _ = posts.incrementAndGet()
              Right(
                Transport.Answer(
                  200,
                  if request.url.path.lastOption.contains("commands") then listing
                  else if request.method == Command.Method.Post then status("running")
                  else terminal
                )
              )
          given Recorded = Recorded()
          val exit = Shell(transport, Shell.Reach(server = Some("http://127.0.0.1:1"), key = None), Shell.Rendering.raw)
            .run(Vector("backup", "--output", "unused.dump"))
          assert(Set(Exit.Unavailable, Exit.Conflict).contains(exit))
          assertEquals(posts.get(), 1)
      }

    test("a follow deadline exits unknown and transient polls retry without resubmitting the backup"):
      Vector(true, false).foreach { timedOut =>
        val posts = AtomicInteger(0)
        val polls = AtomicInteger(0)
        val pauses: ArrayBuffer[Int] = ArrayBuffer.empty
        val transport = new Transport:
          override def attempts: Int = 5
          override def expired(started: Instant): Boolean =
            val _ = started
            timedOut
          override def pause(failures: Int): Unit = pauses += failures
          def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
            if request.url.path.lastOption.contains("commands") then Right(Transport.Answer(200, listing))
            else if request.method == Command.Method.Post then
              val _ = posts.incrementAndGet()
              Right(Transport.Answer(200, status("running")))
            else if polls.incrementAndGet() == 1 then
              Left(Transport.Unreachable(request.url, "temporarily unavailable"))
            else Right(Transport.Answer(200, status("done")))
        given Recorded = Recorded()
        val exit =
          Shell(transport, Shell.Reach(server = Some("http://127.0.0.1:1"), key = None), Shell.Rendering.raw)
            .run(Vector("backup"))
        assertEquals(exit, if timedOut then Exit.Unknown else Exit.Done)
        assertEquals(posts.get(), 1)
        assertEquals(pauses.toVector, if timedOut then Vector.empty else Vector(0, 1))
      }

    test("master's download option writes the server's filename into the chosen directory"):
      Files
        .temporary(Location.Scratch) {
          val files = summon[Files]
          val requests: ArrayBuffer[Transport.Request] = ArrayBuffer.empty
          val transport = new Transport:
            def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
              requests += request
              Right(
                Transport
                  .Answer(200, if request.url.path.lastOption.contains("commands") then listing else status("done"))
              )
            override def download(
                request: Transport.Request,
                sink: FileAccess.Binary^
            ): Either[Transport.Rejected, Unit] =
              requests += request
              sink.write(Vector[Byte](0, -1)).left.map(reason => Transport.Rejected(Exit.Fault, reason))
          given Recorded = Recorded()
          val exit =
            Shell(
              transport,
              Shell.Reach(server = Some("http://127.0.0.1:1"), key = None),
              Shell.Rendering.raw,
              ProjectionFiles()
            )
              .run(Vector("backup", "--download", files.path(Key.Root).spelled))
          assertEquals(exit, Exit.Done)
          assert(requests.forall(!_.url.toString.contains("download=")))
          assert(requests.last.url.path.lastOption.contains("fixture.dump"))
          assertEquals(files.read(Key("fixture.dump")).map(_.toBytes.toVector), Right(Vector[Byte](0, -1)))
        }
        .fold(problems => fail(problems.toString), identity)

    test("a failed binary transfer removes the partial file and an existing destination is preserved"):
      Files
        .temporary(Location.Scratch) {
          val files = summon[Files]
          val destination = files.path(Key("archive.dump")).spelled
          val projection = ProjectionFiles()
          assert(
            projection
              .binary(destination)(sink => sink.write(Vector[Byte](1, 2)).flatMap(_ => Left("truncated")))
              .isLeft
          )
          assertEquals(files.list(Key.Root), Right(Vector.empty))
          assertEquals(files.write(Key("archive.dump"), Content.utf8("existing")), Right(()))
          var started = false
          assert(projection.binary(destination) { _ => started = true; Right(()) }.isLeft)
          assert(!started)
          assertEquals(files.read(Key("archive.dump")).map(_.text), Right("existing"))
        }
        .fold(problems => fail(problems.toString), identity)

  object BackupCommandSuite:
    private def listing: String = writeToString(
      Command.Listing(
        Vector(
          BackupOperations.command(BackupOperations.Create),
          BackupOperations.command(BackupOperations.Status),
          BackupOperations.command(BackupOperations.List),
          BackupOperations.command(BackupOperations.Download)
        )
      )
    )
    private def status(state: String, file: String = "fixture.dump"): String =
      s"""{"file":"$file","state":"$state","durationMs":0,"bytes":5,"sha256":null,"problems":null,"pruned":[]}"""
}

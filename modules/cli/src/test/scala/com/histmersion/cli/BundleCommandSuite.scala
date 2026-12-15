package com.histmersion

import kernel.boundary.cli.NewtypeCli.spelled

package cli {

  import api.data.exchange.{Bundle, BundleOperations}
  import api.kernel.operation.Command
  import cli.kernel.{Exit, FileAccess, Shell, Transport}
  import util.console.Console
  import util.storage.{Content, Files, Key, Location}

  import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
  import munit.FunSuite

  import scala.collection.mutable.ArrayBuffer

  final class BundleCommandSuite extends FunSuite:
    final private class Recorded extends Console:
      val lines: ArrayBuffer[String] = ArrayBuffer.empty[String]
      val problems: ArrayBuffer[String] = ArrayBuffer.empty[String]
      def line(text: String): Unit = lines += text
      def problem(text: String): Unit = problems += text

    private def listing: String = writeToString(
      Command.Listing(BundleOperations.operations.map(declared => BundleOperations.command(declared.declared)))
    )

    test("binary verify streams file bytes, renders Markdown and preserves the refusal exit with JSON"):
      Files
        .temporary(Location.Scratch) {
          val files = summon[Files]
          val bytes = Vector[Byte](0, 1, -1, 13, 10)
          assertEquals(files.write(Key("fixture.hmx"), Content.ofVector(bytes)), Right(()))
          val received = ArrayBuffer.empty[Vector[Byte]]
          val paths = ArrayBuffer.empty[String]
          val transport = new Transport:
            def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
              assertEquals(request.url.path.lastOption, Some("commands"))
              Right(Transport.Answer(200, listing))
            override def upload(
                request: Transport.Request,
                source: FileAccess.Source^
            ): Either[Transport.Unreachable, Transport.Answer] =
              assertEquals(request.method, Command.Method.Post)
              paths += request.url.path.mkString("/")
              var next = source.next().fold(reason => fail(reason), identity)
              while next.nonEmpty do
                received ++= next
                next = source.next().fold(reason => fail(reason), identity)
              Right(
                Transport.Answer(
                  200,
                  writeToString(Bundle.Verified(Bundle.Ok.failed, None, Bundle.Blobs.Count(0), Vector.empty))
                )
              )
          given recorded: Recorded = Recorded()
          val shell = Shell(
            transport,
            Shell.Reach(server = Some("http://127.0.0.1:1"), key = None),
            CatalogueRendering.every,
            ProjectionFiles(Some(Files.Count(2L)))
          )
          val path = files.path(Key("fixture.hmx")).spelled
          assertEquals(shell.run(Vector("bundle", "verify", path)), Exit.Refused)
          assertEquals(recorded.lines.lastOption, Some("Bundle verification failed."))
          assertEquals(received.toVector, Vector(bytes.take(2), bytes.slice(2, 4), bytes.drop(4)))
          assertEquals(shell.run(Vector("bundle", "verify", path, "--json")), Exit.Refused)
          assert(recorded.lines.lastOption.exists(_.contains("\"ok\":false")))
          assertEquals(paths.toVector, Vector.fill(2)("api/bundle/verify"))
          assertEquals(shell.run(Vector("bundle", "verify", files.path(Key("missing.hmx")).spelled)), Exit.Usage)
          assertEquals(paths.size, 2)
        }
        .fold(problems => fail(problems.toString), identity)
}

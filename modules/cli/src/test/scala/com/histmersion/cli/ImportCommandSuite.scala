package com.histmersion

import kernel.boundary.cli.NewtypeCli.spelled

package cli {

  import api.data.exchange.{BundleOperations, MergeOperations}
  import api.kernel.operation.Command
  import cli.kernel.{Exit, Fields, FileAccess, Shell, Transport}
  import util.console.Console
  import util.storage.{Content, Files, Key, Location}

  import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
  import munit.FunSuite

  import scala.collection.mutable.ArrayBuffer

  final class ImportCommandSuite extends FunSuite:
    test("direct and kept import commands project dry runs through the declared operations"):
      Files
        .temporary(Location.Scratch) {
          val files = summon[Files]
          val bytes = Vector[Byte](0, 1, -1, 13, 10)
          assertEquals(files.write(Key("fixture.hmx"), Content.ofVector(bytes)), Right(()))
          val digest = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
          val listing = writeToString(
            Command.Listing(
              Vector(
                BundleOperations.command(BundleOperations.Import),
                MergeOperations.command(MergeOperations.Import)
              )
            )
          )
          val requests = ArrayBuffer.empty[Transport.Request]
          val received = ArrayBuffer.empty[Vector[Byte]]
          val answer = Transport.Answer(200, """{"ok":true,"dryRun":true,"applied":false}""")
          val transport = new Transport:
            def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
              if request.url.path.lastOption.contains("commands") then Right(Transport.Answer(200, listing))
              else
                requests += request
                Right(answer)
            override def upload(
                request: Transport.Request,
                source: FileAccess.Source^
            ): Either[Transport.Unreachable, Transport.Answer] =
              requests += request
              var next = source.next().fold(reason => fail(reason), identity)
              while next.nonEmpty do
                received ++= next
                next = source.next().fold(reason => fail(reason), identity)
              Right(answer)
          given Console = new Console:
            def line(text: String): Unit =
              val _ = text
            def problem(text: String): Unit = fail(text)
          val shell = Shell(
            transport,
            Shell.Reach(server = Some("http://127.0.0.1:1"), key = None),
            Shell.Rendering.raw,
            ProjectionFiles(Some(Files.Count(2L)))
          )
          assertEquals(
            shell.run(Vector("bundle", "import", files.path(Key("fixture.hmx")).spelled, "--dryRun", "--json")),
            Exit.Done
          )
          assertEquals(requests.last.url.path.mkString("/"), "api/bundle/import")
          assertEquals(requests.last.url.params.get("dryRun"), Some("true"))
          assertEquals(received.toVector, Vector(bytes.take(2), bytes.slice(2, 4), bytes.drop(4)))
          assertEquals(shell.run(Vector("merge", "import", digest, "--dryRun", "--json")), Exit.Done)
          assertEquals(requests.last.url.path.mkString("/"), "api/merge/import")
          val body =
            Fields.decoded(requests.last.body.getOrElse(fail("no kept request"))).getOrElse(fail("invalid JSON"))
          assertEquals(Fields.at(body, Vector("bundle")).flatMap(_.asString), Some(digest))
          assertEquals(Fields.at(body, Vector("dryRun")).flatMap(_.asBoolean), Some(true))
        }
        .fold(problems => fail(problems.toString), identity)
}

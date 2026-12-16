package com.histmersion
package cli

import api.data.exchange.Merge
import cli.kernel.{Exit, FileAccess, Shell, Transport}
import util.console.Console

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite

import java.util.concurrent.atomic.AtomicBoolean

import scala.collection.mutable.ArrayBuffer

final class MergeCommandSuite extends FunSuite:
  private enum Verification derives CanEqual:
    case Valid, Refused
  private def digest: String = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
  private def plan: String =
    """{"bundleId":"00000000-0000-0000-0000-000000000001","from":{"id":"00000000-0000-0000-0000-000000000002"},"into":{"id":"00000000-0000-0000-0000-000000000003"},"formatVersion":2,"schemaVersion":"116","planHash":"hash","matches":{"sources":0,"byUid":0,"byLedger":0,"byStrongKey":0,"byScore":0,"undecided":0,"unmatched":0,"deletedHere":0},"sources":[],"issues":[],"info":[],"problems":[],"resolutionErrors":[],"resolved":0,"changes":0,"template":"resolve: {}\n","ok":true}"""

  final private class Recorded extends Console:
    val lines: ArrayBuffer[String] = ArrayBuffer.empty
    val problems: ArrayBuffer[String] = ArrayBuffer.empty
    def line(text: String): Unit = lines += text
    def problem(text: String): Unit = problems += text

  final private class Local extends FileAccess:
    val written: ArrayBuffer[(String, String, String)] = ArrayBuffer.empty
    val reads: ArrayBuffer[String] = ArrayBuffer.empty
    def prepare(directory: String): Either[String, Unit] = Right(())
    def read(path: String): Either[String, FileAccess.Note] =
      reads += path
      if path == "choices.yaml" then
        Right(FileAccess.Note(text = "resolve: {}\n", modified = 0L, name = path, parent = "."))
      else Left("missing resolutions file")
    def notes(directory: String, skip: Set[String]): Either[String, Vector[String]] = Right(Vector.empty)
    def write(directory: String, relative: String, text: String): Either[String, Unit] =
      written += ((directory, relative, text))
      Right(())
    override def source[A](path: String)(work: FileAccess.Source^ => Either[String, A]): Either[String, A] =
      reads += path
      if path != "bundle.hmx" then Left("missing bundle")
      else
        val sent = AtomicBoolean(false)
        work(new FileAccess.Source:
          def next(): Either[String, Option[Vector[Byte]]] =
            if sent.getAndSet(true) then Right(None)
            else Right(Some(Vector(1.toByte, 2.toByte))))

  final private class Remote(verification: Verification = Verification.Valid) extends Transport:
    val requests: ArrayBuffer[Transport.Request] = ArrayBuffer.empty
    val uploaded: ArrayBuffer[Vector[Byte]] = ArrayBuffer.empty
    def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
      requests += request
      Right(Transport.Answer(200, plan))
    override def upload(
        request: Transport.Request,
        source: FileAccess.Source^
    ): Either[Transport.Unreachable, Transport.Answer] =
      requests += request
      uploaded += source.next().toOption.flatten.getOrElse(Vector.empty)
      assertEquals(source.next(), Right(None))
      Right(
        Transport.Answer(
          200,
          if verification == Verification.Refused then
            s"""{"sha256":"$digest","bytes":2,"problems":[{"group":"bundle","case":"Checksum","text":"bad checksum"}]}"""
          else s"""{"sha256":"$digest","bytes":2,"problems":[]}"""
        )
      )

  test("merge plan streams a local bundle and retains file selections, repeated flags and template bytes"):
    val files = Local()
    val remote = Remote()
    val console = Recorded()
    val options = Shell.Options.of(
      Vector(
        "merge",
        "plan",
        "bundle.hmx",
        "--resolutions",
        "choices.yaml",
        "--resolve",
        "S-one=keep-left",
        "--resolve",
        "A-one=keep-right",
        "--editions",
        "separate",
        "--write-template",
        "choices-out.yaml",
        "--json"
      )
    )
    assertEquals(
      MergeCommands(remote, Shell.Reach(server = Some("http://127.0.0.1:1"), key = Some("test-key")), files)
        .run(options)(using
          console
        ),
      Exit.Done
    )
    assertEquals(remote.uploaded.toVector, Vector(Vector(1.toByte, 2.toByte)))
    assertEquals(
      remote.requests.map(_.url.toString).toVector,
      Vector("http://127.0.0.1:1/api/bundle/upload", "http://127.0.0.1:1/api/merge/plan")
    )
    assert(remote.requests.forall(_.key.contains("test-key")))
    val request = readFromString[Merge.Plan.Request](remote.requests.last.body.getOrElse(fail("plan body")))
    assertEquals(request.bundle.toString, digest)
    assertEquals(request.resolutionFile, Some(Merge.Resolution.Text("resolve: {}\n")))
    assertEquals(
      request.resolve,
      Some(Vector(Merge.Resolution.Flag("S-one=keep-left"), Merge.Resolution.Flag("A-one=keep-right")))
    )
    assertEquals(request.editions, Some(Merge.Editions.Separate))
    assertEquals(
      files.written.toVector,
      Vector((".", "choices-out.yaml", "resolve: {}\n"))
    )
    assertEquals(readFromString[Merge.Plan](console.lines.head).planHash, Merge.Hash("hash"))

  test("a kept digest needs no local bundle access and missing selections fail before uploading"):
    val files = Local()
    val remote = Remote()
    val console = Recorded()
    val commands = MergeCommands(remote, Shell.Reach(server = Some("http://127.0.0.1:1"), key = None), files)
    assertEquals(commands.run(Shell.Options.of(Vector("merge", "plan", digest)))(using console), Exit.Done)
    assertEquals(remote.uploaded.size, 0)
    assertEquals(
      commands.run(Shell.Options.of(Vector("merge", "plan", "bundle.hmx", "--resolutions", "missing.yaml")))(using
        console
      ),
      Exit.Usage
    )
    assertEquals(remote.requests.size, 1)

  test("a failed upload verification never starts planning"):
    val files = Local()
    val remote = Remote(Verification.Refused)
    val console = Recorded()
    val commands = MergeCommands(remote, Shell.Reach(server = Some("http://127.0.0.1:1"), key = None), files)
    assertEquals(commands.run(Shell.Options.of(Vector("merge", "plan", "bundle.hmx")))(using console), Exit.Usage)
    assertEquals(remote.requests.size, 1)
    assertEquals(console.problems.toVector, Vector("bad checksum"))

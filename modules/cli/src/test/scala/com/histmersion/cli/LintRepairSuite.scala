package com.histmersion
package cli

import api.data.checks.Lint
import cli.kernel.{Exit, FileAccess, Shell, Transport}
import util.console.Console

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite

import java.util.concurrent.atomic.AtomicInteger

import scala.collection.mutable.ArrayBuffer

final class LintRepairSuite extends FunSuite:
  final private class Recorded extends Console:
    val lines: ArrayBuffer[String] = ArrayBuffer.empty
    val problems: ArrayBuffer[String] = ArrayBuffer.empty
    def line(text: String): Unit = lines += text
    def problem(text: String): Unit = problems += text

  final private class Local(text: String) extends FileAccess:
    val written: ArrayBuffer[(String, String, String)] = ArrayBuffer.empty
    def prepare(directory: String): Either[String, Unit] = Right(())
    def read(path: String): Either[String, FileAccess.Note] =
      if path == "notes/walls.md" then
        Right(FileAccess.Note(text = text, modified = 0L, name = "walls.md", parent = "notes"))
      else Left(s"no such file: $path")
    def notes(directory: String, skip: Set[String]): Either[String, Vector[String]] = Right(Vector.empty)
    def write(directory: String, relative: String, text: String): Either[String, Unit] =
      written += ((directory, relative, text))
      Right(())

  private def fixed(applied: Vector[String], reindexed: Int, remaining: Int): String =
    s"""{"applied":[${applied
        .map(line => s""""$line"""")
        .mkString(
          ","
        )}],"edgesResolved":1,"sourcesReindexed":$reindexed,"chunksWritten":${reindexed * 3},"remaining":$remaining,"findingsRegeocoded":0,"findingsPlaced":0,"placesReclassified":0,"placesMerged":0,"placesRelocated":0,"pointAreasRemoved":0,"pointAreasRemaining":0}"""

  private def report(subject: String, text: Option[String]): String =
    s"""{"subject":"$subject","issues":[],"fixed":["body: unescaped a wikilink"]${text.fold("")(value =>
        s""","text":${writeToString(Json.fromString(value))}"""
      )}}"""

  private def reach: Shell.Reach = Shell.Reach(server = Some("http://127.0.0.1:1"), key = Some("test-key"))

  private def run(arguments: Vector[String], files: FileAccess, transport: Transport): (Exit, Recorded) =
    val console = Recorded()
    val exit = LintRepair(transport, reach, files).run(Shell.Options.of(arguments))(using console)
    (exit, console)

  test("the corpus repair calls the fix again while sources stay stale, and adds up what every pass did"):
    val passes = AtomicInteger(0)
    val urls = ArrayBuffer.empty[String]
    val transport = Transport.scripted { request =>
      urls += request.url.toString
      Right(passes.incrementAndGet() match
        case 1 => Transport.Answer(200, fixed(Vector("resolve-edges: 1"), reindexed = 50, remaining = 70))
        case 2 => Transport.Answer(200, fixed(Vector.empty, reindexed = 50, remaining = 20))
        case _ => Transport.Answer(200, fixed(Vector.empty, reindexed = 20, remaining = 0)))
    }
    val (exit, console) =
      run(Vector("lint", "repair", "--rule", "finding-geocode", "--json"), Local(""), transport)
    assertEquals(exit, Exit.Done)
    assertEquals(passes.get(), 3)
    assert(urls.forall(_ == "http://127.0.0.1:1/api/lint/fix?rule=finding-geocode"), urls.toString)
    val total = readFromString[Lint.Fixed](console.lines.head)
    assertEquals(
      (total.applied, total.sourcesReindexed, total.chunksWritten, total.edgesResolved, total.remaining),
      (Vector(Lint.Applied("resolve-edges: 1")), Lint.Count(120), Lint.Count(360), Lint.Count(3), Lint.Count(0))
    )

  test("a corpus pass that reindexes nothing while sources stay stale ends the loop"):
    val passes = AtomicInteger(0)
    val transport = Transport.scripted { _ =>
      Right(passes.incrementAndGet() match
        case 1 => Transport.Answer(200, fixed(Vector.empty, reindexed = 5, remaining = 9))
        case _ => Transport.Answer(200, fixed(Vector.empty, reindexed = 0, remaining = 9)))
    }
    val (exit, console) = run(Vector("lint", "repair"), Local(""), transport)
    assertEquals(exit, Exit.Done)
    assertEquals(passes.get(), 2)
    assert(console.lines.head.contains("still stale: 9"), console.lines.head)

  test("an article and a source are repaired through their own fix operations"):
    val urls = ArrayBuffer.empty[String]
    val transport = Transport.scripted { request =>
      urls += request.url.toString
      Right(Transport.Answer(200, report("subject", None)))
    }
    assertEquals(run(Vector("lint", "repair", "--article", "zr_walls"), Local(""), transport)._1, Exit.Done)
    assertEquals(run(Vector("lint", "repair", "--source", "zr1990_walls"), Local(""), transport)._1, Exit.Done)
    assertEquals(
      urls.toVector,
      Vector(
        "http://127.0.0.1:1/api/articles/zr_walls/lint/fix",
        "http://127.0.0.1:1/api/sources/zr1990_walls/lint/fix"
      )
    )

  test("a file's body is repaired by the server and written back under its own frontmatter"):
    val note = "---\ntitle: Walls\n---\nThe \\[\\[zr1990_walls\\]\\] say so.\n"
    val files = Local(note)
    val bodies = ArrayBuffer.empty[String]
    val transport = Transport.scripted { request =>
      request.body.foreach(sent => bodies += sent)
      Right(Transport.Answer(200, report("text", Some("The [[zr1990_walls]] say so.\n"))))
    }
    val (exit, console) = run(Vector("lint", "repair", "--file", "notes/walls.md"), files, transport)
    assertEquals(exit, Exit.Done)
    val sent = readFromString[Json](bodies.head).asObject.getOrElse(fail("no object sent"))
    assertEquals(sent("text").flatMap(_.asString), Some("The \\[\\[zr1990_walls\\]\\] say so.\n"))
    assertEquals(sent("field").flatMap(_.asString), Some("body"))
    assertEquals(sent("fix").flatMap(_.asBoolean), Some(true))
    assertEquals(
      files.written.toVector,
      Vector(("notes", "walls.md", "---\ntitle: Walls\n---\nThe [[zr1990_walls]] say so.\n"))
    )
    assert(console.lines.head.contains("walls.md"), console.lines.head)

  test("a file the server leaves unchanged is not written"):
    val files = Local("Clean text.\n")
    val transport = Transport.scripted(_ => Right(Transport.Answer(200, report("text", Some("Clean text.\n")))))
    assertEquals(run(Vector("lint", "repair", "--file", "notes/walls.md"), files, transport)._1, Exit.Done)
    assertEquals(files.written.toVector, Vector.empty)

  test("a refusal keeps the server's outcome, and a missing file or a stray flag is the caller's mistake"):
    val refused = Transport.scripted(_ =>
      Right(
        Transport.Answer(
          404,
          """{"outcome":"NotFound","problems":[{"group":"article","case":"Missing","text":"no article"}]}"""
        )
      )
    )
    val (missing, said) = run(Vector("lint", "repair", "--article", "zr_none"), Local(""), refused)
    assertEquals(missing, Exit.NotFound)
    assert(said.problems.head.contains("no article"), said.problems.toString)
    assertEquals(run(Vector("lint", "repair", "--file", "elsewhere.md"), Local(""), refused)._1, Exit.NotFound)
    assertEquals(run(Vector("lint", "repair", "--colour"), Local(""), refused)._1, Exit.Usage)
    assertEquals(run(Vector("lint", "repair", "--rule", "x", "--article", "y"), Local(""), refused)._1, Exit.Usage)

  test("frontmatter is split at its closing fence; text without one is all body"):
    assertEquals(
      LintRepair.Note.split("---\na: b\n---\nbody\n"),
      LintRepair.Note(head = "---\na: b\n---\n", body = "body\n")
    )
    assertEquals(LintRepair.Note.split("---\nunclosed\n"), LintRepair.Note(head = "", body = "---\nunclosed\n"))
    assertEquals(LintRepair.Note.split("plain\n---\n"), LintRepair.Note(head = "", body = "plain\n---\n"))
    assertEquals(LintRepair.Note.place("a/b/c.md"), ("a/b", "c.md"))
    assertEquals(LintRepair.Note.place("c.md"), (".", "c.md"))

package com.histmersion

import kernel.boundary.cli.NewtypeCli.spelled

package cli {

  import api.automation.goals.GoalOperations
  import api.kernel.operation.{Command, Surface}
  import api.research.articles.ArticleOperations
  import cli.kernel.{Exit, Invocation, Shell, Transport}
  import util.console.Console

  import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
  import munit.FunSuite
  import sttp.model.Uri

  import java.nio.charset.StandardCharsets.UTF_8
  import java.security.MessageDigest

  import scala.collection.mutable.ArrayBuffer
  import scala.io.{Codec, Source}

  final class CliHelpSnapshotSuite extends FunSuite:
    private def resource(name: String): String =
      val source = Source.fromResource(s"contract/$name")(using Codec.UTF8)
      try source.mkString
      finally source.close()

    private def listing: Command.Listing = Command.Listing(
      ArticleOperations.operations.map(declared => ArticleOperations.command(declared.declared))
    )

    private def subtree: Vector[Command] = listing.commands.filter(_.words.headOption.exists(_.spelled == "article"))

    final private class Recorded extends Console:
      val lines: ArrayBuffer[String] = ArrayBuffer.empty
      val problems: ArrayBuffer[String] = ArrayBuffer.empty
      def line(text: String): Unit = lines += text
      def problem(text: String): Unit = problems += text

    private def run(arguments: Vector[String], answer: Transport.Answer): (Exit, Recorded) =
      val console = Recorded()
      val transport = Transport.scripted(request =>
        Right(if request.url.toString.endsWith("/commands") then Transport.Answer(200, writeToString(listing))
        else answer)
      )
      val exit = Shell(transport, Shell.Reach(server = Some("http://127.0.0.1:1"), key = None), Shell.Rendering.raw)
        .run(arguments)(using console)
      (exit, console)

    test("the immutable master help pins the complete article command family"):
      val original = resource("master-4bbd94b98/cli-help.txt")
      val digest = MessageDigest
        .getInstance("SHA-256")
        .digest(original.getBytes(UTF_8))
        .map(byte => f"${byte & 0xff}%02x")
        .mkString
      assertEquals(digest, "180d76a4de79f4a70b14a43d89aba581691a55191a12538db59a0e87ad023628")
      val master = original.linesIterator
        .filter(_.startsWith("==== histmersion article "))
        .map(_.stripPrefix("==== histmersion article "))
        .toSet
      assertEquals(
        master,
        Set(
          "list",
          "get",
          "put",
          "patch",
          "lint",
          "check",
          "coverage",
          "review",
          "delete",
          "export",
          "import",
          "versions",
          "version",
          "rename"
        )
      )
      val offered = subtree.map(_.words.drop(1).map(_.spelled).mkString(" ")).toSet
      assertEquals(offered, master ++ Set("lint fix", "note placement", "slugs"))

    test("the complete generated article subtree retains every option and file projection"):
      val text = subtree.sortBy(_.words.map(_.spelled).mkString(" ")).map(Shell.usage).mkString("\n\n") + "\n"
      assertNoDiff(text, resource("article-help.txt"))
      val (exit, console) = run(Vector("--help"), Transport.Answer(500, "unrequested"))
      assertEquals(exit, Exit.Done)
      assertEquals(console.lines.toVector, listing.commands.map(Shell.usage))
      assertEquals(console.problems.toVector, Vector.empty)

    test("article list sends the declared goal filter alongside the other list filters"):
      val invocation = Invocation
        .of(listing, Vector("article", "list", "--goal", "zr-focus", "--kind", "concept", "--limit", "1"))
        .fold(problems => fail(problems.toString), identity)
      assertEquals(invocation.command.method, Command.Method.Get)
      assertEquals(invocation.command.permission.spelled, "research.read")
      val url = invocation.url(Uri.unsafeParse("http://127.0.0.1:1"))
      assertEquals(url.params.get("goal"), Some("zr-focus"))
      assertEquals(url.params.get("kind"), Some("concept"))
      assertEquals(url.params.get("limit"), Some("1"))

    test("article JSON output and failure exits use the same shell as the file commands"):
      val body = """{"article":{"slug":"walls"}}"""
      val (success, output) = run(Vector("article", "get", "walls", "--json"), Transport.Answer(200, body))
      assertEquals(success, Exit.Done)
      assertEquals(output.lines.toVector, Vector(body))
      val refused =
        """{"outcome":"NotFound","problems":[{"group":"article","case":"Missing","text":"missing article"}]}"""
      val (failure, errors) = run(Vector("article", "get", "missing", "--json"), Transport.Answer(404, refused))
      assertEquals(failure, Exit.NotFound)
      assertEquals(errors.lines.toVector, Vector(refused))
      assertEquals(errors.problems.toVector, Vector.empty)

    test("the goal family offers master's list, get, update, link, unlink and rename beside show, put and delete"):
      val goals = Command.Listing(
        GoalOperations.operations
          .filter(declared => GoalOperations.operation(declared.declared).surfaces.offered.contains(Surface.Cli))
          .map(declared => GoalOperations.command(declared.declared))
      )
      val master = resource("master-4bbd94b98/cli-help.txt").linesIterator
        .filter(_.startsWith("==== histmersion goals "))
        .map(_.stripPrefix("==== histmersion goals "))
        .toSet
      val offered = goals.commands
        .filter(_.words.headOption.exists(_.spelled == "goals"))
        .map(_.words.drop(1).map(_.spelled).mkString(" "))
        .toSet
      assertEquals(master -- offered, Set("plan", "schedule", "schedules"))
      assertEquals(offered -- master, Set("show", "put", "delete"))
      val console = Recorded()
      val transport = Transport.scripted(request =>
        Right(
          if request.url.toString.endsWith("/commands") then Transport.Answer(200, writeToString(goals))
          else Transport.Answer(200, s"${request.method.toString} ${request.url.toString} ${request.body.toString}")
        )
      )
      val exit = Shell(transport, Shell.Reach(server = Some("http://127.0.0.1:1"), key = None), Shell.Rendering.raw)
        .run(Vector("goals", "update", "zq-goal", "--notes", "progress", "--budget-usd", "2.5", "--from", "-1200"))(
          using console
        )
      assertEquals(exit, Exit.Done, console.problems.mkString("\n"))
      assertEquals(
        console.lines.toVector,
        Vector(
          """Patch http://127.0.0.1:1/api/goals/zq-goal Some({"notes":"progress","budgetUsd":2.5,"periodStart":-1200})"""
        )
      )

    test("the explicit formatting repair selects the write operation beneath article lint"):
      val invocation = Invocation
        .of(listing, Vector("article", "lint", "fix", "walls"))
        .fold(problems => fail(problems.toString), identity)
      assertEquals(invocation.command.method, Command.Method.Post)
      assertEquals(invocation.command.permission.spelled, "research.write")
      assertEquals(
        invocation.url(Uri.unsafeParse("http://127.0.0.1:1")).toString,
        "http://127.0.0.1:1/api/articles/walls/lint/fix"
      )
}

package com.histmersion

import kernel.boundary.cli.NewtypeCli.spelled

package cli {

  import api.automation.agents.{AgentOperations, AgentStateOperations}
  import api.automation.goals.GoalOperations
  import api.automation.managers.ManagerOperations
  import api.automation.models.ModelOperations
  import api.automation.worklists.QueueOperations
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

    test("the queue and agent-state families offer master's done, rm, list, get and set, one operation each"):
      val families = Command.Listing(
        (QueueOperations.operations
          .filter(declared => QueueOperations.operation(declared.declared).surfaces.offered.contains(Surface.Cli))
          .map(declared => QueueOperations.command(declared.declared))) ++
          AgentStateOperations.operations
            .filter(declared =>
              AgentStateOperations.operation(declared.declared).surfaces.offered.contains(Surface.Cli)
            )
            .map(declared => AgentStateOperations.command(declared.declared))
      )
      def family(word: String): Set[String] = families.commands
        .filter(_.words.headOption.exists(_.spelled == word))
        .map(_.words.drop(1).map(_.spelled).mkString(" "))
        .toSet
      def master(word: String): Set[String] = resource("master-4bbd94b98/cli-help.txt").linesIterator
        .filter(_.startsWith(s"==== histmersion $word "))
        .map(_.stripPrefix(s"==== histmersion $word "))
        .toSet
      assertEquals(family("agent-state") -- master("agent-state"), Set("delete"))
      assertEquals(master("agent-state") -- family("agent-state"), Set.empty[String])
      assertEquals(family("queue") -- master("queue"), Set("list", "add"))
      assertEquals(
        master("queue") -- family("queue"),
        Set(
          "acquire",
          "acquire add",
          "acquire recheck",
          "acquire why",
          "tasks",
          "tasks add",
          "log",
          "log add",
          "edit",
          "patch",
          "export",
          "import"
        )
      )
      val console = Recorded()
      val transport = Transport.scripted(request =>
        Right(
          if request.url.toString.endsWith("/commands") then Transport.Answer(200, writeToString(families))
          else Transport.Answer(200, s"${request.method.toString} ${request.url.toString} ${request.body.toString}")
        )
      )
      val shell = Shell(transport, Shell.Reach(server = Some("http://127.0.0.1:1"), key = None), Shell.Rendering.raw)
      def sent(arguments: Vector[String]): Vector[String] =
        val before = console.lines.size
        val exit = shell.run(arguments)(using console)
        assertEquals(exit, Exit.Done, console.problems.mkString("\n"))
        console.lines.toVector.drop(before)
      assertEquals(
        sent(Vector("queue", "done", "1", "--status", "done")),
        Vector("""Patch http://127.0.0.1:1/api/queue/items/1 Some({"status":"done"})""")
      )
      assertEquals(
        sent(Vector("queue", "add", "tasks", "--text", "Measure", "--topic", "walls")),
        Vector("""Post http://127.0.0.1:1/api/queue/tasks Some({"text":"Measure","topic":"walls"})""")
      )
      assertEquals(
        sent(Vector("agent-state", "set", "zq", "--value", """{"n":1}""")),
        Vector("""Put http://127.0.0.1:1/api/agent-state/zq Some({"value":"{\"n\":1}"})""")
      )

    test("the manager family offers master's manager, enqueue and goal schedule commands, an item's change as one"):
      val managers = Command.Listing(
        ManagerOperations.operations
          .filter(declared => ManagerOperations.operation(declared.declared).surfaces.offered.contains(Surface.Cli))
          .map(declared => ManagerOperations.command(declared.declared))
      )
      def offered(prefix: Vector[String]): Set[String] = managers.commands
        .map(_.words.map(_.spelled))
        .filter(_.startsWith(prefix))
        .map(_.drop(prefix.size).mkString(" "))
        .toSet
      def master(prefix: String): Set[String] = resource("master-4bbd94b98/cli-help.txt").linesIterator
        .filter(_.startsWith(s"==== histmersion $prefix "))
        .map(_.stripPrefix(s"==== histmersion $prefix "))
        .toSet
      assertEquals(
        master("agent manager") -- offered(Vector("agent", "manager")),
        Set("hold", "release", "skip", "reopen", "priority", "cron")
      )
      assertEquals(
        offered(Vector("agent", "manager")) -- master("agent manager"),
        Set("delete", "item", "hints", "unhint")
      )
      assertEquals(
        offered(Vector("agent")) -- offered(Vector("agent", "manager")).map("manager " + _),
        Set("managers", "enqueue")
      )
      assertEquals(master("goals") intersect offered(Vector("goals")), Set("schedule", "schedules"))
      val console = Recorded()
      val transport = Transport.scripted(request =>
        Right(
          if request.url.toString.endsWith("/commands") then Transport.Answer(200, writeToString(managers))
          else Transport.Answer(200, s"${request.method.toString} ${request.url.toString} ${request.body.toString}")
        )
      )
      val shell = Shell(transport, Shell.Reach(server = Some("http://127.0.0.1:1"), key = None), Shell.Rendering.raw)
      def sent(arguments: Vector[String]): Vector[String] =
        val before = console.lines.size
        val exit = shell.run(arguments)(using console)
        assertEquals(exit, Exit.Done, console.problems.mkString("\n"))
        console.lines.toVector.drop(before)
      assertEquals(
        sent(Vector("agent", "manager", "item", "review", "7", "--action", "hold", "--until", "2027-01-01")),
        Vector(
          """Patch http://127.0.0.1:1/api/agents/managers/review/items/7 Some({"action":"hold","until":"2027-01-01"})"""
        )
      )
      assertEquals(
        sent(Vector("goals", "schedule", "rome", "currency", "--cron", "@weekly")),
        Vector("""Put http://127.0.0.1:1/api/goals/rome/schedules/currency Some({"cron":"@weekly"})""")
      )

    test("agent generate takes master's repeatable --runtime and --out and posts them as the request's fields"):
      val generate =
        Command.Listing(AgentOperations.operations.map(declared => AgentOperations.command(declared.declared)))
      assertEquals(generate.commands.map(_.words.map(_.spelled).mkString(" ")), Vector("agent generate"))
      val masterUsage = resource("master-4bbd94b98/cli-help.txt").linesIterator
        .dropWhile(_ != "==== histmersion agent generate")
        .drop(1)
        .next()
      assertEquals(
        masterUsage,
        "Usage: histmersion agent generate [--runtime <string>]... [--out <string>] [--json]"
      )
      val usage = Shell.usage(generate.commands.head)
      assert(usage.contains("--runtime"), usage)
      assert(usage.contains("--out"), usage)
      val console = Recorded()
      val transport = Transport.scripted(request =>
        Right(
          if request.url.toString.endsWith("/commands") then Transport.Answer(200, writeToString(generate))
          else Transport.Answer(200, s"${request.method.toString} ${request.url.toString} ${request.body.toString}")
        )
      )
      val shell = Shell(transport, Shell.Reach(server = Some("http://127.0.0.1:1"), key = None), Shell.Rendering.raw)
      val exit = shell.run(
        Vector("agent", "generate", "--runtime", "codex", "--runtime", "opencode", "--out", "/srv/agents")
      )(using console)
      assertEquals(exit, Exit.Done, console.problems.mkString("\n"))
      assertEquals(
        console.lines.toVector,
        Vector(
          """Post http://127.0.0.1:1/api/agents/generate Some({"runtimes":["codex","opencode"],"out":"/srv/agents"})"""
        )
      )

    test("the agent models, allowance and quota family: one operation per command, set posts the chain as models"):
      val family =
        Command.Listing(ModelOperations.operations.map(declared => ModelOperations.command(declared.declared)))
      assertEquals(
        family.commands.map(_.words.map(_.spelled).mkString(" ")),
        Vector(
          "agent models",
          "agent models set",
          "agent models reset",
          "agent allowance",
          "agent allowance reset",
          "agent quota",
          "agent quota set",
          "agent quota fallthrough",
          "agent quota refresh",
          "agent doctor",
          "agent probe",
          "agent providers",
          "agent providers switch"
        )
      )
      val console = Recorded()
      val transport = Transport.scripted(request =>
        Right(
          if request.url.toString.endsWith("/commands") then Transport.Answer(200, writeToString(family))
          else Transport.Answer(200, s"${request.method.toString} ${request.url.toString} ${request.body.toString}")
        )
      )
      val shell = Shell(transport, Shell.Reach(server = Some("http://127.0.0.1:1"), key = None), Shell.Rendering.raw)
      val exit = shell.run(
        Vector("agent", "models", "set", "extractor", "--model", "claude-code:sonnet", "--model", "local:qwen")
      )(using console)
      assertEquals(exit, Exit.Done, console.problems.mkString("\n"))
      assertEquals(
        console.lines.toVector,
        Vector(
          """Put http://127.0.0.1:1/api/agents/models/extractor Some({"models":["claude-code:sonnet","local:qwen"]})"""
        )
      )
      assertEquals(
        family.commands.map(command => Shell.usage(command).linesIterator.next()),
        Vector(
          "agent models",
          "agent models set <role> [--model <value>] [--json] [--body <json>]",
          "agent models reset <role>",
          "agent allowance [--target <value>] [--limit <value>] [--reserve <value>] [--json] [--body <json>]",
          "agent allowance reset --target <value>",
          "agent quota",
          "agent quota set <pool> [--body <json>]",
          "agent quota fallthrough <role> [--body <json>]",
          "agent quota refresh [--body <json>]",
          "agent doctor [--offline <value>]",
          "agent probe [--citekey <value>] [--model <value>] [--json] [--body <json>]",
          "agent providers",
          "agent providers switch <provider> [--on <value>] [--json] [--body <json>]"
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

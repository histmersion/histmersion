package com.histmersion
package cli.kernel

import api.kernel.creator.Creation
import util.console.Console

import munit.FunSuite

import scala.collection.mutable.ArrayBuffer

final class ShellSuite extends FunSuite:
  final private class Recorded extends Console:
    val lines: ArrayBuffer[String] = ArrayBuffer.empty
    val problems: ArrayBuffer[String] = ArrayBuffer.empty
    def line(text: String): Unit = lines += text
    def problem(text: String): Unit = problems += text

  private def listing: String =
    """{"commands":[{"words":["version"],"summary":"the server's name and version",""" +
      """"permission":"instance.read","method":"GET",""" +
      """"path":[{"role":"fixed","text":"api"},{"role":"fixed","text":"version"}],"parameters":[],""" +
      """"body":"none"}]}"""

  private def server(version: Transport.Answer): Transport = Transport.scripted { request =>
    request.url.toString match
      case "http://127.0.0.1:1/api/commands" => Right(Transport.Answer(200, listing))
      case "http://127.0.0.1:1/api/version"  => Right(version)
      case other                             => Right(Transport.Answer(404, s"no $other"))
  }

  private def ran(
      transport: Transport,
      arguments: Vector[String],
      reach: Shell.Reach
  ): (Exit, Vector[String], Vector[String]) =
    val recorded = Recorded()
    val exit =
      Shell(transport, reach, Shell.Rendering.raw, following = Shell.Following.none).run(arguments)(using recorded)
    (exit, recorded.lines.toVector, recorded.problems.toVector)

  final private class Polling extends Shell.Following:
    val asked: ArrayBuffer[(String, Shell.Asked)] = ArrayBuffer.empty
    def followed(invocation: Invocation, body: String, asking: Shell.Asking, json: Shell.Asked)(using
        console: Console
    ): Option[Exit] =
      asked += (body -> json)
      asking.get(Vector("api", "jobs", "j1")) match
        case Right(answer) =>
          console.line(answer.body)
          Some(Exit.Unknown)
        case Left(_) => Some(Exit.Unreachable)

  private def following(arguments: Vector[String]): (Exit, Vector[String], Vector[(String, Shell.Asked)]) =
    val polling = Polling()
    val recorded = Recorded()
    val transport = Transport.scripted { request =>
      request.url.toString match
        case "http://127.0.0.1:1/api/commands" => Right(Transport.Answer(200, listing))
        case "http://127.0.0.1:1/api/version"  => Right(Transport.Answer(200, """{"id":"j1"}"""))
        case "http://127.0.0.1:1/api/jobs/j1"  => Right(Transport.Answer(200, """{"id":"j1","status":"running"}"""))
        case other                             => Right(Transport.Answer(404, s"no $other"))
    }
    val exit = Shell(transport, nowhere, Shell.Rendering.raw, following = polling).run(arguments)(using recorded)
    (exit, recorded.lines.toVector, polling.asked.toVector)

  test("a command's answer goes to the following, which asks the same server and decides the exit"):
    assertEquals(
      following(Vector("--server", "http://127.0.0.1:1", "--json", "version")),
      (Exit.Unknown, Vector("""{"id":"j1","status":"running"}"""), Vector("""{"id":"j1"}""" -> Shell.Asked.Yes))
    )

  test("--no-wait, wherever it is written, prints the answer and follows nothing"):
    assertEquals(
      following(Vector("--server", "http://127.0.0.1:1", "version", "--no-wait")),
      (Exit.Done, Vector("""{"id":"j1"}"""), Vector.empty)
    )
    assertEquals(Shell.Options.of(Vector("--no-wait", "version")).noWait, Shell.Asked.Yes)
    assertEquals(Shell.Options.of(Vector("version")).noWait, Shell.Asked.No)

  test("the command line is the person by default; --by-* flags name an automated caller over the settings"):
    val plain = Shell.Options.of(Vector("version"))
    assertEquals(plain.agent.requested, Creation.Requested(createdBy = None, via = Some(Creation.Via.Cli)))
    val configured = Shell.Agent(
      Vector(
        Shell.Agent.Part.Plugin -> "configured",
        Shell.Agent.Part.Workflow -> "sweep",
        Shell.Agent.Part.Provider -> " "
      )
    )
    val flagged = Shell.Options.of(
      Vector("--by-plugin", "fixture", "--json", "--by-agent", "reader", "--by-provider", "local", "version")
    )
    assertEquals(flagged.rest, Vector("version"))
    assertEquals(flagged.json, Shell.Asked.Yes)
    assertEquals(
      flagged.agent.orElse(configured).requested,
      Creation.Requested(
        createdBy = Some(
          Creation.By(
            plugin = Some(Creation.Plugin("fixture")),
            workflow = Some(Creation.Workflow("sweep")),
            agentDefinition = Some(Creation.Definition("reader")),
            provider = Some(Creation.Provider("local")),
            model = None
          )
        ),
        via = Some(Creation.Via.Cli)
      )
    )
    assertEquals(
      Shell.Agent(Vector(Shell.Agent.Part.Model -> "")).requested,
      Creation.Requested(createdBy = None, via = Some(Creation.Via.Cli))
    )

  private def nowhere: Shell.Reach = Shell.Reach(server = None, key = None)

  private def answering: Transport = server(Transport.Answer(200, """{"name":"Histmersion","version":"next"}"""))

  test("a command the server lists is sent and its answer printed"):
    assertEquals(
      ran(answering, Vector("--server", "http://127.0.0.1:1", "version"), nowhere),
      (Exit.Done, Vector("""{"name":"Histmersion","version":"next"}"""), Vector.empty)
    )

  test("the server is named by the settings when no option names it"):
    val (exit, _, _) = ran(answering, Vector("version"), Shell.Reach(server = Some("http://127.0.0.1:1"), key = None))
    assertEquals(exit, Exit.Done)

  test("the settings' key goes with every request"):
    val keys = ArrayBuffer.empty[Option[String]]
    val keyed = Transport.scripted { request =>
      keys += request.key
      request.url.toString match
        case "http://127.0.0.1:1/api/commands" => Right(Transport.Answer(200, listing))
        case _                                 => Right(Transport.Answer(200, "{}"))
    }
    val (exit, _, _) = ran(keyed, Vector("version"), Shell.Reach(server = Some("http://127.0.0.1:1"), key = Some("k")))
    assertEquals((exit, keys.toVector), (Exit.Done, Vector(Some("k"), Some("k"))))

  test("without a command the listed commands are shown"):
    val (exit, lines, _) = ran(answering, Vector("--server", "http://127.0.0.1:1"), nowhere)
    assertEquals((exit, lines), (Exit.Done, Vector("version\n    the server's name and version")))

  test("a refusal exits with its outcome's code and says its problems"):
    val refused = server(
      Transport.Answer(
        403,
        """{"outcome":"Refused","problems":[{"group":"grant","case":"NotPermitted","text":"not permitted"}]}"""
      )
    )
    assertEquals(
      ran(refused, Vector("--server", "http://127.0.0.1:1", "version"), nowhere),
      (Exit.Refused, Vector.empty, Vector("not permitted"))
    )

  test("a problem that points at fields of the request says where they are"):
    val stray = server(
      Transport.Answer(
        400,
        """{"outcome":"Usage","problems":[{"group":"request","case":"Misplaced","text":"'status' belongs under 'metadata'",""" +
          """"at":["/status"]},{"group":"request","case":"Undeclared","text":"unknown key 'nope'","at":["/tags/1/nope"]}]}"""
      )
    )
    assertEquals(
      ran(stray, Vector("--server", "http://127.0.0.1:1", "version"), nowhere),
      (
        Exit.Usage,
        Vector.empty,
        Vector("'status' belongs under 'metadata' (at /status)", "unknown key 'nope' (at /tags/1/nope)")
      )
    )

  test("an unknown command and a missing server are usage mistakes"):
    assertEquals(ran(answering, Vector("--server", "http://127.0.0.1:1", "nothing"), nowhere)._1, Exit.Usage)
    assertEquals(ran(answering, Vector("version"), nowhere)._1, Exit.Usage)

  test("an unreachable server exits 3"):
    val down = Transport.scripted(request => Left(Transport.Unreachable(request.url, "refused")))
    assertEquals(ran(down, Vector("--server", "http://127.0.0.1:1", "version"), nowhere)._1, Exit.Unreachable)

  private def textListing: String =
    """{"commands":[{"words":["periods","import"],"summary":"import a dataset","permission":"catalogue.write","method":"POST","path":[{"role":"fixed","text":"api"},{"role":"fixed","text":"periods"},{"role":"fixed","text":"import"}],"parameters":[],"body":"text"}]}"""

  test("a text body is sent with the text content type"):
    val requests = ArrayBuffer.empty[Transport.Request]
    val transport = Transport.scripted { request =>
      requests += request
      request.url.toString match
        case "http://127.0.0.1:1/api/commands"       => Right(Transport.Answer(200, textListing))
        case "http://127.0.0.1:1/api/periods/import" => Right(Transport.Answer(200, "{}"))
        case other                                   => Right(Transport.Answer(404, s"no $other"))
    }
    val (exit, _, problems) =
      ran(transport, Vector("--server", "http://127.0.0.1:1", "periods", "import", "--body", "{}"), nowhere)
    assertEquals(exit, Exit.Done, problems.toString)
    assertEquals(requests.last.body, Some("{}"))
    assertEquals(requests.last.contentType, Some("text/plain"))

  test("a json body is sent with the json content type"):
    val requests = ArrayBuffer.empty[Transport.Request]
    val transport = Transport.scripted { request =>
      requests += request
      request.url.toString match
        case "http://127.0.0.1:1/api/commands" => Right(Transport.Answer(200, listing))
        case _                                 => Right(Transport.Answer(200, "{}"))
    }
    val (exit, _, _) = ran(transport, Vector("--server", "http://127.0.0.1:1", "version"), nowhere)
    assertEquals(exit, Exit.Done)
    assertEquals(requests.last.contentType, None)

  test("the self-check says hello without a server"):
    val (exit, lines, _) = ran(answering, Vector("--self-check"), nowhere)
    assertEquals(exit, Exit.Done)
    assert(lines.exists(_.startsWith("hello from the capture-checked native CLI")), lines.toString)

package com.histmersion
package cli.kernel

import api.kernel.operation.{Command, Operation, Permission, Projection}
import util.console.Console

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import munit.FunSuite

import scala.collection.mutable.ArrayBuffer

final class JobProjectionSuite extends FunSuite:
  private inline def name(inline text: String): Command.Parameter.Name = Command.Parameter.Name(text)
  private inline def words(inline text: String): Vector[Command.Word] =
    Vector(Command.Word("pictures"), Command.Word(text))
  private inline def command(
      inline action: String,
      projection: Option[Projection] = None,
      permission: Permission.Name = Permission.Name("media.write")
  ): Command = Command(
    words(action),
    Operation.Summary("import pictures"),
    permission,
    Command.Method.Post,
    Vector(Command.Segment.Text("api"), Command.Segment.Text("pictures"), Command.Segment.Text(action)).map(text =>
      Command.Segment(Command.Segment.Role.Fixed, text)
    ),
    Vector.empty,
    Command.Body.Json,
    projection
  )
  private def preview: Command = previewFor(Vector.empty)
  private def previewFor(single: Vector[Command.Parameter.Name]): Command = command(
    "import",
    Some(
      Projection(
        argument = Some(name("provider")),
        switches = Vector(name("apply"), name("follow"), name("refresh")),
        fields = Vector(
          Projection.Field(name("limit"), Vector(name("limit")), Projection.Encoding.Json),
          Projection.Field(name("refresh"), Vector(name("refresh")), Projection.Encoding.Json)
        ),
        confirmation = None,
        job = None,
        action = Some(Projection.Action(name("apply"), name("dryRun"), words("job"), name("follow"), single = single))
      )
    )
  )
  private def listing: Command.Listing = Command.Listing(Vector(preview, command("job")))

  final private class Recorded extends Console:
    val lines: ArrayBuffer[String] = ArrayBuffer.empty
    val problems: ArrayBuffer[String] = ArrayBuffer.empty
    def line(text: String): Unit = lines += text
    def problem(text: String): Unit = problems += text

  final private class Rig(commands: Command.Listing):
    val requests: ArrayBuffer[Transport.Request] = ArrayBuffer.empty
    val followed: ArrayBuffer[Invocation] = ArrayBuffer.empty
    val console = Recorded()
    private val transport = Transport.scripted { request =>
      requests += request
      if request.url.pathSegments.segments.lastOption.exists(_.v == "commands") then
        Right(Transport.Answer(200, writeToString(commands)))
      else Right(Transport.Answer(202, "{}"))
    }
    private val following = new Shell.Following:
      def followed(invocation: Invocation, body: String, asking: Shell.Asking, json: Shell.Asked)(using
          Console
      ): Option[Exit] =
        Rig.this.followed += invocation
        Some(Exit.Unknown)
    def run(options: String*): Exit = Shell(
      transport,
      Shell.Reach(Some("http://127.0.0.1:1"), Some("fixture-key")),
      Shell.Rendering.raw,
      following = following
    ).run(Vector("pictures", "import", "fixture") ++ options)(using console)

  private def body(rig: Rig): Json =
    Fields.decoded(rig.requests.last.body.getOrElse(fail("no body"))).fold(fail(_), identity)

  test("declared boolean switches accept a negative spelling without inventing undeclared options"):
    val rig = Rig(listing)
    assertEquals(rig.run("--no-refresh"), Exit.Done)
    assertEquals(body(rig).asObject.flatMap(_("refresh")), Some(Json.fromBoolean(false)))
    assert(Invocation.of(listing, Vector("pictures", "import", "fixture", "--no-unknown")).isLeft)

  test("a positional provider previews synchronously and never follows"):
    val rig = Rig(listing)
    assertEquals(rig.run("--limit", "5", "--refresh", "--json"), Exit.Done)
    assertEquals(rig.requests.last.url.toString, "http://127.0.0.1:1/api/pictures/import")
    assertEquals(
      body(rig).asObject.map(_.fields.toMap),
      Some(
        Map(
          "provider" -> Json.fromString("fixture"),
          "dryRun" -> Json.fromBoolean(true),
          "limit" -> Json.fromInt(5),
          "refresh" -> Json.fromBoolean(true)
        )
      )
    )
    assertEquals(rig.followed.toVector, Vector.empty)
    assert(rig.requests.forall(_.key.contains("fixture-key")))

  test("apply selects the listed job endpoint and acknowledges without following"):
    val rig = Rig(listing)
    assertEquals(rig.run("--apply"), Exit.Done)
    assertEquals(rig.requests.last.url.toString, "http://127.0.0.1:1/api/pictures/job")
    assertEquals(Fields.at(body(rig), Vector("dryRun")), Some(Json.fromBoolean(false)))
    assertEquals(rig.followed.toVector, Vector.empty)

  test("apply and follow delegate to the shared following while no-wait overrides it"):
    val rig = Rig(listing)
    assertEquals(rig.run("--apply", "--follow"), Exit.Unknown)
    assertEquals(rig.followed.map(_.following).toVector, Vector(Invocation.Following.Requested))
    val immediate = Rig(listing)
    assertEquals(immediate.run("--apply", "--follow", "--no-wait"), Exit.Done)
    assertEquals(immediate.followed.toVector, Vector.empty)

  test("a follow without apply and a body conflicting with preview are refused before a mutation"):
    Vector(
      Vector("--follow"),
      Vector("--apply=false", "--body", "{\"dryRun\":false}"),
      Vector("--apply", "--body", "{\"dryRun\":true}")
    )
      .foreach { options =>
        val rig = Rig(listing)
        assertEquals(rig.run(options*), Exit.Usage)
        assertEquals(rig.requests.size, 1)
        assert(rig.console.problems.nonEmpty)
      }

  test("missing and differently authorized job commands are refused before a mutation"):
    val absent = Rig(Command.Listing(Vector(preview)))
    assertEquals(absent.run("--apply"), Exit.Usage)
    assertEquals(absent.requests.size, 1)
    val different = Rig(Command.Listing(Vector(preview, command("job", permission = Permission.Name("admin.write")))))
    assertEquals(different.run("--apply"), Exit.Usage)
    assertEquals(different.requests.size, 1)

  test("disabled apply and follow switches remain a synchronous preview"):
    val rig = Rig(listing)
    assertEquals(rig.run("--apply=false", "--follow=false"), Exit.Done)
    assertEquals(Fields.at(body(rig), Vector("dryRun")), Some(Json.fromBoolean(true)))
    assertEquals(rig.followed.toVector, Vector.empty)

  test("a declared single target applies synchronously unless following is explicitly requested"):
    val single = previewFor(Vector(name("place"), name("event")))
    val commands = Command.Listing(Vector(single, command("job")))
    Vector("place", "event").foreach { field =>
      val rig = Rig(commands)
      assertEquals(rig.run("--apply", "--body", s"""{"$field":"target"}"""), Exit.Done)
      assertEquals(rig.requests.last.url.toString, "http://127.0.0.1:1/api/pictures/import")
      assertEquals(Fields.at(body(rig), Vector("dryRun")), Some(Json.fromBoolean(false)))
      assertEquals(rig.followed.toVector, Vector.empty)
      val followed = Rig(commands)
      assertEquals(followed.run("--apply", "--follow", "--body", s"""{"$field":"target"}"""), Exit.Unknown)
      assertEquals(followed.requests.last.url.toString, "http://127.0.0.1:1/api/pictures/job")
    }
    Vector("null", "\"  \"", "false").foreach { target =>
      val rig = Rig(commands)
      assertEquals(rig.run("--apply", "--body", s"""{"place":$target}"""), Exit.Done)
      assertEquals(rig.requests.last.url.toString, "http://127.0.0.1:1/api/pictures/job")
    }

  test("single target applies do not require a job descriptor or its permission"):
    val single = previewFor(Vector(name("place")))
    val rig = Rig(Command.Listing(Vector(single)))
    assertEquals(rig.run("--apply", "--body", """{"place":"target"}"""), Exit.Done)
    assertEquals(rig.requests.last.url.toString, "http://127.0.0.1:1/api/pictures/import")

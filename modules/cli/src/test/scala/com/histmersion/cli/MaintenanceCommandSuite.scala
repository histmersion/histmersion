package com.histmersion
package cli

import api.data.maintenance.MaintenanceOperations
import api.jobs.JobsOperations
import api.kernel.operation.{Catalogue, Command}
import cli.kernel.{Exit, Fields, Shell, Transport}
import util.console.Console

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import munit.FunSuite

import scala.collection.mutable.ArrayBuffer

final class MaintenanceCommandSuite extends FunSuite:
  private def reach: Shell.Reach = Shell.Reach(server = Some("http://127.0.0.1:1"), key = None)
  private def listing: String = writeToString(Command.Listing(MaintenanceOperations.operations.map {
    case Catalogue.Declared(declared) => MaintenanceOperations.command(declared)
  } :+ JobsOperations.command(JobsOperations.Show)))

  final private class Recorded(accepted: Boolean) extends Console:
    val prompts: ArrayBuffer[String] = ArrayBuffer.empty
    def line(text: String): Unit =
      val _ = text
    def problem(text: String): Unit =
      val _ = text
    override def confirm(prompt: String): Boolean =
      prompts += prompt
      accepted

  private def transport(requests: ArrayBuffer[Transport.Request]): Transport = new Transport:
    def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
      requests += request
      val body = request.url.path.lastOption match
        case Some("commands") => listing
        case Some("vacuum")   => "{\"id\":\"job-1\",\"status\":\"queued\"}"
        case Some("job-1")    => "{\"id\":\"job-1\",\"status\":\"done\"}"
        case _                => "{}"
      Right(Transport.Answer(200, body))

  test("restore sends no mutation before confirmation and --yes bypasses the prompt"):
    Vector(false, true).foreach { yes =>
      val requests = ArrayBuffer.empty[Transport.Request]
      given recorded: Recorded = Recorded(accepted = false)
      val arguments = Vector("restore", "fixture.dump", "--force") ++ (if yes then Vector("--yes") else Vector.empty)
      val exit = Shell(transport(requests), reach, Shell.Rendering.raw).run(arguments)
      assertEquals(exit, if yes then Exit.Done else Exit.Usage)
      assertEquals(requests.size, if yes then 2 else 1)
      assertEquals(recorded.prompts.size, if yes then 0 else 1)
      if yes then
        assertEquals(requests.last.url.path.mkString("/"), "api/restore")
        assertEquals(requests.last.url.toString, "http://127.0.0.1:1/api/restore")
        val body = requests.last.body.flatMap(text => Fields.decoded(text).toOption).getOrElse(fail("no body"))
        assertEquals(body.asObject.flatMap(_("file")).flatMap(_.asString), Some("fixture.dump"))
        assertEquals(body.asObject.flatMap(_("force")), Some(Json.fromBoolean(true)))
    }

  test("an interactive confirmation sends exactly one restore"):
    val requests = ArrayBuffer.empty[Transport.Request]
    given recorded: Recorded = Recorded(accepted = true)
    assertEquals(
      Shell(transport(requests), reach, Shell.Rendering.raw)
        .run(Vector("restore", "fixture.dump")),
      Exit.Done
    )
    assertEquals(requests.count(_.method == Command.Method.Post), 1)
    assertEquals(recorded.prompts.size, 1)

  test("vacuum encodes repeated tables and waits for the same job"):
    val requests = ArrayBuffer.empty[Transport.Request]
    given Recorded = Recorded(accepted = false)
    assertEquals(
      Shell(transport(requests), reach, Shell.Rendering.raw)
        .run(Vector("maintenance", "vacuum", "--table", "sources", "--table", "findings", "--analyze")),
      Exit.Done
    )
    assertEquals(requests.size, 3)
    val created = requests.find(_.method == Command.Method.Post).getOrElse(fail("no vacuum submission"))
    assertEquals(created.url.toString, "http://127.0.0.1:1/api/maintenance/vacuum")
    assertEquals(created.body, Some("{\"analyze\":true,\"tables\":[\"sources\",\"findings\"]}"))
    assertEquals(requests.last.url.toString, "http://127.0.0.1:1/api/jobs/job-1")

  test("no-wait returns the submitted vacuum without forwarding its local option"):
    val requests = ArrayBuffer.empty[Transport.Request]
    given Recorded = Recorded(accepted = false)
    assertEquals(
      Shell(transport(requests), reach, Shell.Rendering.raw)
        .run(Vector("maintenance", "vacuum", "--table", "sources", "--no-wait")),
      Exit.Done
    )
    assertEquals(requests.size, 2)
    assertEquals(requests.last.url.toString, "http://127.0.0.1:1/api/maintenance/vacuum")

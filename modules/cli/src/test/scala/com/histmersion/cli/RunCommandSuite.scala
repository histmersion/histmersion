package com.histmersion
package cli

import api.automation.agents.{RunInfo, RunOperations}
import api.kernel.operation.{Command, Surface}
import cli.kernel.{Exit, Shell, Transport}
import util.console.Console

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

import scala.collection.mutable.ArrayBuffer

final class RunCommandSuite extends FunSuite:
  private def listing: String = writeToString(
    Command.Listing(
      RunOperations.operations
        .filter(entry => RunOperations.operation(entry.declared).surfaces.offered.contains(Surface.Cli))
        .map(entry => RunOperations.command(entry.declared))
    )
  )
  private def id: String = "019b3f00-0000-7000-8000-000000000001"
  private def run(state: String): String =
    s"""{"id":"$id","pipeline":"scripted","target":"book","status":"$state","params":"{}","dryRun":true,"context":{},"observed":{"warnings":[]},"usage":{"input":0,"output":0,"cacheRead":0,"cacheWrite":0},"costUsd":0,"creator":{"kind":"unattributed","surface":"cli"},"createdAt":"2026-12-22T10:00:00Z","updatedAt":"2026-12-22T10:00:00Z"}"""

  final private class Rig(finished: String):
    val requests: ArrayBuffer[Transport.Request] = ArrayBuffer.empty
    val lines: ArrayBuffer[String] = ArrayBuffer.empty
    val problems: ArrayBuffer[String] = ArrayBuffer.empty
    private val pauses = AtomicInteger()
    private val console = new Console:
      def line(text: String): Unit = lines += text
      def problem(text: String): Unit = problems += text
    private val transport = new Transport:
      override def expired(started: Instant): Boolean = pauses.get() >= 2
      override def pause(failures: Int): Unit =
        val _ = pauses.incrementAndGet()
      def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
        requests += request
        val path = request.url.path.mkString("/")
        Right(
          Transport.Answer(
            200,
            if path == "api/commands" then listing
            else if path == "api/agents/runs" && request.method == Command.Method.Get then
              s"""{"runs":[${run("queued")}],"page":{"total":1,"next":null,"states":[],"facets":[]}}"""
            else if path.endsWith("/status") then run(finished)
            else if path.endsWith("/resume") then run("queued")
            else if path.endsWith("/pause") then run("paused")
            else if path.endsWith("/cancel") then run("cancelled")
            else run("queued")
          )
        )
    def invoke(arguments: String*): Exit = Shell(
      transport,
      Shell.Reach(server = Some("http://127.0.0.1:1"), key = Some("fixture")),
      CatalogueRendering.every
    ).run(arguments.toVector)(using console)

  test("run projects typed budgets, a JSON document and dry-run mode into the shared admission"):
    val rig = Rig("done")
    assertEquals(
      rig.invoke(
        "agent",
        "run",
        "scripted",
        "--target",
        "book",
        "--params",
        "{\"a\":1}",
        "--budget-usd",
        "2.5",
        "--budget-tokens",
        "7000",
        "--dry-run",
        "--no-wait",
        "--json"
      ),
      Exit.Done,
      rig.problems.toString
    )
    val asked = readFromString[RunInfo.Start](rig.requests.last.body.getOrElse(fail("no body")))
    assertEquals(asked.pipeline, RunInfo.Pipeline("scripted"))
    assertEquals(asked.target, RunInfo.Target("book"))
    assertEquals(asked.params, Some(RunInfo.Document("{\"a\":1}")))
    assertEquals(asked.budgetTokens, Some(RunInfo.BudgetTokens(7000L)))
    assertEquals(asked.dryRun, Some(RunInfo.Dry(literal = true)))
    assertEquals(rig.requests.size, 2)
    assertEquals(rig.lines.toVector, Vector(run("queued")))

  test("run follows through the bounded shared status operation and renders Markdown"):
    val rig = Rig("done")
    assertEquals(rig.invoke("agent", "run", "scripted", "--target", "book"), Exit.Done, rig.problems.toString)
    assertEquals(rig.requests.size, 3)
    assertEquals(rig.requests.last.url.path.mkString("/"), s"api/agents/runs/$id/status")
    assert(rig.lines.exists(_.contains("**done**")), rig.lines.toString)
    assert(rig.requests.forall(_.key.contains("fixture")))

  test("following a queued run stops at the transport deadline"):
    val rig = Rig("queued")
    assertEquals(rig.invoke("agent", "run", "scripted", "--target", "book"), Exit.Unknown, rig.problems.toString)
    assertEquals(rig.requests.size, 4)
    assert(rig.problems.exists(_.contains("still working")))

  test("resume projects numeric overrides beside the captured run id"):
    val rig = Rig("done")
    assertEquals(rig.invoke("agent", "resume", id, "--budget-tokens", "8000"), Exit.Done, rig.problems.toString)
    val asked = readFromString[RunInfo.Resume](rig.requests.last.body.getOrElse(fail("no body")))
    assertEquals(asked.budgetTokens, Some(RunInfo.BudgetTokens(8000L)))
    assertEquals(rig.requests.last.url.path.mkString("/"), s"api/agents/runs/$id/resume")

  test("runs accepts repeated filters and renders the shared bounded page with counts"):
    val rig = Rig("done")
    assertEquals(
      rig.invoke(
        "agent",
        "runs",
        "--status",
        "queued",
        "--status",
        "done",
        "--pipeline",
        "scripted",
        "--since",
        "7d",
        "--limit",
        "3"
      ),
      Exit.Done,
      rig.problems.toString
    )
    val url = rig.requests.last.url.toString
    assert(url.contains("status=queued"), url)
    assert(url.contains("status=done"), url)
    assert(url.contains("since=7d"), url)
    assert(rig.lines.exists(_.contains("1 of 1 run(s)")), rig.lines.toString)
    val bare = Rig("done")
    assertEquals(bare.invoke("agent", "runs"), Exit.Done, bare.problems.toString)

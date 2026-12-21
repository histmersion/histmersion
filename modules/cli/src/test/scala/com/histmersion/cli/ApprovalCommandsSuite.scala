package com.histmersion
package cli

import api.automation.approvals.ApprovalOperations
import api.kernel.operation.Command
import cli.kernel.{Exit, Shell, Transport}
import util.console.Console

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.FunSuite

import scala.collection.mutable.ArrayBuffer

final class ApprovalCommandsSuite extends FunSuite:
  private def sent(arguments: Vector[String]): Vector[String] =
    val listing =
      Command.Listing(ApprovalOperations.operations.map(declared => ApprovalOperations.command(declared.declared)))
    val output = ArrayBuffer.empty[String]
    val errors = ArrayBuffer.empty[String]
    val console = new Console:
      def line(text: String): Unit = output += text
      def problem(text: String): Unit = errors += text
    val transport = Transport.scripted(request =>
      Right(
        if request.url.toString.endsWith("/commands") then Transport.Answer(200, writeToString(listing))
        else Transport.Answer(200, s"${request.method.toString} ${request.url.toString} ${request.body.toString}")
      )
    )
    assertEquals(
      Shell(transport, Shell.Reach(server = Some("http://127.0.0.1:1"), key = None), Shell.Rendering.raw)
        .run(arguments)(using console),
      Exit.Done,
      errors.mkString("\n")
    )
    output.toVector

  test("the generated decision command carries its note to the shared approval route"):
    assertEquals(
      sent(Vector("agent", "decide", "7", "approve", "--note", "checked")),
      Vector("""Post http://127.0.0.1:1/api/agents/approvals/7/approve Some({"note":"checked"})""")
    )

  test("digest and filtered approval lists use their declared reads"):
    assertEquals(sent(Vector("agent", "digest")), Vector("Get http://127.0.0.1:1/api/agents/approvals/digest None"))
    val filtered = sent(Vector("agent", "approvals", "--state", "all", "--limit", "2"))
    assertEquals(filtered.size, 1)
    assert(filtered.head.contains("state=all"))
    assert(filtered.head.contains("limit=2"))

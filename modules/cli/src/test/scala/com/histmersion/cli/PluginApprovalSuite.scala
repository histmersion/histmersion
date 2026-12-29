package com.histmersion
package cli

import api.kernel.problem.Problem
import api.plugins.PluginsReport
import api.settings.{Field, Page, Written}
import cli.kernel.{Exit, Shell, Transport}
import util.console.Console

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.FunSuite

import scala.collection.mutable.ArrayBuffer

final class PluginApprovalSuite extends FunSuite:
  private def entry(id: PluginsReport.Id, errors: Vector[Problem]): PluginsReport.Entry =
    PluginsReport.Entry(
      id,
      PluginsReport.Version("1.0.0"),
      PluginsReport.SpiVersion(23),
      PluginsReport.Enabled(literal = true),
      PluginsReport.State.Failed,
      Vector.empty,
      errors
    )

  private def report(entries: PluginsReport.Entry*): PluginsReport =
    PluginsReport(PluginsReport.SpiVersion(23), entries.toVector, Vector.empty, Vector.empty, None)

  private val unapproved = Problem(
    Problem.Group("plugins"),
    Problem.Case("Unapproved"),
    Problem.Text(
      "the grants of zq-own (sha256:abababababababababababababababababababababababababababababababab) " +
        "are not approved: run `histmersion plugin approve zq-own`"
    )
  )

  test("`plugin approve <id>` is the command, and nothing else"):
    assert(PluginApproval.selected(Vector("plugin", "approve", "zq-own")))
    assert(!PluginApproval.selected(Vector("plugin", "approve")))
    assert(!PluginApproval.selected(Vector("plugin", "approve", "--all")))
    assert(!PluginApproval.selected(Vector("plugins")))

  private def inventory(state: String, approval: Option[String]): Vector[String] =
    Vector(
      s"plugin\toabooks\t0.3.0\t26\t$state\tits grants are not approved",
      "grant\toabooks\thosts\topenlibrary.org"
    ) ++
      approval.map(digest => s"approval\toabooks\t$digest").toVector ++ Vector("bundled\t30", "spi\t26")

  final private class Recorded extends Console:
    val lines: ArrayBuffer[String] = ArrayBuffer.empty
    def line(text: String): Unit = lines += text
    def problem(text: String): Unit = lines += s"! $text"

  final private class Server(listed: PluginsReport) extends Transport:
    val sent: ArrayBuffer[Transport.Request] = ArrayBuffer.empty
    def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
      sent += request
      if request.url.path.lastOption.contains("plugins") then Right(Transport.Answer(200, writeToString(listed)))
      else Right(Transport.Answer(200, writeToString(written)))

  private val written = Written(
    file = Written.File("/h/histmersion.conf"),
    changed = Vector(Field.Key("histmersion.plugin-host.approved-grants.oabooks")),
    unchanged = Vector.empty,
    backup = None,
    version = Page.Version("1"),
    created = Written.Created(literal = false),
    restart = Vector.empty,
    warnings = Vector.empty,
    reload = None,
    restartable = Page.Restartable(literal = false)
  )

  private def local(lines: Vector[String]): PluginApproval.Local = () => Right(lines)

  test("a plugin added but not linked is approved with the digest the host computes on the JVM, written by the server"):
    val server = Server(report())
    given recorded: Recorded = Recorded()
    val exit = PluginApproval(
      server,
      Shell.Reach(server = Some("http://127.0.0.1:1"), key = None),
      local(inventory("failed", Some("cd" * 32)))
    ).run(Shell.Options.of(Vector("plugin", "approve", "oabooks")))
    assertEquals(exit, Exit.Done)
    assertEquals(server.sent.map(_.url.path.mkString("/")).toVector, Vector("api/plugins", "api/settings"))
    val body = server.sent.last.body
    assert(body.exists(_.contains("histmersion.plugin-host.approved-grants.oabooks")), body)
    assert(body.exists(_.contains(s""""value":"${"cd" * 32}"""")), body)
    assert(recorded.lines.exists(_.contains("asks for hosts: openlibrary.org")), recorded.lines)
    assert(recorded.lines.exists(_.contains(s"sha256:${"cd" * 32}")), recorded.lines)

  test("a plugin neither served nor added, or one with nothing to approve, writes nothing"):
    val unavailable: PluginApproval.Local = () => Left(Transport.Rejected(Exit.Unavailable, "no relink kit"))
    Vector(
      local(Vector("bundled\t30", "spi\t26")) -> Exit.NotFound,
      local(inventory("registered", None)) -> Exit.Usage,
      unavailable -> Exit.Unavailable
    ).foreach { (found, expected) =>
      val server = Server(report())
      given Recorded = Recorded()
      val exit = PluginApproval(server, Shell.Reach(server = Some("http://127.0.0.1:1"), key = None), found)
        .run(Shell.Options.of(Vector("plugin", "approve", "oabooks")))
      assertEquals(exit, expected)
      assertEquals(server.sent.map(_.url.path.mkString("/")).toVector, Vector("api/plugins"))
    }

  test("the added plugins are described by the relink kit's inventory, and its failure is a refusal"):
    val scripted = new PluginInstall.Tools:
      def relink(arguments: Vector[String], echo: Boolean): Either[String, PluginInstall.Answer] =
        if arguments == Vector("--inventory") then Right(PluginInstall.Answer(0, inventory("failed", Some("ef")), ""))
        else Right(PluginInstall.Answer(2, Vector.empty, "unexpected"))
      def signPlugins(): Either[String, PluginInstall.Answer] = Left("unused")
      def download(url: String, target: util.storage.Root): Either[String, Unit] = Left("unused")
      def signing: Boolean = false
      def repositories: Vector[String] = Vector.empty
    assertEquals(PluginApproval.Local.relinked(Right(scripted)).inventory(), Right(inventory("failed", Some("ef"))))
    assertEquals(
      PluginApproval.Local.relinked(Left(PluginInstall.Failure(2, "no install"))).inventory(),
      Left(Transport.Rejected(Exit.Refused, "no install"))
    )
    val found = PluginApproval.unlinked(PluginInstall.Described.of(inventory("failed", Some("ef"))), "oabooks")
    assertEquals(found.map(_._2), Right("ef"))

  test("the digest to approve is the one the server names for that plugin's unapproved grants"):
    val listed =
      report(entry(PluginsReport.Id("zq-own"), Vector(unapproved)), entry(PluginsReport.Id("other"), Vector.empty))
    assertEquals(PluginApproval.awaiting(listed, "zq-own"), Right("ab" * 32))
    assert(PluginApproval.awaiting(listed, "other").isLeft)
    assert(PluginApproval.awaiting(listed, "missing").isLeft)

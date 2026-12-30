package com.histmersion

import kernel.boundary.text.Show.shown

package cli {
  import api.kernel.operation.{Answer, Command}
  import api.kernel.problem.Problem
  import api.plugins.{PluginsOperations, PluginsReport}
  import api.settings.SettingsOperations
  import cli.kernel.{Exit, Fields, Shell, Transport}
  import util.console.Console

  import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
  import hearth.kindlings.jsoniterjson.Json
  import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
  import sttp.model.Uri

  final class PluginApproval(transport: Transport, reach: Shell.Reach, local: PluginApproval.Local):
    def run(options: Shell.Options)(using console: Console): Exit =
      val result = for
        plugin <- options.rest.lift(2).toRight(Transport.Rejected(Exit.Usage, "name the plugin to approve"))
        written <- options.server
          .orElse(reach.server)
          .toRight(Transport.Rejected(Exit.Usage, "name the server with --server or cli.server-url"))
        server <- Uri.parse(written).left.map(_ => Transport.Rejected(Exit.Usage, "the server URL cannot be read"))
        report <- listed(server)
        digest <- PluginApproval.awaiting(report, plugin) match
          case Left(Transport.Rejected(Exit.NotFound, _)) => added(plugin)
          case served                                     => served
        line <- approved(server, plugin = plugin, digest = digest)
      yield line
      result match
        case Left(problem) =>
          console.problem(problem.reason)
          problem.exit
        case Right(line) =>
          console.line(line)
          Exit.Done

    private def added(plugin: String)(using console: Console): Either[Transport.Rejected, String] =
      local
        .inventory()
        .flatMap(lines => PluginApproval.unlinked(PluginInstall.Described.of(lines), plugin))
        .map { (described, digest) =>
          console.line(s"plugin ${described.id} ${described.version} is added but not linked into the running server")
          PluginInstall.Described.granted(described).foreach(console.line)
          digest
        }

    private def listed(server: Uri): Either[Transport.Rejected, PluginsReport] =
      transport
        .send(
          Transport.Request(
            method = Command.Method.Get,
            url = server.addPath("api", "plugins"),
            body = None,
            key = reach.key
          )
        )
        .left
        .map(unreachable => Transport.Rejected(Exit.Unreachable, unreachable.reason))
        .flatMap(answer =>
          Answer.of(PluginsOperations.operation(PluginsOperations.List), answer.status, answer.body) match
            case Answer.Answered(value) => Right(value)
            case Answer.Refused(error)  =>
              Left(
                Transport.Rejected(Exit.of(error.outcome), error.problems.toVector.map(_.text.shown).mkString("; "))
              )
            case Answer.Garbled => Left(Transport.Rejected(Exit.Fault, "the server's plugin list cannot be read"))
        )

    private def approved(server: Uri, plugin: String, digest: String): Either[Transport.Rejected, String] =
      val change = Fields.objectOf(
        Vector(
          "key" -> Json.fromString(s"histmersion.plugin-host.approved-grants.$plugin"),
          "value" -> Json.fromString(s"\"$digest\"")
        )
      )
      val body = Fields.objectOf(
        Vector(
          "changes" -> Json.fromValues(Vector(change)),
          "literalConsent" -> Json.fromBoolean(false),
          "reload" -> Json.fromBoolean(true)
        )
      )
      transport
        .send(
          Transport.Request(
            method = Command.Method.Post,
            url = server.addPath("api", "settings"),
            body = Some(writeToString(body)),
            key = reach.key
          )
        )
        .left
        .map(unreachable => Transport.Rejected(Exit.Unreachable, unreachable.reason))
        .flatMap(answer =>
          Answer.of(SettingsOperations.operation(SettingsOperations.Save), answer.status, answer.body) match
            case Answer.Answered(_)    => Right(s"approved the grants of $plugin (sha256:$digest)")
            case Answer.Refused(error) =>
              Left(
                Transport.Rejected(Exit.of(error.outcome), error.problems.toVector.map(_.text.shown).mkString("; "))
              )
            case Answer.Garbled => Left(Transport.Rejected(Exit.Fault, "the server's answer cannot be read"))
        )

  object PluginApproval:
    trait Local:
      def inventory(): Either[Transport.Rejected, Vector[String]]

    object Local:
      def relinked(tools: Either[PluginInstall.Failure, PluginInstall.Tools]): Local = () =>
        tools.left
          .map(failure =>
            Transport.Rejected(Exit.values.find(_.code == failure.exit).getOrElse(Exit.Fault), failure.sentence)
          )
          .flatMap(found =>
            found
              .relink(Vector("--inventory"), echo = false)
              .left
              .map(reason => Transport.Rejected(Exit.Unavailable, reason))
              .flatMap(answer =>
                Either.cond(
                  answer.exit == 0,
                  answer.lines,
                  Transport.Rejected(
                    Exit.Unavailable,
                    s"the added plugins could not be described: ${answer.diagnostics.trim}".trim
                  )
                )
              )
          )

    def unlinked(
        described: PluginInstall.Described,
        plugin: String
    ): Either[Transport.Rejected, (PluginInstall.Described.Plugin, String)] =
      described.plugins
        .find(_.id == plugin)
        .toRight(
          Transport.Rejected(Exit.NotFound, s"no plugin $plugin in the server or among the added plugins")
        )
        .flatMap(found =>
          found.awaiting
            .map(digest => (found, digest))
            .toRight(Transport.Rejected(Exit.Usage, s"$plugin has no grants awaiting approval"))
        )

    def selected(arguments: Vector[String]): Boolean =
      arguments.take(2) == Vector("plugin", "approve") && arguments.size == 3 && !arguments(2).startsWith("-")

    private def sha256 = "sha256:([0-9a-f]{64})".r

    def awaiting(report: PluginsReport, plugin: String): Either[Transport.Rejected, String] =
      report.plugins
        .find(_.id.shown == plugin)
        .toRight(Transport.Rejected(Exit.NotFound, s"the server has no plugin $plugin"))
        .flatMap(entry =>
          entry.errors
            .filter(_.`case` == Problem.Case("Unapproved"))
            .flatMap(problem =>
              sha256.findFirstMatchIn(problem.text.shown).flatMap(found => Option(found.group(1))).toVector
            )
            .headOption
            .toRight(Transport.Rejected(Exit.Usage, s"$plugin has no grants awaiting approval"))
        )
}

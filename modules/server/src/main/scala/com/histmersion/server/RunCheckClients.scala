package com.histmersion
package server

import config.automation.{CodexRetentionConfig, SpendingConfig}
import config.plugins.{PluginHostConfig, PluginsConfig}
import config.settings.Layers
import domain.automation.models.{CodexHome, ModelClients, PluginModelClients, ReservingClients, Spending}
import domain.kernel.entity.IdSource
import domain.kernel.problem.Problems
import kernel.Newtype
import util.http.{Http, HttpProblem}
import util.nonempty.NonEmptyVector
import util.plugins.{PluginHost, PluginSet, ProviderCalled}
import util.plugins.guard.{GrantedAiRun, Guarded, HeldHomes, PluginLog}
import util.process.{Argument, ExitCode, Processes, ProcessSession, Tool}
import util.runtime.Live
import util.settings.Setting
import util.storage.{Content, Files, Key, Location, Root}

import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.{ConfigRenderOptions, ConfigValueFactory}

import java.time.Clock

object RunCheckClients:
  def open[A](bundled: Serving.Bundled, clock: Clock)(
      use: (ModelClients, ReservingClients.Settings) => Either[Problems, A]
  ): Either[Problems, A] =
    Files
      .temporary(Location.Scratch) {
        val files = summon[Files]
        val script = Key("scripted-claude")
        val command = ConfigValueFactory.fromAnyRef(Words.text(files.path(script))).render(ConfigRenderOptions.concise)
        val reference = bundled.reference + s"\nhistmersion.agents.providers.claude-code.command = $command\n"
        val configured = for
          layers <- Layers.of(reference, Layers.UserFile.none, Map.empty).left.map(NonEmptyVector.one(_))
          host <- PluginHostConfig.settings(layers.resolved).left.map(_ => malformed)
          bounds <- host.runtimes.toRight(malformed)
          tools <- host.tools.toRight(malformed)
          retention <- CodexRetentionConfig.settings(layers.resolved).left.map(_ => malformed)
          budgets <- SpendingConfig.read(layers.resolved).left.map(_ => malformed)
          _ <- files.write(script, stream)
          changed <- Processes.launching(Map(Tool("chmod") -> tools.sqlite3.limits)).session(Tool("chmod")) {
            summon[ProcessSession].run(
              Vector(Argument("+x"), Argument.lift.carried(files.path(script)))
            )
          }
          _ <- Either.cond(changed.exit == ExitCode.Success, (), malformed)
        yield (layers, host, bounds, retention, budgets)
        configured match
          case Left(problems)                                    => Left(problems)
          case Right((layers, host, bounds, retention, budgets)) =>
            val outbound = Http.scripted(request => Left(NonEmptyVector.one(HttpProblem.Malformed(request.url))))
            val guarded = Guarded(host.callSeconds.period, clock, ProviderCalled.Journal.none)
            val plugins = PluginHost(
              guarded,
              PluginLog(_, (_, _) => ()),
              outbound,
              Processes.launching(host.bounds),
              IdSource.counting(clock.instant())
            ).generation(
              guarded.discover(bundled.loader),
              PluginsConfig.of(layers.resolved, Map.empty),
              PluginSet.empty,
              PluginSet.Rebuild.Everything
            )
            val runtimes = PluginModelClients.Runtimes(
              Processes.launching(Map.empty),
              trees = files.path(Key("trees")),
              home = files.path(Key.Root),
              bounds = GrantedAiRun.Bounds(
                output = bounds.output,
                diagnostics = bounds.diagnostics,
                drain = bounds.drain,
                grace = bounds.grace,
                inherited = bounds.inherit
              ),
              codex = CodexHome(
                HeldHomes.Home(Location.CodexSessions, files.path(Key("codex"))),
                Live.fixed(retention),
                CodexHome.Launcher.host,
                clock,
                _ => ()
              )
            )
            val clients = PluginModelClients(
              Live.fixed(plugins),
              guarded,
              outbound,
              PluginModelClients.Listening.Loopback,
              Some(runtimes)
            )
            val spending = new ReservingClients.Settings:
              def spending: Either[Problems, Spending] =
                Right(Spending(budgets.budgets, Vector.empty, Vector.empty, Map.empty, budgets.logins))
            use(clients, spending)
      }
      .flatten

  private def malformed: Problems =
    NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.plugin-host")))

  private object Words extends Newtype[String, Pure]:
    def text(root: Root): String = unwrap(lift.carried(root))

  private def stream: Content = Content.utf8(
    """#!/bin/sh
      |cat >/dev/null
      |printf '%s\n' '{"type":"system","subtype":"init","model":"scripted-cli","mcp_servers":[]}'
      |printf '%s\n' '{"type":"result","subtype":"success","is_error":false,"num_turns":1,"result":"Done.","structured_output":{},"usage":{"input_tokens":10,"output_tokens":5}}'
      |""".stripMargin
  )

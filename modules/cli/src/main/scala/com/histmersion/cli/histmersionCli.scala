package com.histmersion

import kernel.boundary.config.NewtypeConfig.given

package cli {

  import cli.kernel.{Exit, Shell, Transport}
  import config.settings.{CliConfig, Layers}
  import util.console.Console
  import util.identity.Ids
  import util.plugins.guard.PluginLog
  import util.process.Processes
  import util.runtime.{Scope, Startup}
  import util.storage.{Files, Key, Location, Root}

  import hearth.kindlings.optics.syntax.*
  import hearth.kindlings.sconfigderivation.ConfigReader
  import org.ekrich.config.ConfigValueFactory

  import java.security.SecureRandom
  import java.time.{Clock, Duration}

  import scala.jdk.CollectionConverters.*

  @main def histmersionCli(arguments: String*): Unit = Startup.onMain {
    given console: Console = Console.standard
    val environment = System.getenv().asScala.toMap
    val home = environment.get("HOME").filter(_.nonEmpty).getOrElse(System.getProperty("user.home"))
    val settingsFile = Layers.UserFile.located(environment, home)
    val reference = Files
      .resource(Location.Install, classOf[UserSettings].getClassLoader, Key("reference.conf"))
      .map(_.text)
      .fold(problems => throw IllegalStateException(problems.toString), identity)
    val located = for
      root <- ConfigReader[Root].from(ConfigValueFactory.fromAnyRef(settingsFile.directory))
      file <- ConfigReader[Key].from(ConfigValueFactory.fromAnyRef(settingsFile.name))
    yield (root, file)
    val reach = located match
      case Left(refused)       => Left(UserSettings.Unready.Undecoded(refused.getMessage))
      case Right((root, file)) => UserSettings(reference, root, file, environment).loaded
    val exit = reach match
      case Left(unready) =>
        console.problem(unready.sentence)
        unready.exit
      case Right(ready) =>
        val options = Shell.Options.of(arguments.toVector)
        val configured = Shell.Agent(
          Shell.Agent.Part.values.toVector.map(part =>
            part -> ready.layers.resolved.getString(s"histmersion.cli.agent.${part.setting}")
          )
        )
        PeriodsFiles.arguments(options.rest) match
          case Left(sentence) =>
            console.problem(sentence)
            Exit.Usage
          case Right(rest) =>
            Transport.live(
              ready.layers.resolved.getInt("histmersion.http.stream-chunk-bytes"),
              Transport.Following(
                timeout = Duration.ofSeconds(ready.layers.resolved.getLong("histmersion.cli.follow-timeout-seconds")),
                poll = CliConfig.backupPoll,
                maximumBackoff = CliConfig.maximumBackoff,
                attempts = CliConfig.retryAttempts
              ),
              Clock.systemUTC(),
              period => Scope.sleep(period),
              options.agent.orElse(configured).requested
            )(transport =>
              val chosen = options.modify(_.rest).setTo(rest)
              if chosen.selfCheck == Shell.Asked.Yes then
                NativeCheck.run(reference, classOf[UserSettings].getClassLoader)
              else if GapsReminder.selected(rest) then GapsReminder(transport, ready.reach).run(chosen)
              else if PluginInstall.selected(rest) then
                val resolved = ready.layers.resolved
                val mac = System.getProperty("os.name").startsWith("Mac")
                val install = PluginProjects.installed(
                  configured = resolved.getString("histmersion.cli.plugins.install-dir"),
                  home = home,
                  mac = mac,
                  executable = Processes.launching(Map.empty).executable
                )
                val data = PluginInstall.dataDirectory(
                  configured = resolved.getString("histmersion.runtime.data-dir"),
                  home = home,
                  mac = mac,
                  xdg = environment.get("XDG_DATA_HOME")
                )
                val prepared = for
                  command <- PluginInstall.Command.of(rest).left.map(PluginInstall.Failure(1, _))
                  located =
                    for
                      limits <- PluginInstall.Live.limits(
                        minutes = resolved.getLong("histmersion.cli.plugins.command-minutes"),
                        output = resolved.getInt("histmersion.cli.plugins.command-output-bytes"),
                        grace = resolved.getLong("histmersion.cli.plugins.command-grace-millis")
                      )
                      installRoot <- ConfigReader[Root]
                        .from(ConfigValueFactory.fromAnyRef(install))
                        .left
                        .map(_.getMessage)
                      dataRoot <- ConfigReader[Root].from(ConfigValueFactory.fromAnyRef(data)).left.map(_.getMessage)
                    yield (limits, installRoot, dataRoot)
                  (limits, installRoot, dataRoot) <- located.left.map(PluginInstall.Failure(2, _))
                yield (command, limits, installRoot, dataRoot)
                prepared.flatMap { (command, limits, installRoot, dataRoot) =>
                  val tools = PluginInstall.Live(
                    installRoot,
                    PluginInstall.Live.changes(data),
                    resolved.getString("histmersion.cli.plugins.curl"),
                    resolved
                      .getString("histmersion.cli.plugins.maven-repos")
                      .split(',')
                      .toVector
                      .map(_.trim)
                      .filter(_.nonEmpty),
                    Files.existing(Location.DataDirectory, dataRoot / Key("signing")).exists(_.plain(Key("gpg-key"))),
                    limits
                  )
                  Files.mount(Location.Plugins, dataRoot / Key("plugins")) match
                    case Left(problems) => Left(PluginInstall.Failure(2, problems.toVector.mkString("; ")))
                    case Right(plugins) => PluginInstall(plugins, tools).run(command)
                } match
                  case Left(failure) =>
                    if failure.sentence.nonEmpty then console.problem(failure.sentence)
                    Exit.values.find(_.code == failure.exit).getOrElse(Exit.Fault)
                  case Right(sentence) =>
                    if sentence.nonEmpty then console.line(sentence.stripSuffix("\n"))
                    Exit.Done
              else if PluginProjects.selected(rest) then
                PluginProjects.run(
                  rest,
                  install = PluginProjects.installed(
                    configured = ready.layers.resolved.getString("histmersion.cli.plugins.install-dir"),
                    home = home,
                    mac = System.getProperty("os.name").startsWith("Mac"),
                    executable = Processes.launching(Map.empty).executable
                  ),
                  home = home,
                  classOf[UserSettings].getClassLoader
                ) match
                  case Left(sentence) =>
                    console.problem(sentence)
                    Exit.Usage
                  case Right(sentence) =>
                    console.line(sentence)
                    Exit.Done
              else if CollectionCommands.local(rest) then
                val logs = new PluginLog.Sink:
                  def written(level: PluginLog.Level, text: PluginLog.Text): Unit = console.problem(text.toString)
                CollectionProviders.configured(
                  ready.layers.resolved,
                  environment,
                  classOf[UserSettings].getClassLoader,
                  Clock.systemUTC(),
                  logs,
                  Ids(Clock.systemUTC(), SecureRandom())
                ) match
                  case Left(error) =>
                    console.problem(error.getMessage)
                    Exit.Usage
                  case Right(providers) =>
                    val reached = Shell.Reach(server = chosen.server.orElse(ready.reach.server), key = ready.reach.key)
                    CollectionServer.live(transport, reached)(server =>
                      CollectionCommands(
                        providers,
                        server,
                        ProjectionFiles(
                          ConfigReader[Files.Count]
                            .from(ready.layers.resolved.getValue("histmersion.http.stream-chunk-bytes"))
                            .toOption
                        )
                      ).run(chosen)
                    )
              else if PluginApproval.selected(chosen.rest) then PluginApproval(transport, ready.reach).run(chosen)
              else if QueueImports.selected(chosen.rest) then
                QueueImports(
                  transport,
                  ready.reach,
                  ProjectionFiles(
                    ConfigReader[Files.Count]
                      .from(ready.layers.resolved.getValue("histmersion.http.stream-chunk-bytes"))
                      .toOption
                  )
                ).run(chosen)
              else if LintRepair.selected(chosen.rest) then
                LintRepair(
                  transport,
                  ready.reach,
                  ProjectionFiles(
                    ConfigReader[Files.Count]
                      .from(ready.layers.resolved.getValue("histmersion.http.stream-chunk-bytes"))
                      .toOption
                  )
                ).run(chosen)
              else if MergeCommands.selected(chosen.rest) then
                MergeCommands(
                  transport,
                  ready.reach,
                  ProjectionFiles(
                    ConfigReader[Files.Count]
                      .from(ready.layers.resolved.getValue("histmersion.http.stream-chunk-bytes"))
                      .toOption
                  )
                ).run(chosen)
              else
                Shell(
                  transport,
                  ready.reach,
                  CatalogueRendering.every,
                  ProjectionFiles(
                    ConfigReader[Files.Count]
                      .from(ready.layers.resolved.getValue("histmersion.http.stream-chunk-bytes"))
                      .toOption
                  ),
                  JobFollowing.every(ready.following, JobFollowing.Pause.waiting)
                ).run(chosen)
            )
    if exit != Exit.Done then System.exit(exit.code)
  }
}

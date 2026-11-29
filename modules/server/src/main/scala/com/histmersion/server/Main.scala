package com.histmersion
package server
import com.histmersion.util.problem.Text.{sentence, sentences}

import com.histmersion.util.settings.{info, ConfigSource}

import com.histmersion.api.plugins.PluginsMarkdown
import com.histmersion.config.{AppConfig, Environment, UserPaths}
import com.histmersion.domain.library.acquisition.CoreBudget
import ox.{never, supervised}
import scala.annotation.nowarn
import com.histmersion.util.console.Console
import com.histmersion.util.access.AccessPolicy
import com.histmersion.util.database.InstanceLock
import com.histmersion.util.problem.Raised
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
@movesTo(FeaturePlace.Server)
@main def histmersionServer(args: String*): Unit =
  val console = Console.system
  val mode = ServerArgs.parse(args.toList) match
    case Right(ServerMode.Help) =>
      console.out.println(ServerArgs.Usage)
      sys.exit(0)
    case Right(m)  => m
    case Left(err) =>
      console.err.println(s"histmersion-server: ${err.sentence}\n\n${ServerArgs.Usage}")
      sys.exit(1)
  // netty's pooled allocator mishandles ByteBuf refCnt under native-image → use unpooled buffers.
  // (Safe: config never parses system properties, so these dotted keys don't reach sconfig.)
  System.setProperty("io.netty.allocator.type", "unpooled")
  System.setProperty("io.netty.leakDetection.level", "disabled")
  val startupClock = java.time.Clock.systemUTC()
  val core = CoreBudget(() => startupClock.instant())
  // eager, on the main thread (native-image StackValue constraint): reference.conf < the user config
  // file < the environment. A broken file stops the start — running on settings the user did not
  // ask for is worse than not running. A reload reads the file again with THIS environment.
  val (loadedConfig, generation) = AppConfig.loadWithUserFile() match
    case Right(l) =>
      l.file.path.foreach(p =>
        if l.file.loaded.value then scribe.info(s"config file $p read")
        else scribe.info(s"no config file at $p (defaults and environment only)")
      )
      l.file.warnings.foreach(w => scribe.warn(w.sentence))
      (l, ServerPlugins.load(l, core = core))
    case Left(err) =>
      err.sentences.foreach(scribe.error(_))
      sys.exit(3)
  val loaded = loadedConfig.config
  val environment = Environment.of(loadedConfig.env)
  val osName = UserPaths.OsName(System.getProperty("os.name", ""))
  val system =
    SystemContext(
      startupClock,
      environment,
      UserPaths(environment, osName),
      memory = Supervisor.physicalMemory(osName)
    )
  mode match
    case ServerMode.SelfCheck =>
      val zones = TimeZoneCheck.jdk()
      console.out.println(
        PluginsMarkdown.selfCheck(loadedConfig.file.info, generation.report, List((zones._1, zones._2.value)))
      )
      sys.exit(if generation.report.ok && zones._1 then 0 else 2)
    case _ => ()
  AccessPolicy.forListener(loaded.auth, loaded.server).left.foreach { problems =>
    problems.sentences.foreach(s => scribe.error(s"Histmersion does not start: $s"))
    sys.exit(3)
  }
  val reread = () => AppConfig.loadWithUserFile(loadedConfig.env, loadedConfig.file.path)
  val explicit = environment.nonBlank(Environment.VariablesKey("HISTMERSION_RUNTIME")).map(_.value.toLowerCase)
  val bundled = loaded.runtime.enabled.value || (explicit.isEmpty && Supervisor.bundled(Supervisor.currentExecutable))
  val holds = InstanceLock.Holds(InstanceLock.Holder.thisProcess())
  val (cfg, source) =
    if !bundled then (loaded, ConfigSource(reread))
    else
      try
        (
          Supervisor.start(loaded, system.userPaths, system.memory, holds),
          Supervisor.reloadSource(loaded, reread, system.userPaths)
        )
      catch
        case r: Raised =>
          r.problems.sentences.foreach(s => scribe.error(s"Histmersion does not start: $s"))
          sys.exit(3)
        // the process edge: every Throwable ends it with exit 3, or the threads started so far could keep it alive
        case e: (Throwable @nowarn("id=E235")) =>
          scribe.error(s"Histmersion could not start its bundled runtime: ${e.getMessage}")
          sys.exit(3)
  // a LaunchAgent (launchd names its job in XPC_SERVICE_NAME) or a systemd unit (INVOCATION_ID) starts the
  // server again when it exits with an error: there, Settings can restart it by ending it with that code
  val underService =
    environment.get(Environment.VariablesKey("XPC_SERVICE_NAME")).exists(_.value.contains("histmersion")) || environment
      .get(Environment.VariablesKey("INVOCATION_ID"))
      .isDefined
  val restart = Option.when(underService) { () =>
    val code = cfg.server.restartExitCode
    val _ = Thread.ofVirtual().start { () =>
      Thread.sleep(500)
      scribe.info(s"restarting: exit ${code.value}, for the service to start the server again")
      sys.exit(code.value)
    }
  }
  supervised {
    val srv =
      try
        Composition.build(
          Composition.hotConfig(cfg, loadedConfig.file.info, Some(loadedConfig)),
          Some(source),
          cfg.server.host,
          cfg.server.port,
          None,
          autoInit = cfg.init.auto,
          plugins = generation,
          core = Some(core),
          restart = restart,
          system = system,
          holds = Some(holds)
        )
      catch
        case r: Raised =>
          r.problems.sentences.foreach(s => scribe.error(s"Histmersion does not start: $s"))
          sys.exit(3)
        // the process edge: every Throwable ends it with exit 3, or the threads started so far could keep it alive
        case e: (Throwable @nowarn("id=E235")) =>
          scribe.error(s"Histmersion failed to start: ${e.getClass.getName}: ${e.getMessage}", e)
          sys.exit(3)
    val bound =
      try srv.start()
      catch
        // the process edge: every Throwable ends it with exit 3, or the threads started so far could keep it alive
        case e: (Throwable @nowarn("id=E235")) =>
          scribe.error(s"Histmersion could not listen on ${srv.binds.toVector.mkString(", ")}: ${e.getMessage}", e)
          sys.exit(3)
    val urls = bound.toVector.zip(srv.binds.toVector).map { (b, h) =>
      val address = if s"$h".contains(':') && !s"$h".startsWith("[") then s"[$h]" else s"$h"
      s"http://$address:${b.port}"
    }
    scribe.info(s"Histmersion listening on ${urls.mkString(", ")} (public ${cfg.server.publicUrl})")
    never
  }

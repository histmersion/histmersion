package com.histmersion
package util.plugins.guard

import kernel.Secret
import plugin.api.{Credential, Files, Plugin, Processes, SecretVault, Settings}
import util.http.Url
import util.nonempty.NonEmptyVector
import util.plugins.{Grants, Keyring, PluginSet}
import util.process.{Argument, ExitCode, Processes as Launcher, ProcessProblem, Ran, Run, Tool}
import util.storage.Content

import munit.FunSuite

import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

final class GrantedProcessesSuite extends FunSuite:
  private val plugin = Plugin.Info.Id("zq-launching")
  private val grants =
    Grants(
      Vector.empty[Url.Host],
      Vector.empty[Files.Root],
      Vector(Processes.Tool("zqdb")),
      Vector.empty,
      commands = Vector(Settings.Key("cli"))
    )
  private val bounds =
    GrantedProcesses.Bounds(Run.Time(10000L), Run.Output(65536), Run.Output(4000), Run.Grace(500L), Run.Grace(250L))

  private def settings(cli: Option[String]): Settings = new Settings:
    def text(key: Settings.Key) =
      Right(if key == Settings.Key("cli") then cli.map(Settings.Text.of) else None)
    def texts(key: Settings.Key) = Right(Vector.empty)
    def number(key: Settings.Key) = Right(None)
    def flag(key: Settings.Key) = Right(None)
    def credential(key: Settings.Key) = Right(None)
    def entries(key: Settings.Key) = Right(Vector.empty)

  private def keyring: Keyring =
    val held = Keyring(plugin)
    held.admitted(
      Map(PluginSet.Held(plugin, Credential.Setting("password")) -> Secret(SecretVault.Revealed("zq-hidden-word")))
    )
    held

  private def granted(launcher: Launcher, cli: Option[String] = None): GrantedProcesses =
    GrantedProcesses(grants, launcher, settings(cli), keyring, Some(bounds))

  private def shell(
      script: String,
      input: Vector[Processes.Part],
      environment: Vector[(Processes.Variable, Processes.Part)]
  ) =
    Processes.Launch(
      Settings.Key("cli"),
      Vector(Processes.Argument("-c"), Processes.Argument.of(script)),
      input,
      environment,
      Plugin.Failure.Seconds(10L)
    )

  test("a granted tool runs with its arguments; a non-zero exit is an answer"):
    val ran = AtomicReference(Vector.empty[(Tool, Vector[Argument])])
    val launcher = Launcher.scripted { (tool, arguments) =>
      val _ = ran.updateAndGet(_ :+ (tool -> arguments))
      Right(Ran(ExitCode(3), Content.utf8("zq out")))
    }
    val answer = granted(launcher).run(Processes.Tool("zqdb"), Vector(Processes.Argument("list")))
    assertEquals(answer.map(_.exit), Right(Processes.Ran.Exit(3)))
    assertEquals(answer.map(_.output.plain.toVector), Right("zq out".getBytes("UTF-8").toVector))
    assertEquals(ran.get(), Vector(Tool("zqdb") -> Vector(Argument("list"))))

  test("a tool the manifest does not name is Ungranted and never runs; the launcher's problems map to failures"):
    val ran = AtomicInteger(0)
    val never = Launcher.scripted { (_, _) =>
      val _ = ran.incrementAndGet()
      Right(Ran(ExitCode(0), Content.utf8("")))
    }
    assertEquals(
      granted(never).run(Processes.Tool("sh"), Vector.empty),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )
    assertEquals(ran.get(), 0)
    def failing(problem: ProcessProblem): Either[Plugin.Failure, Processes.Ran] =
      granted(Launcher.scripted((_, _) => Left(NonEmptyVector.one(problem))))
        .run(Processes.Tool("zqdb"), Vector.empty)
    assertEquals(failing(ProcessProblem.TimedOut(Tool("zqdb"), Run.Time(1000L))), Left(Plugin.Failure.Unreachable))
    assertEquals(
      failing(ProcessProblem.Unbounded(Tool("zqdb"))),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )
    assertEquals(
      failing(ProcessProblem.OutputTooLarge(Tool("zqdb"), Run.Output(10))),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
    )

  test("a launch runs the program its granted command setting names, a hidden part reaching only the program"):
    val answer = granted(Launcher.launching(Map.empty), Some("/bin/sh")).launch(
      shell(
        "read word; read line; printf '%s|%s|%s\\n' \"$word\" \"$line\" \"$ZQ_TOKEN\"; echo zq-diagnostic >&2; exit 4",
        Vector(
          Processes.Part.Hidden(Credential(Credential.Setting("password"))),
          Processes.Part.Text(Processes.Part.Value("zq-line"))
        ),
        Vector(Processes.Variable("ZQ_TOKEN") -> Processes.Part.Hidden(Credential(Credential.Setting("password"))))
      )
    )
    assertEquals(answer.map(_.lines.map(_.plain)), Right(Vector("zq-hidden-word|zq-line|zq-hidden-word")))
    assertEquals(answer.map(_.exit), Right(Processes.Ran.Exit(4)))
    assertEquals(answer.map(_.diagnostics.plain.trim), Right("zq-diagnostic"))

  test("a launched program sees only the host's base variables and the launch's own entries"):
    val answer = granted(Launcher.launching(Map.empty), Some("/bin/sh")).launch(
      shell(
        "env | cut -d= -f1 | sort",
        Vector.empty,
        Vector(Processes.Variable("ZQ_SET") -> Processes.Part.Text(Processes.Part.Value("1")))
      )
    )
    val names = answer.map(_.lines.map(_.plain).toSet).getOrElse(Set.empty)
    assert(names.contains("ZQ_SET"), names.toString)
    assertEquals(names.filter(_.startsWith("HISTMERSION")), Set.empty[String])
    assert(
      names.subsetOf(
        Set(
          "ZQ_SET",
          "PATH",
          "HOME",
          "USER",
          "LOGNAME",
          "SHELL",
          "LANG",
          "LC_ALL",
          "LC_CTYPE",
          "LC_MESSAGES",
          "TZ",
          "TMPDIR",
          "TMP",
          "TEMP",
          "TERM",
          "PWD",
          "SHLVL",
          "_",
          "OLDPWD"
        )
      ),
      names.toString
    )

  test("an ungranted or unset command, an unresolved credential and a host without bounds refuse before starting"):
    val ran = AtomicInteger(0)
    val counting = Launcher.scripted { (_, _) =>
      val _ = ran.incrementAndGet()
      Right(Ran(ExitCode(0), Content.utf8("")))
    }
    val ungranted = Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted)
    val other =
      Processes.Launch(Settings.Key("other"), Vector.empty, Vector.empty, Vector.empty, Plugin.Failure.Seconds(1L))
    assertEquals(granted(counting, Some("/bin/sh")).launch(other), Left(ungranted))
    assertEquals(granted(counting, None).launch(shell("true", Vector.empty, Vector.empty)), Left(ungranted))
    assertEquals(
      granted(counting, Some("/bin/sh")).launch(
        shell("true", Vector(Processes.Part.Hidden(Credential(Credential.Setting("absent")))), Vector.empty)
      ),
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("absent")))
    )
    assertEquals(
      GrantedProcesses(grants, counting, settings(Some("/bin/sh")), keyring, None)
        .launch(shell("true", Vector.empty, Vector.empty)),
      Left(ungranted)
    )
    assertEquals(ran.get(), 0)

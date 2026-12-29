package com.histmersion
package plugins.vaults

import domain.kernel.problem.Problems
import kernel.Secret
import plugin.api.{Plugin, Registry, SecretVault, Settings}
import plugin.testkit.{HttpMode, PluginHarness}
import util.plugins.{CopyLimit, PluginSet}
import util.plugins.guard.{GrantedProcesses, PluginCall}
import util.process.Run
import util.storage.{Files, Key, Location, Root}

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class VaultsKitSuite extends FunSuite:
  private val keepassxc = Plugin.Info.Id("keepassxc")
  private val onePassword = Plugin.Info.Id("1password")
  private val bitwarden = Plugin.Info.Id("bitwarden")

  private def fakes: Files =
    Files
      .existing(Location.Scratch, Root("src/test/resources/vaults"))
      .fold(problems => fail(problems.toString), identity)

  private def fake(name: String): String =
    Settings.Text.lift.carried(fakes.path(Key.lift.parsed(Settings.Text.of(name)).getOrElse(fail(name)))).plain

  private def target: Files =
    Files.mount(Location.Scratch, Root("target")).fold(problems => fail(problems.toString), identity)

  private def calls: Key = Key("vault-fakes/keepassxc.log")

  private def cleared(): Unit =
    val _ = target.delete(calls)

  private def launched: Vector[String] =
    target.read(calls).fold(_ => Vector.empty, _.text.linesIterator.toVector)

  private def site(environment: Map[String, String]): PluginHarness.Site =
    PluginHarness.Site(
      environment,
      Clock.fixed(Instant.parse("2026-12-29T12:00:00Z"), ZoneOffset.UTC),
      Duration.ofSeconds(60L),
      getClass.getClassLoader,
      PluginHarness.Host.none,
      CopyLimit(1048576L),
      launches = Some(
        GrantedProcesses.Bounds(
          Run.Time(20000L),
          output = Run.Output(65536),
          diagnostics = Run.Output(4000),
          drain = Run.Grace(500L),
          grace = Run.Grace(250L)
        )
      )
    )

  private def harnessed[A](plugin: Plugin.Info.Id, block: PluginHarness.Block, environment: Map[String, String])(
      use: PluginHarness => A
  ): A =
    PluginHarness
      .run(plugin, block, HttpMode.offline, site(environment))(use)
      .fold(problems => fail(problems.toString), identity)

  private def written(block: String): PluginHarness.Block = PluginHarness.Block.lift.rewrapped(Settings.Text.of(block))

  private def keepass(extra: String): PluginHarness.Block =
    written(s"cli = \"${fake("keepassxc-cli")}\"\ndatabase = \"/zq/kp2db.kdbx\"\nkey-file = \"/zq/kp2db.key\"\n$extra")

  private def failure(
      answer: Either[Problems, Secret[SecretVault.Revealed]]
  ): Option[(Plugin.Info.Id, Plugin.Failure)] =
    answer.left.toOption.map(_.head).collect { case PluginCall.Problem.Failed(plugin, failed) => plugin -> failed }

  private def refused(answer: Either[Problems, Secret[SecretVault.Revealed]]): Boolean =
    failure(answer).exists {
      case (_, Plugin.Failure.Refused(_)) => true
      case (
            _,
            Plugin.Failure.Unreachable | Plugin.Failure.RateLimited(_, _) | Plugin.Failure.NotFound |
            Plugin.Failure.Invalid(_) | Plugin.Failure.Broken(_) | Plugin.Failure.Unreadable(_)
          ) =>
        false
    }

  private def holds(answer: Either[Problems, Secret[SecretVault.Revealed]], expected: String): Boolean =
    answer.exists(_.verifies(SecretVault.Revealed.of(expected))(_ == _))

  private def reference(text: String): SecretVault.Reference = SecretVault.Reference.of(text)

  test("KeePassXC reads every reference of a generation in one unlock, trying only the connected YubiKey"):
    cleared()
    harnessed(keepassxc, keepass(s"yubikey = [\"1:222\", \"1:111\"]\nykman = \"${fake("ykman")}\""), Map.empty) {
      harness =>
        val answers = harness
          .resolveAll(
            Registry.Id("keepassxc"),
            Vector(
              reference("Work/Histmersion/Anna's Archive#password"),
              reference("Work/Histmersion/CORE"),
              reference("Work/Histmersion/CORE#UserName"),
              reference("Work/Histmersion/Absent")
            )
          )
          .fold(problems => fail(problems.toString), identity)
          .toMap
        assert(holds(answers(reference("Work/Histmersion/Anna's Archive#password")), "zq-anna"), answers.toString)
        assert(holds(answers(reference("Work/Histmersion/CORE")), "zq-core"))
        assert(holds(answers(reference("Work/Histmersion/CORE#UserName")), "zq-user"))
        assertEquals(failure(answers(reference("Work/Histmersion/Absent"))), Some(keepassxc -> Plugin.Failure.NotFound))
    }
    assertEquals(launched, Vector("open -q -k /zq/kp2db.key -y 1:111 --no-password /zq/kp2db.kdbx"))

  test("without detection the configured YubiKeys are tried in order until one answers"):
    cleared()
    harnessed(keepassxc, keepass("yubikey = [\"1:222\", \"1:111\"]\nykman = \"\""), Map.empty) { harness =>
      assert(holds(harness.resolve(Registry.Id("keepassxc"), reference("Work/Histmersion/CORE")), "zq-core"))
    }
    assertEquals(launched.map(_.takeWhile(_ != ' ')), Vector("show", "show"))
    assertEquals(launched.map(line => line.contains("-y 1:222")), Vector(true, false))

  test("a KeePassXC password reaches the program on its standard input only"):
    harnessed(
      keepassxc,
      keepass("password = \"env:HISTMERSION_PLUGIN_SECRET_ZQ_KEEPASS\"\nykman = \"\""),
      Map("HISTMERSION_PLUGIN_SECRET_ZQ_KEEPASS" -> "zq-master")
    ) { harness =>
      assert(holds(harness.resolve(Registry.Id("keepassxc"), reference("Work/Histmersion/Anna's Archive")), "zq-anna"))
      val answers = harness
        .resolveAll(
          Registry.Id("keepassxc"),
          Vector(reference("Work/Histmersion/CORE"), reference("Work/Histmersion/CORE#UserName"))
        )
        .fold(problems => fail(problems.toString), identity)
      assert(answers.forall((_, answer) => answer.isRight), answers.toString)
    }

  test("a database that does not unlock is refused, and a reference that could be an option is invalid"):
    harnessed(
      keepassxc,
      written(s"cli = \"${fake("keepassxc-cli")}\"\ndatabase = \"/zq/kp2db.kdbx\"\nykman = \"\""),
      Map.empty
    ) { harness =>
      val answer = harness.resolve(Registry.Id("keepassxc"), reference("Work/Histmersion/CORE"))
      assert(refused(answer), answer.toString)
      assertEquals(
        failure(harness.resolve(Registry.Id("keepassxc"), reference("--help"))),
        Some(keepassxc -> Plugin.Failure.Invalid(Plugin.Failure.Field("reference")))
      )
    }

  test("1Password reads an op:// reference with the service-account token in the program's environment only"):
    harnessed(
      onePassword,
      written(s"cli = \"${fake("op")}\"\nservice-account-token = \"env:HISTMERSION_PLUGIN_SECRET_ZQ_OP\""),
      Map("HISTMERSION_PLUGIN_SECRET_ZQ_OP" -> "zq-op-token")
    ) { harness =>
      assert(holds(harness.resolve(Registry.Id("1password"), reference("Private/Portal/password")), "zq-portal"))
      assertEquals(
        failure(harness.resolve(Registry.Id("1password"), reference("op://Private/None/password"))),
        Some(onePassword -> Plugin.Failure.NotFound)
      )
    }
    harnessed(onePassword, written(s"cli = \"${fake("op")}\""), Map.empty) { harness =>
      val answer = harness.resolve(Registry.Id("1password"), reference("Private/Portal/password"))
      assert(refused(answer), answer.toString)
    }

  test("Bitwarden reads an item's field with the session in the program's environment only"):
    harnessed(
      bitwarden,
      written(s"cli = \"${fake("bw")}\"\nsession = \"env:HISTMERSION_PLUGIN_SECRET_ZQ_BW\""),
      Map("HISTMERSION_PLUGIN_SECRET_ZQ_BW" -> "zq-bw-session")
    ) { harness =>
      assert(holds(harness.resolve(Registry.Id("bitwarden"), reference("Portal")), "zq-bw-portal"))
      assert(holds(harness.resolve(Registry.Id("bitwarden"), reference("Portal#username")), "zq-bw-user"))
      assertEquals(
        failure(harness.resolve(Registry.Id("bitwarden"), reference("Nothing"))),
        Some(bitwarden -> Plugin.Failure.NotFound)
      )
    }
    harnessed(bitwarden, written(s"cli = \"${fake("bw")}\""), Map.empty) { harness =>
      val answer = harness.resolve(Registry.Id("bitwarden"), reference("Portal"))
      assert(refused(answer), answer.toString)
    }

  test("an env reference outside the plugin secret prefix is refused, so a vault cannot read the server's secrets"):
    val status = PluginHarness.run(
      bitwarden,
      written(s"cli = \"${fake("bw")}\"\nsession = \"env:HISTMERSION_DB_PASSWORD\""),
      HttpMode.offline,
      site(Map("HISTMERSION_DB_PASSWORD" -> "zq-db"))
    )(harness => harness.status)
    assert(status.exists(_ != PluginSet.Status.Registered), status.toString)

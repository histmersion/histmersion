package com.histmersion
package util.plugins

import domain.kernel.entity.IdSource
import domain.kernel.problem.Fault
import kernel.Secret
import plugin.api.{Credential, Log, Plugin, Registry, SecretVault, Settings, SourceFetcher}
import util.http.Http as Outbound
import util.nonempty.NonEmptyVector
import util.plugins.guard.{Guarded, HostDownload, PluginCall}
import util.process.Processes as Launcher
import util.runtime.Graph

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class PluginHostSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC)
  private val vaultPlugin = Plugin.Info.Id("zq-vault-plugin")
  private val keyed = Plugin.Info.Id("zq-keyed")
  private val throws = Plugin.Info.Id("zq-throws")

  private def silent: Log = new Log:
    def info(line: Log.Line): Unit = ()
    def warn(line: Log.Line): Unit = ()

  private def host(journal: ProviderCalled.Journal): (Guarded, PluginHost^) =
    val guarded = Guarded(Duration.ofSeconds(5L), clock, journal)
    val offline = Outbound.scripted(_ => Left(NonEmptyVector.one(Graph.Problem.Closed)))
    val idle = Launcher.scripted((_, _) => Left(NonEmptyVector.one(Graph.Problem.Closed)))
    (guarded, PluginHost(guarded, _ => silent, offline, idle, IdSource.counting(clock.instant())))

  private def keyedWith(vault: Registry.Id): ProbeConfiguration.Written =
    ProbeConfiguration.Written.on(
      Settings.Key("api-key") -> PluginSet.Reference.Revealed(Secret(SecretVault.Revealed("zq-literal"))),
      Settings.Key("vault-key") -> PluginSet.Reference.Vault(vault, SecretVault.Reference("entry"))
    )

  private def everything(keyedBlock: ProbeConfiguration.Written): ProbeConfiguration =
    ProbeConfiguration(
      Vector.empty,
      Map(
        vaultPlugin -> ProbeConfiguration.Written.on(),
        keyed -> keyedBlock,
        throws -> ProbeConfiguration.Written.on()
      )
    )

  private def holds(set: PluginSet, setting: Credential.Setting, expected: SecretVault.Revealed): Boolean =
    set.credential(keyed, setting).exists(_.verifies(expected)(_ == _))

  test("an ungranted collection registry refuses registration and discards earlier contributions"):
    val (guarded, plugins) = host(ProviderCalled.Journal.none)
    val set = plugins.generation(
      guarded.discover(getClass.getClassLoader),
      ProbeConfiguration(
        Vector.empty,
        Map(vaultPlugin -> ProbeConfiguration.Written.on()),
        Vector(Grants.Extension.SecretVaults, Grants.Extension.SourceFetchers)
      ),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    assertEquals(set.collections, Vector.empty)
    assertEquals(set.vaults, Vector.empty)
    assertEquals(set.fetchers, Vector.empty)
    assertEquals(
      set.status(vaultPlugin),
      Some(
        PluginSet.Status.Failed(
          NonEmptyVector.one(
            PluginCall.Problem.Failed(vaultPlugin, Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
          )
        )
      )
    )

  test("a targeted reload disables a collection without changing the frozen earlier generation"):
    val (guarded, plugins) = host(ProviderCalled.Journal.none)
    val discovered = guarded.discover(getClass.getClassLoader)
    val first = plugins.generation(
      discovered,
      ProbeConfiguration(Vector.empty, Map(vaultPlugin -> ProbeConfiguration.Written.on())),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    val second = plugins.generation(
      discovered,
      ProbeConfiguration(Vector.empty, Map.empty),
      first,
      PluginSet.Rebuild.Only(Set(vaultPlugin))
    )
    assertEquals(first.collections.map(_.id), Vector(Registry.Id("zq-collection")))
    assertEquals(second.collections, Vector.empty)
    assertEquals(second.status(vaultPlugin), Some(PluginSet.Status.Disabled))

  test("a settings block naming no discovered plugin is one note, and the discovered plugins register as before"):
    val (guarded, plugins) = host(ProviderCalled.Journal.none)
    val formerIndex = Plugin.Info.Id("oa-index")
    val set = plugins.generation(
      guarded.discover(getClass.getClassLoader),
      ProbeConfiguration(
        Vector.empty,
        Map(vaultPlugin -> ProbeConfiguration.Written.on(), formerIndex -> ProbeConfiguration.Written.off)
      ),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    assertEquals(
      set.notes.collect { case note: PluginSet.Problem.UnclaimedSettings => note },
      Vector(
        PluginSet.Problem.UnclaimedSettings(formerIndex)
      )
    )
    assertEquals(set.status(vaultPlugin), Some(PluginSet.Status.Registered))
    assertEquals(set.status(formerIndex), None)

  test("discovery finds every provider and reports the one that cannot load"):
    val (guarded, _) = host(ProviderCalled.Journal.none)
    val discovered = guarded.discover(getClass.getClassLoader)
    assertEquals(discovered.found.map(_.info.id), Vector(vaultPlugin, keyed, throws))
    assertEquals(
      discovered.problems.collect { case PluginSet.Problem.Unloadable(Fault(failure, _, _)) => failure },
      Vector(Fault.Failure("java.util.ServiceConfigurationError"))
    )

  test("enabled plugins register in order; a credential resolves from a literal and through a vault"):
    val (guarded, plugins) = host(ProviderCalled.Journal.none)
    val set = plugins.generation(
      guarded.discover(getClass.getClassLoader),
      everything(keyedWith(Registry.Id("zq-vault"))),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    assertEquals(set.registered, Vector(keyed, vaultPlugin))
    assertEquals(set.collections.map(_.id), Vector(Registry.Id("zq-keyed-collection"), Registry.Id("zq-collection")))
    assertEquals(set.vaults.map(vault => vault.plugin -> vault.id), Vector(vaultPlugin -> Registry.Id("zq-vault")))
    assert(holds(set, Credential.Setting("api-key"), SecretVault.Revealed("zq-literal")))
    assert(holds(set, Credential.Setting("vault-key"), SecretVault.Revealed("zq-from-vault")))
    assertEquals(
      set.status(throws).map(statusOutcome),
      Some(Vector("Threw"))
    )

  test("every reference naming a vault is asked in one call, once all plugins registered"):
    val journal = ProviderCalled.Journal.Kept()
    val (guarded, plugins) = host(journal)
    val set = plugins.generation(
      guarded.discover(getClass.getClassLoader),
      everything(
        ProbeConfiguration.Written.on(
          Settings
            .Key("api-key") -> PluginSet.Reference.Vault(Registry.Id("zq-vault"), SecretVault.Reference("second")),
          Settings
            .Key("vault-key") -> PluginSet.Reference.Vault(Registry.Id("zq-vault"), SecretVault.Reference("entry"))
        )
      ),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    assert(holds(set, Credential.Setting("api-key"), SecretVault.Revealed("zq-second")))
    assert(holds(set, Credential.Setting("vault-key"), SecretVault.Revealed("zq-from-vault")))
    assertEquals(journal.all.count(_.operation == ProviderCalled.Operation.resolve), 1)

  test("a vault asked for several references answers each, a missing one alone failing its plugin"):
    val (guarded, plugins) = host(ProviderCalled.Journal.none)
    val set = plugins.generation(
      guarded.discover(getClass.getClassLoader),
      everything(
        ProbeConfiguration.Written.on(
          Settings.Key("api-key") -> PluginSet.Reference.Vault(Registry.Id("zq-vault"), SecretVault.Reference("gone")),
          Settings
            .Key("vault-key") -> PluginSet.Reference.Vault(Registry.Id("zq-vault"), SecretVault.Reference("entry"))
        )
      ),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    assertEquals(
      set.status(keyed),
      Some(PluginSet.Status.Failed(NonEmptyVector.one(PluginCall.Problem.Failed(vaultPlugin, Plugin.Failure.NotFound))))
    )
    assertEquals(set.status(vaultPlugin), Some(PluginSet.Status.Registered))

  test("a credential naming no registered vault fails its plugin; a disabled plugin is not called"):
    val journal = ProviderCalled.Journal.Kept()
    val (guarded, plugins) = host(journal)
    val configuration = ProbeConfiguration(
      Vector.empty,
      Map(vaultPlugin -> ProbeConfiguration.Written.off, keyed -> keyedWith(Registry.Id("zq-nowhere")))
    )
    val set = plugins.generation(
      guarded.discover(getClass.getClassLoader),
      configuration,
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    assertEquals(set.status(vaultPlugin), Some(PluginSet.Status.Disabled))
    assertEquals(
      set.status(keyed),
      Some(
        PluginSet.Status.Failed(
          NonEmptyVector.one(PluginSet.Problem.NoVault(keyed, Settings.Key("vault-key"), Registry.Id("zq-nowhere")))
        )
      )
    )
    assertEquals(set.credential(keyed, Credential.Setting("api-key")).isDefined, false)
    assertEquals(set.collections, Vector.empty)
    assertEquals(
      journal.all.filter(_.operation == ProviderCalled.Operation.register).map(_.plugin),
      Vector(keyed)
    )

  test("a rebuild of one plugin carries the others, their contributions and credentials, without calling them"):
    val journal = ProviderCalled.Journal.Kept()
    val (guarded, plugins) = host(journal)
    val discovered = guarded.discover(getClass.getClassLoader)
    val first = plugins.generation(
      discovered,
      everything(keyedWith(Registry.Id("zq-vault"))),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    val before = journal.all.size
    val second = plugins.generation(
      discovered,
      everything(keyedWith(Registry.Id("zq-vault"))),
      first,
      PluginSet.Rebuild.Only(Set(keyed))
    )
    assertEquals(
      journal.all.drop(before).filter(_.operation == ProviderCalled.Operation.register).map(_.plugin),
      Vector(keyed)
    )
    assertEquals(second.registered, Vector(keyed, vaultPlugin))
    assertEquals(second.collections.map(_.id), Vector(Registry.Id("zq-keyed-collection"), Registry.Id("zq-collection")))
    assert(second.collections.lastOption.exists(contribution => first.collections.contains(contribution)))
    assertEquals(second.vaults.map(_.id), Vector(Registry.Id("zq-vault")))
    assertEquals(second.fetchers.map(_.id), Vector(Registry.Id("zq-fetcher")))
    assertEquals(
      second.fetchers.headOption.map(fetcher =>
        guarded.completed(
          fetcher,
          SourceFetcher.Work(None, None, None, None, None, None, None, Vector.empty, None),
          FetchContext(silent),
          HostDownload(Outbound.scripted(_ => Left(NonEmptyVector.one(Graph.Problem.Closed))), CopyLimit(1024L))
        )
      ),
      Some(Right(SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)))
    )
    assert(holds(second, Credential.Setting("vault-key"), SecretVault.Revealed("zq-from-vault")))

  test("an unknown key in a plugin's block refuses the plugin, naming it; the order's plugins register first"):
    val (guarded, plugins) = host(ProviderCalled.Journal.none)
    val configuration = ProbeConfiguration(
      Vector(vaultPlugin),
      Map(
        vaultPlugin -> ProbeConfiguration.Written(
          on = true,
          references = Map.empty,
          unknown = Vector(Settings.Key("brust"))
        ),
        keyed -> keyedWith(Registry.Id("zq-vault"))
      )
    )
    val set = plugins.generation(
      guarded.discover(getClass.getClassLoader),
      configuration,
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    assertEquals(set.plugins.map(_.info.id), Vector(vaultPlugin, keyed, throws))
    assertEquals(
      set.status(vaultPlugin),
      Some(
        PluginSet.Status.Failed(
          NonEmptyVector.one(PluginSet.Problem.UnknownSetting(vaultPlugin, Settings.Key("brust")))
        )
      )
    )

  private def statusOutcome(status: PluginSet.Status): Vector[String] = status match
    case PluginSet.Status.Failed(problems) =>
      problems.toVector.collect { case PluginCall.Problem.Threw(_, _) => "Threw" }
    case PluginSet.Status.Registered | PluginSet.Status.Disabled => Vector.empty

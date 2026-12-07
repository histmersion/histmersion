package com.histmersion.util.plugins

import com.histmersion.domain.kernel.problem.Outcome
import com.histmersion.plugin.api.{
  CatalogueQuery,
  EventCatalogue,
  Http,
  Log,
  Plugin,
  Registry,
  SecretVault,
  Settings,
  Year
}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.http.{Http as Outbound, Response, Status}
import com.histmersion.util.plugins.guard.{Guarded, PluginCall}
import com.histmersion.util.plugins.guard.probe.CatalogueProbe
import com.histmersion.util.process.Processes
import com.histmersion.util.storage.Content
import java.time.{Clock, Duration, Instant, ZoneOffset}
import munit.FunSuite

final class CatalogueHostSuite extends FunSuite:
  private val id = Plugin.Info.Id("fixture-catalogue")
  private val clock = Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC)
  private val extensions: Vector[Grants.Extension] =
    Vector(Grants.Extension.EventCatalogues, Grants.Extension.GazetteerSources)
  private def configuration(grants: Vector[Grants.Extension]): ProbeConfiguration =
    ProbeConfiguration(Vector.empty, Map(id -> ProbeConfiguration.Written.on()), grants)

  private def host: (Guarded, PluginHost^) =
    val guarded = Guarded(Duration.ofSeconds(5L), clock, ProviderCalled.Journal.none)
    val log = new Log:
      def info(line: Log.Line): Unit = ()
      def warn(line: Log.Line): Unit = ()
    val wire = Outbound.scripted(_ => Right(Response(Status(200), Vector.empty, Content.utf8("{}"))))
    (guarded, PluginHost(guarded, _ => log, wire, Processes.launching(Map.empty)))

  private def discovered(mode: CatalogueProbe.Mode): Guarded.Discovered =
    val plugin = CatalogueProbe(id, mode)
    Guarded.Discovered(getClass.getClassLoader, Vector(Guarded.Found(plugin, plugin.info)), Vector.empty)

  private def client: Http = new Http:
    def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] = Left(
      Plugin.Failure.Unreachable
    )

  test("both grants are required and a later refusal withdraws the whole registration"):
    val (_, plugins) = host
    Vector(Vector.empty, Vector(Grants.Extension.EventCatalogues), Vector(Grants.Extension.GazetteerSources)).foreach {
      grants =>
        val set = plugins.generation(
          discovered(CatalogueProbe.Mode.Register),
          configuration(grants),
          PluginSet.empty,
          PluginSet.Rebuild.Everything
        )
        assertEquals(set.catalogues, Vector.empty)
        assertEquals(set.gazetteers, Vector.empty)
        assertEquals(
          set.status(id),
          Some(
            PluginSet.Status.Failed(
              NonEmptyVector.one(
                PluginCall.Problem.Failed(id, Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
              )
            )
          )
        )
    }
    val failed = plugins.generation(
      discovered(CatalogueProbe.Mode.Fail),
      configuration(extensions),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    assertEquals(failed.catalogues, Vector.empty)
    assertEquals(failed.gazetteers, Vector.empty)

  test("a missing credential withdraws both staged kinds"):
    val (_, plugins) = host
    val config = ProbeConfiguration(
      Vector.empty,
      Map(
        id -> ProbeConfiguration.Written.on(
          Settings.Key("vault-key") -> PluginSet.Reference.Vault(Registry.Id("absent"), SecretVault.Reference("entry"))
        )
      ),
      extensions
    )
    val set = plugins.generation(
      discovered(CatalogueProbe.Mode.Credential),
      config,
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    assertEquals(set.registered, Vector.empty)
    assertEquals(set.catalogues, Vector.empty)
    assertEquals(set.gazetteers, Vector.empty)

  test("targeted reload carries retained generations and disabling removes only the new generation"):
    val (guarded, plugins) = host
    val found = discovered(CatalogueProbe.Mode.Register)
    val first = plugins.generation(found, configuration(extensions), PluginSet.empty, PluginSet.Rebuild.Everything)
    val carried =
      plugins.generation(found, configuration(extensions), first, PluginSet.Rebuild.Only(Set(Plugin.Info.Id("other"))))
    assertEquals(carried.catalogues, first.catalogues)
    assertEquals(carried.gazetteers, first.gazetteers)
    val disabled = plugins.generation(
      found,
      ProbeConfiguration(Vector.empty, Map.empty, extensions),
      carried,
      PluginSet.Rebuild.Only(Set(id))
    )
    assertEquals(disabled.catalogues, Vector.empty)
    assertEquals(disabled.gazetteers, Vector.empty)
    assertEquals(
      first.catalogues.headOption.map(events =>
        guarded
          .catalogue(events)
          .read(EventCatalogue.ReadPart("one"), CatalogueQuery(None, Year(2026)), client)
          .map(_.events)
      ),
      Some(Right(Vector.empty))
    )
    assertEquals(
      first.gazetteers.headOption.map(places => guarded.gazetteer(places).fetch(client)),
      Some(Right(Vector.empty))
    )
    assertEquals(
      first.catalogues.headOption.map(events =>
        guarded.catalogue(events).parts(CatalogueQuery(Some(Year(2027)), Year(2026))).left.map(_.head.outcome)
      ),
      Some(Left(Outcome.Usage))
    )

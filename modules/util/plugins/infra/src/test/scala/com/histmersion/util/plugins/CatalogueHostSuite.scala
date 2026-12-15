package com.histmersion
package util.plugins

import domain.kernel.entity.IdSource
import domain.kernel.problem.Outcome
import plugin.api.{CatalogueQuery, EventCatalogue, Http, Log, Plugin, Registry, SecretVault, Settings, Year}
import plugin.api.{SiteTypeRefiner, WikidataId}
import util.http.{Http as Outbound, Response, Status}
import util.nonempty.NonEmptyVector
import util.plugins.guard.{Guarded, PluginCall}
import util.plugins.guard.probe.{CatalogueProbe, RefinementProbe}
import util.process.Processes
import util.storage.Content

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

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
    (guarded, PluginHost(guarded, _ => log, wire, Processes.launching(Map.empty), IdSource.counting(clock.instant())))

  private def discovered(mode: CatalogueProbe.Mode): Guarded.Discovered =
    val plugin = CatalogueProbe(id, mode)
    Guarded.Discovered(getClass.getClassLoader, Vector(Guarded.Found(plugin, plugin.info)), Vector.empty)

  private def client: Http = new Http:
    def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] = Left(
      Plugin.Failure.Unreachable
    )

  test("refiner grants, reserved names and failed registration are enforced"):
    val (_, plugins) = host
    val attempts: Vector[(Registry.Id, RefinementProbe.Mode, Grants.Lent)] = Vector(
      (Registry.Id("fixture-refiner"), RefinementProbe.Mode.Register, Grants.Lent.Withheld),
      (Registry.Id("wikidata"), RefinementProbe.Mode.Register, Grants.Lent.Granted),
      (Registry.Id("fixture-refiner"), RefinementProbe.Mode.Fail, Grants.Lent.Granted)
    )
    attempts.foreach { (name, mode, admitted) =>
      val grants = if admitted == Grants.Lent.Granted then Vector(Grants.Extension.SiteTypeRefiners) else Vector.empty
      val probe = RefinementProbe(id, name, mode)
      val found = Guarded.Discovered(getClass.getClassLoader, Vector(Guarded.Found(probe, probe.info)), Vector.empty)
      val set = plugins.generation(found, configuration(grants), PluginSet.empty, PluginSet.Rebuild.Everything)
      assertEquals(set.registered, Vector.empty)
      assertEquals(set.refiners, Vector.empty)
    }

  test("refiners retain their contribution across targeted rebuilds and withdraw when disabled"):
    val (_, plugins) = host
    val probe = RefinementProbe(id, Registry.Id("fixture-refiner"), RefinementProbe.Mode.Register)
    val found = Guarded.Discovered(getClass.getClassLoader, Vector(Guarded.Found(probe, probe.info)), Vector.empty)
    val grants: Vector[Grants.Extension] = Vector(Grants.Extension.SiteTypeRefiners)
    val first = plugins.generation(found, configuration(grants), PluginSet.empty, PluginSet.Rebuild.Everything)
    assertEquals(first.refiners.size, 1)
    val carried = plugins.generation(found, configuration(grants), first, PluginSet.Rebuild.Only(Set.empty))
    assert(carried.refiners.headOption.get.eq(first.refiners.headOption.get))
    val disabled = ProbeConfiguration(Vector.empty, Map(id -> ProbeConfiguration.Written.off), grants)
    assertEquals(plugins.generation(found, disabled, carried, PluginSet.Rebuild.Only(Set(id))).refiners, Vector.empty)

  test("the refinement guard refuses duplicate and unrequested item answers"):
    val (guarded, plugins) = host
    Vector(RefinementProbe.Mode.Extra, RefinementProbe.Mode.Duplicate).foreach { mode =>
      val probe = RefinementProbe(id, Registry.Id("fixture-refiner"), mode)
      val found = Guarded.Discovered(getClass.getClassLoader, Vector(Guarded.Found(probe, probe.info)), Vector.empty)
      val set = plugins.generation(
        found,
        configuration(Vector(Grants.Extension.SiteTypeRefiners)),
        PluginSet.empty,
        PluginSet.Rebuild.Everything
      )
      val result =
        guarded.refine(set.refiners.headOption.get, Vector(SiteTypeRefiner.Site(WikidataId("Q1"), None)), client)
      assert(result.isLeft, result.toString)
    }

  test("the refinement guard refuses malformed and duplicate input item ids"):
    val (guarded, plugins) = host
    val probe = RefinementProbe(id, Registry.Id("fixture-refiner"), RefinementProbe.Mode.Register)
    val found = Guarded.Discovered(getClass.getClassLoader, Vector(Guarded.Found(probe, probe.info)), Vector.empty)
    val set = plugins.generation(
      found,
      configuration(Vector(Grants.Extension.SiteTypeRefiners)),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    val contribution = set.refiners.headOption.get
    assert(guarded.refine(contribution, Vector(SiteTypeRefiner.Site(WikidataId("bad"), None)), client).isLeft)
    assert(
      guarded
        .refine(
          contribution,
          Vector(
            SiteTypeRefiner.Site(WikidataId("Q1"), None),
            SiteTypeRefiner.Site(WikidataId("Q1"), None)
          ),
          client
        )
        .isLeft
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

  test("external catalogues and gazetteers cannot take reserved names, aliases or blank ids"):
    val (_, plugins) = host
    val events = Vector("gvp", "noaa", "wikidata", "smithsonian", "volcano", "ncei", "wd", "", " ", "Bad Name")
    val places =
      Vector("cliopatria", "awmc", "chronontology", "land", "periodo", "geonames", "wikidata", "lpf", "tgn", "", " ")
    val attempts = events.map(name => (Registry.Id.of(name), Registry.Id("fixture-places"))) ++
      places.map(name => (Registry.Id("fixture-events"), Registry.Id.of(name)))
    attempts.foreach { (eventId, placeId) =>
      val probe = CatalogueProbe(id, CatalogueProbe.Mode.Register, catalogue = eventId, gazetteer = placeId)
      val found = Guarded.Discovered(getClass.getClassLoader, Vector(Guarded.Found(probe, probe.info)), Vector.empty)
      val set = plugins.generation(found, configuration(extensions), PluginSet.empty, PluginSet.Rebuild.Everything)
      assertEquals(set.registered, Vector.empty, s"$eventId / $placeId")
      assertEquals(set.catalogues, Vector.empty)
      assertEquals(set.gazetteers, Vector.empty)
    }

  test("reserved identities belong only to trusted host contributions, even with disabled providers"):
    val (_, plugins) = host
    val probe = CatalogueProbe(
      Plugin.Info.Id("events-gvp"),
      CatalogueProbe.Mode.Register,
      Registry.Id("gvp"),
      Registry.Id("awmc")
    )
    val impostor = Guarded.Discovered(getClass.getClassLoader, Vector(Guarded.Found(probe, probe.info)), Vector.empty)
    val config = ProbeConfiguration(Vector.empty, Map(probe.info.id -> ProbeConfiguration.Written.on()), extensions)
    assertEquals(
      plugins.generation(impostor, config, PluginSet.empty, PluginSet.Rebuild.Everything).registered,
      Vector.empty
    )
    val trusted = Guarded.Discovered(
      getClass.getClassLoader,
      Vector(Guarded.Found(probe, probe.info, Staged.Ownership.Host)),
      Vector.empty
    )
    val set = plugins.generation(trusted, config, PluginSet.empty, PluginSet.Rebuild.Everything)
    assertEquals(set.catalogues.map(_.id), Vector(Registry.Id("gvp")))
    assertEquals(set.gazetteers.map(_.id), Vector(Registry.Id("awmc")))
    val disabled = plugins.generation(
      trusted,
      ProbeConfiguration(Vector.empty, Map.empty, extensions),
      set,
      PluginSet.Rebuild.Everything
    )
    val external = CatalogueProbe(id, CatalogueProbe.Mode.Register, Registry.Id("gvp"), Registry.Id("awmc"))
    val retry =
      Guarded.Discovered(getClass.getClassLoader, Vector(Guarded.Found(external, external.info)), Vector.empty)
    assertEquals(
      plugins.generation(retry, configuration(extensions), disabled, PluginSet.Rebuild.Everything).registered,
      Vector.empty
    )

  test("retained registries refuse additions from later catalogue and gazetteer calls"):
    val (guarded, plugins) = host
    val set = plugins.generation(
      discovered(CatalogueProbe.Mode.Late),
      configuration(extensions),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    val refused = Left(
      NonEmptyVector.one(
        PluginCall.Problem.Failed(id, Plugin.Failure.Refused(Plugin.Failure.Reason("registration-over")))
      )
    )
    assertEquals(
      set.catalogues.headOption.map(c =>
        guarded.catalogue(c).read(EventCatalogue.ReadPart("one"), CatalogueQuery(None, Year(2026)), client)
      ),
      Some(refused)
    )
    assertEquals(set.gazetteers.headOption.map(g => guarded.gazetteer(g).fetch(client)), Some(refused))

  test("credential failure releases both contribution names for the next plugin"):
    val (_, plugins) = host
    val other = Plugin.Info.Id("fixture-second")
    val first = CatalogueProbe(id, CatalogueProbe.Mode.Credential)
    val second = CatalogueProbe(other, CatalogueProbe.Mode.Register)
    val found = Guarded.Discovered(
      getClass.getClassLoader,
      Vector(first, second).map(p => Guarded.Found(p, p.info)),
      Vector.empty
    )
    val config = ProbeConfiguration(
      Vector(id, other),
      Map(
        id -> ProbeConfiguration.Written.on(
          Settings.Key("vault-key") -> PluginSet.Reference.Vault(Registry.Id("absent"), SecretVault.Reference("entry"))
        ),
        other -> ProbeConfiguration.Written.on()
      ),
      extensions
    )
    val set = plugins.generation(found, config, PluginSet.empty, PluginSet.Rebuild.Everything)
    assertEquals(set.registered, Vector(other))
    assertEquals(set.catalogues.map(c => c.plugin -> c.id), Vector(other -> Registry.Id("fixture-events")))
    assertEquals(set.gazetteers.map(g => g.plugin -> g.id), Vector(other -> Registry.Id("fixture-places")))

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

package com.histmersion
package util.plugins

import domain.kernel.entity.IdSource
import domain.kernel.problem.Outcome
import plugin.api.{Http, Log, MediaEvent, MediaPlace, Plugin, Registry, SecretVault, Settings}
import util.http.{Http as Outbound, Response, Status}
import util.plugins.guard.Guarded
import util.plugins.guard.probe.MediaProbe
import util.process.Processes
import util.storage.Content

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class MediaHostSuite extends FunSuite:
  private val id = Plugin.Info.Id("fixture-media")
  private val name = Registry.Id("fixture")
  private val clock = Clock.fixed(Instant.parse("2026-12-14T06:00:00Z"), ZoneOffset.UTC)
  private val place = MediaPlace(MediaPlace.Id("one"), MediaPlace.Label("Crafted"))
  private def configuration(enabled: Boolean, granted: Boolean): ProbeConfiguration =
    ProbeConfiguration(
      Vector.empty,
      Map(id -> (if enabled then ProbeConfiguration.Written.on() else ProbeConfiguration.Written.off)),
      if granted then Vector(Grants.Extension.MediaCollections) else Vector.empty
    )
  private def found(
      mode: MediaProbe.Mode = MediaProbe.Mode.Register,
      registry: Registry.Id = name,
      label: String = "first"
  ): Guarded.Discovered =
    val plugin = MediaProbe(id, registry, mode, label)
    Guarded.Discovered(getClass.getClassLoader, Vector(Guarded.Found(plugin, plugin.info)), Vector.empty)
  private def host: (Guarded, PluginHost^) =
    val guard = Guarded(Duration.ofMillis(200), clock, ProviderCalled.Journal.none)
    val log = new Log:
      def info(line: Log.Line): Unit = ()
      def warn(line: Log.Line): Unit = ()
    val http = Outbound.scripted(_ => Right(Response(Status(200), Vector.empty, Content.utf8("{}"))))
    (guard, PluginHost(guard, _ => log, http, Processes.launching(Map.empty), IdSource.counting(clock.instant())))
  private def client: Http = new Http:
    def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] = Left(
      Plugin.Failure.Unreachable
    )

  test("withheld grants, reserved ids and registration failures publish no media"):
    val (_, plugins) = host
    Vector(
      (found(), configuration(enabled = true, granted = false)),
      (found(registry = Registry.Id("wikidata")), configuration(enabled = true, granted = true)),
      (found(MediaProbe.Mode.Fail), configuration(enabled = true, granted = true)),
      (found(MediaProbe.Mode.Duplicate), configuration(enabled = true, granted = true))
    ).foreach { (discovered, config) =>
      val set = plugins.generation(discovered, config, PluginSet.empty, PluginSet.Rebuild.Everything)
      assertEquals(set.registered, Vector.empty)
      assertEquals(set.media, Vector.empty)
    }

  test("an unresolved credential withdraws staged media"):
    val (_, plugins) = host
    val config = ProbeConfiguration(
      Vector.empty,
      Map(
        id -> ProbeConfiguration.Written.on(
          Settings.Key("api-key") -> PluginSet.Reference.Vault(Registry.Id("absent"), SecretVault.Reference("entry"))
        )
      ),
      Vector(Grants.Extension.MediaCollections)
    )
    val set = plugins.generation(found(), config, PluginSet.empty, PluginSet.Rebuild.Everything)
    assertEquals(set.registered, Vector.empty)
    assertEquals(set.media, Vector.empty)

  test("targeted reload keeps old generations callable and disabled generations withdraw contributions"):
    val (_, plugins) = host
    val first = plugins.generation(
      found(),
      configuration(enabled = true, granted = true),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    val carried = plugins.generation(
      found(label = "second"),
      configuration(enabled = true, granted = true),
      first,
      PluginSet.Rebuild.Only(Set.empty)
    )
    assert(carried.media.head.eq(first.media.head))
    val rebuilt = plugins.generation(
      found(label = "second"),
      configuration(enabled = true, granted = true),
      carried,
      PluginSet.Rebuild.Only(Set(id))
    )
    val calls = Guarded(Duration.ofSeconds(5), clock, ProviderCalled.Journal.none)
    assertEquals(calls.media(first.media.head).describe.map(_.title.plain), Right("first"))
    assertEquals(calls.media(rebuilt.media.head).describe.map(_.title.plain), Right("second"))
    assertEquals(calls.media(first.media.head).search(place, client).map(_.size), Right(2))
    assertEquals(
      plugins
        .generation(found(), configuration(enabled = false, granted = true), rebuilt, PluginSet.Rebuild.Only(Set(id)))
        .media,
      Vector.empty
    )

  test("metadata exceptions and call overruns stay inside the guard"):
    val (guard, plugins) = host
    val broken =
      plugins.generation(
        found(MediaProbe.Mode.Throw),
        configuration(enabled = true, granted = true),
        PluginSet.empty,
        PluginSet.Rebuild.Everything
      )
    assertEquals(guard.media(broken.media.head).describe.left.map(_.head.outcome), Left(Outcome.Fault))
    val blocked =
      plugins.generation(
        found(MediaProbe.Mode.Block),
        configuration(enabled = true, granted = true),
        PluginSet.empty,
        PluginSet.Rebuild.Everything
      )
    assertEquals(
      guard.media(blocked.media.head).search(place, client).left.map(_.head.outcome),
      Left(Outcome.Unavailable)
    )

  test("every media member uses the guard and duplicate target inputs are refused"):
    val (_, plugins) = host
    val set = plugins.generation(
      found(),
      configuration(enabled = true, granted = true),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    val journal = ProviderCalled.Journal.Kept()
    val call = Guarded(Duration.ofSeconds(5), clock, journal).media(set.media.head)
    assert(call.describe.isRight)
    assertEquals(call.check, Right(()))
    val items = call.search(place, client).toOption.get
    val item = items.head.toOption.get
    assert(call.searchEvent(MediaEvent(MediaEvent.Id("event"), MediaEvent.Label("Crafted")), client).isRight)
    assert(call.searchTargets(Vector(place), Vector.empty, client).isRight)
    assertEquals(call.complete(item, client), Right(item))
    assertEquals(call.completeAll(Vector(item), client).map(_.items.keySet), Right(Set(item.key)))
    assertEquals(
      call.download(Http.Url("https://unused.example/image"), client).left.map(_.head.outcome),
      Left(Outcome.Unreachable)
    )
    assertEquals(
      journal.all.map(_.operation),
      Vector(
        ProviderCalled.Media.Describe,
        ProviderCalled.Media.Check,
        ProviderCalled.Media.Search,
        ProviderCalled.Media.SearchEvent,
        ProviderCalled.Media.SearchTargets,
        ProviderCalled.Media.Complete,
        ProviderCalled.Media.CompleteAll,
        ProviderCalled.Media.Download
      ).map(ProviderCalled.Operation.media)
    )
    assertEquals(
      call.searchTargets(Vector(place, place), Vector.empty, client).left.map(_.head.outcome),
      Left(Outcome.Usage)
    )

  test("a readiness refusal is returned before search"):
    val (guard, plugins) = host
    val set = plugins.generation(
      found(MediaProbe.Mode.RefuseCheck),
      configuration(enabled = true, granted = true),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )
    assertEquals(guard.media(set.media.head).check.left.map(_.head.outcome), Left(Outcome.Refused))

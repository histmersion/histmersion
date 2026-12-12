package com.histmersion
package server

import config.plugins.PluginHostConfig
import config.settings.Layers
import plugin.api.{Plugin, Registry, SourceFetcher}
import util.http.{Http, Response, Status, Url}
import util.plugins.{CopyLimit, FetchOrder, FetchOutcome, PluginSet, ProviderCalled}
import util.plugins.guard.{Guarded, HostDownload}
import util.runtime.{Graph, Live, Plan}
import util.storage.Content

import munit.FunSuite

import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

import scala.io.Source

final class FirstPartyPluginsSuite extends FunSuite:
  private def reference: String =
    val source = Source.fromResource("reference.conf")
    try source.mkString
    finally source.close()

  private def layers: Layers =
    Layers.of(reference, Layers.UserFile.none, Map.empty).fold(problem => fail(problem.toString), identity)

  private def boot(settings: Layers): PluginBoot =
    val host = PluginHostConfig.settings(settings.resolved).fold(problems => fail(problems.toString), identity)
    PluginBoot(getClass.getClassLoader, host, Map.empty, TestComposition.clock)

  private def plugins(settings: Layers)(using Http^): (Graph[Layers, Http^{}], Live[PluginSet]) =
    val graph = Graph[Layers, Http^{}](settings, TestComposition.clock)
    val live = boot(settings).node(graph).fold(problems => fail(problems.toString), identity)
    (graph, live)

  test("the server's runtime class path registers every first-party fetcher without sending a request"):
    val requests = AtomicReference(Vector.empty[Url])
    given Http = Http.scripted(request =>
      val _ = requests.updateAndGet(_ :+ request.url)
      Right(Response(Status(404), Vector.empty, Content.utf8("")))
    )
    val (_, live) = plugins(layers)
    val set = live.current
    assertEquals(
      set.registered.toSet,
      Set(
        Plugin.Info.Id("arxiv"),
        Plugin.Info.Id("archive-org"),
        Plugin.Info.Id("pmc"),
        Plugin.Info.Id("oa-openalex"),
        Plugin.Info.Id("oa-unpaywall"),
        Plugin.Info.Id("oa-core"),
        Plugin.Info.Id("oa-landing"),
        Plugin.Info.Id("calibre"),
        Plugin.Info.Id("gazetteer-awmc"),
        Plugin.Info.Id("gazetteer-chronontology"),
        Plugin.Info.Id("gazetteer-cliopatria"),
        Plugin.Info.Id("events-gvp"),
        Plugin.Info.Id("events-noaa"),
        Plugin.Info.Id("events-wikidata")
      )
    )
    assertEquals(set.plugins.size, 14)
    assertEquals(
      set.gazetteers.map(_.id).toSet,
      Set(Registry.Id("awmc"), Registry.Id("chronontology"), Registry.Id("cliopatria"))
    )
    assertEquals(set.catalogues.map(_.id).toSet, Set(Registry.Id("gvp"), Registry.Id("noaa"), Registry.Id("wikidata")))
    assertEquals(set.refiners.map(_.id), Vector(Registry.Id("wikidata")))
    assertEquals(set.collections.map(_.id), Vector(Registry.Id("archive-org")))
    assertEquals(
      set.fetchers.map(_.id).toSet,
      Set(
        Registry.Id("arxiv"),
        Registry.Id("archive-org"),
        Registry.Id("pmc"),
        Registry.Id("pmc-text"),
        Registry.Id("openalex"),
        Registry.Id("unpaywall"),
        Registry.Id("core"),
        Registry.Id("landing")
      )
    )
    assertEquals(set.notes, Vector.empty)
    assertEquals(requests.get(), Vector.empty)

  test("the composition retains the hot plugin set and runs a discovered fetcher through the host chain"):
    val requests = AtomicReference(Vector.empty[Url])
    val url = Url("https://arxiv.org/pdf/2101.00001")
    val pdf = Content.utf8("%PDF-1.5\n" + "x" * 2048)
    given Http = Http.scripted(request =>
      val _ = requests.updateAndGet(_ :+ request.url)
      Right(Response(if request.url == url then Status(200) else Status(404), Vector.empty, pdf))
    )
    val initial = layers
    val (graph, live) = plugins(initial)
    val composition = TestComposition(reference, Vector.empty, TestComposition.owner, plugins = live).composition
    val generation = composition.plugins.current
    val guarded = Guarded(Duration.ofSeconds(5L), TestComposition.clock, ProviderCalled.Journal.none)
    val download = HostDownload(summon[Http], CopyLimit(1048576L))
    val outcome = composition
      .fetchChain(guarded, PluginBoot.Logged, download, generation)
      .fetch(
        FetchOrder.of(generation.fetchers, Vector(Registry.Id("arxiv"))),
        SourceFetcher
          .Work(None, Some(SourceFetcher.Work.Arxiv("2101.00001")), None, None, None, None, None, Vector.empty, None),
        FetchOrder.Path.LegalOnly,
        FetchOrder.Unauthorised.Withheld
      )
    outcome match
      case FetchOutcome.Found(by, file, before) =>
        assertEquals(by, Registry.Id("arxiv"))
        assertEquals(file.url, Some(SourceFetcher.File.Url("https://arxiv.org/pdf/2101.00001")))
        assertEquals(before, Vector.empty)
      case FetchOutcome.Missing(answers) => fail(answers.toString)
    assertEquals(requests.get(), Vector(url))

    val disabled = initial
      .withUserText("histmersion.plugins.arxiv.enabled = false")
      .fold(problem => fail(problem.toString), identity)
    assertEquals(
      graph.reload(disabled, Set(Plan.Key("histmersion.plugins.arxiv.enabled")), Duration.ZERO).map(_.rebuilt),
      Right(Vector(PluginBoot.name))
    )
    assertEquals(composition.plugins.current.status(Plugin.Info.Id("arxiv")), Some(PluginSet.Status.Disabled))
    assert(!composition.plugins.current.fetchers.exists(_.id == Registry.Id("arxiv")))
    assertEquals(generation.status(Plugin.Info.Id("arxiv")), Some(PluginSet.Status.Registered))
    assertEquals(requests.get(), Vector(url))

  test("changing one catalogue's host settings rebuilds only its contribution and retains the old generation"):
    given Http = TestComposition.offline
    val initial = layers
    val (graph, live) = plugins(initial)
    val before = live.current
    val revised = initial
      .withUserText("histmersion.events.gvp.window-years = 250")
      .fold(problem => fail(problem.toString), identity)
    assertEquals(
      graph.reload(revised, Set(Plan.Key("histmersion.events.gvp.window-years")), Duration.ZERO).map(_.rebuilt),
      Right(Vector(PluginBoot.name))
    )
    val after = live.current
    before.catalogues.foreach { earlier =>
      val current = after.catalogues.find(_.id == earlier.id).get
      assertEquals(current.eq(earlier), earlier.id != Registry.Id("gvp"))
    }
    before.gazetteers.foreach(earlier => assert(after.gazetteers.find(_.id == earlier.id).get.eq(earlier)))
    before.refiners.foreach(earlier => assert(after.refiners.find(_.id == earlier.id).get.eq(earlier)))
    assertEquals(before.catalogues.size, 3)
    assertEquals(after.catalogues.size, 3)

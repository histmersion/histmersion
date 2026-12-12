package com.histmersion.server

import com.histmersion.config.plugins.PluginHostConfig
import com.histmersion.config.settings.Layers
import com.histmersion.domain.kernel.entity.IdSource
import com.histmersion.util.http.Http
import com.histmersion.util.plugins.PluginSet
import com.histmersion.util.runtime.{Graph, Plan}
import java.time.Duration
import java.net.URL
import java.util.{Collections, Enumeration}
import munit.FunSuite

final class PluginBootSuite extends FunSuite:
  private val reference =
    """histmersion {
      |  plugin-host {
      |    # The budget of one call.
      |    call-seconds = 5
      |  }
      |  plugins {
      |    # The order.
      |    order = []
      |  }
      |  personal {
      |    # How many a list shows.
      |    list-limit = 200
      |  }
      |}
      |""".stripMargin

  private def layers: Layers =
    Layers.of(reference, Layers.UserFile.none, Map.empty).fold(problem => fail(problem.toString), identity)

  private def boot: PluginBoot =
    val empty = new ClassLoader(getClass.getClassLoader):
      override def getResources(name: String): Enumeration[URL] =
        if name == "META-INF/services/com.histmersion.plugin.api.Plugin" then Collections.emptyEnumeration[URL]()
        else super.getResources(name)
    PluginHostConfig
      .settings(layers.resolved)
      .fold(
        problems => fail(problems.toString),
        settings =>
          PluginBoot(
            empty,
            settings,
            Map.empty,
            TestComposition.clock,
            IdSource.counting(TestComposition.clock.instant())
          )
      )

  test("the server's first plugin generation is built from its settings; none on the class path is no failure"):
    given Http = TestComposition.offline
    val set = boot.generation(layers.resolved, PluginSet.empty, PluginSet.Rebuild.Everything)
    assertEquals(set.plugins, Vector.empty)
    assertEquals(set.notes, Vector.empty)

  test("the plugin set is a hot node: a change under the plugins' settings rebuilds it, another key does not"):
    given Http = TestComposition.offline
    val graph = Graph[Layers, Http^{}](layers, TestComposition.clock)
    val plugins = boot.node(graph).fold(problems => fail(problems.toString), identity)
    assertEquals(plugins.current.plugins, Vector.empty)
    assertEquals(
      graph.reload(layers, Set(Plan.Key("histmersion.plugins.zq-probe.enabled")), Duration.ZERO).map(_.rebuilt),
      Right(Vector(PluginBoot.name))
    )
    assertEquals(
      graph.reload(layers, Set(Plan.Key("histmersion.personal.list-limit")), Duration.ZERO).map(_.rebuilt),
      Right(Vector.empty)
    )
    assertEquals(plugins.current.plugins, Vector.empty)

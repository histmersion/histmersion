package com.histmersion.util.plugins

import com.histmersion.plugin.api.Plugin
import munit.FunSuite

final class LineupSuite extends FunSuite:
  private def info(id: Plugin.Info.Id, spi: Plugin.Spi = Plugin.Spi.current): Plugin.Info =
    Plugin.Info(id, Plugin.Info.Version("1.0.0"), spi)

  test("the plugins the order names come first, the rest by id; a listed plugin not installed is noted"):
    val lineup = Lineup.of(
      Vector(info(Plugin.Info.Id("zq-c")), info(Plugin.Info.Id("zq-a")), info(Plugin.Info.Id("zq-b"))),
      Vector(Plugin.Info.Id("zq-b"), Plugin.Info.Id("zq-gone"), Plugin.Info.Id("zq-b")),
      Plugin.Spi.current
    )
    assertEquals(
      lineup.admitted.map(_.id),
      Vector(Plugin.Info.Id("zq-b"), Plugin.Info.Id("zq-a"), Plugin.Info.Id("zq-c"))
    )
    assertEquals(lineup.problems, Vector(PluginSet.Problem.NotInstalled(Plugin.Info.Id("zq-gone"))))

  test("a duplicated id, another SPI generation, a malformed id and a reserved one are refused"):
    val lineup = Lineup.of(
      Vector(
        info(Plugin.Info.Id("zq-twice")),
        info(Plugin.Info.Id("zq-twice")),
        info(Plugin.Info.Id("zq-old"), Plugin.Spi(0)),
        info(Plugin.Info.Id("Zq_Upper")),
        info(Plugin.Info.Id("order")),
        info(Plugin.Info.Id("zq-fine"))
      ),
      Vector.empty,
      Plugin.Spi.current
    )
    assertEquals(lineup.admitted.map(_.id), Vector(Plugin.Info.Id("zq-fine")))
    assertEquals(
      lineup.problems,
      Vector(
        PluginSet.Problem.Duplicate(Plugin.Info.Id("zq-twice")),
        PluginSet.Problem.OtherSpi(Plugin.Info.Id("zq-old"), built = Plugin.Spi(0), host = Plugin.Spi.current),
        PluginSet.Problem.Misnamed(Plugin.Info.Id("Zq_Upper")),
        PluginSet.Problem.Reserved(Plugin.Info.Id("order"))
      )
    )

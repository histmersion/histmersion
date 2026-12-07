package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Plugin, Registry}
import munit.FunSuite

final class StagedSuite extends FunSuite:
  test("additions are staged under the plugin; an id taken earlier in the generation or by itself is refused"):
    val earlier = Vector(Staged.Contribution(Plugin.Info.Id("zq-first"), Registry.Id("zq-taken"), "first"))
    val staged = Staged.over(Plugin.Info.Id("zq-second"), earlier)
    assertEquals(staged.add(Registry.Id("zq-new"), "second"), Right(()))
    assertEquals(
      staged.add(Registry.Id("zq-new"), "again"),
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("id")))
    )
    assertEquals(
      staged.add(Registry.Id("zq-taken"), "second"),
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("id")))
    )
    assertEquals(
      staged.staged.map(contribution => (contribution.plugin, contribution.id)),
      Vector(Plugin.Info.Id("zq-second") -> Registry.Id("zq-new"))
    )

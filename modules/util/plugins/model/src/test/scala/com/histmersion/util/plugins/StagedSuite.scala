package com.histmersion
package util.plugins

import plugin.api.{Plugin, Registry}

import munit.FunSuite

final class StagedSuite extends FunSuite:
  test("extracting contributions closes registration even when the owner discards them"):
    val staged = Staged.over[String](Plugin.Info.Id("zq-owner"), Vector.empty)
    assertEquals(staged.add(Registry.Id("first"), "first"), Right(()))
    assertEquals(staged.staged.map(_.id), Vector(Registry.Id("first")))
    assertEquals(
      staged.add(Registry.Id("late"), "late"),
      Left(Plugin.Failure.Refused(Plugin.Failure.Reason("registration-over")))
    )
    assertEquals(staged.staged, Vector.empty)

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

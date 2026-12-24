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

  test("a third-party plugin may not take a first-party fetcher's id, so stored answers stay unambiguous"):
    val reserved = Vector("archive-org", "unpaywall", "core", "openalex", "landing", "pmc", "pmc-text", "arxiv")
    reserved.foreach { name =>
      assertEquals(
        Staged.Kind.Fetcher.parse(Registry.Id.of(name), Staged.Ownership.External),
        Left(Plugin.Failure.Invalid(Plugin.Failure.Field("id"))),
        name
      )
      assertEquals(Staged.Kind.Fetcher.parse(Registry.Id.of(name), Staged.Ownership.Host), Right(Registry.Id.of(name)))
    }
    assertEquals(Staged.Kind.Fetcher.parse(Registry.Id("doab"), Staged.Ownership.External), Right(Registry.Id("doab")))

  test("every kind's reserved ids are the known first-party contributions of that kind"):
    Staged.Kind.values.foreach { kind =>
      kind.contribution.foreach { contribution =>
        val reserved = KnownContributions.firstParty.reserved(contribution)
        assert(reserved.nonEmpty, kind.toString)
        reserved.foreach(id =>
          assertEquals(
            kind.parse(id, Staged.Ownership.External),
            Left(Plugin.Failure.Invalid(Plugin.Failure.Field("id"))),
            id.plain
          )
        )
      }
    }

  test("the first-party AI providers' and runtimes' names are the host's own: another plugin may not take them"):
    val reserved = Vector("anthropic", "openai", "local", "claude-code", "codex", "opencode")
    reserved.foreach { name =>
      assertEquals(
        Staged.Kind.Ai.parse(Registry.Id.of(name), Staged.Ownership.External),
        Left(Plugin.Failure.Invalid(Plugin.Failure.Field("id"))),
        name
      )
      assertEquals(Staged.Kind.Ai.parse(Registry.Id.of(name), Staged.Ownership.Host), Right(Registry.Id.of(name)))
    }
    assertEquals(
      Staged.Kind.Ai.parse(Registry.Id("zq-model"), Staged.Ownership.External),
      Right(Registry.Id("zq-model"))
    )

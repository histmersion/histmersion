package com.histmersion
package server

import domain.automation.agents.AgentRole
import domain.automation.models.{Allowance, Chain, ModelSettings, ModelSettingsService}
import domain.kernel.problem.Problems

import munit.FunSuite

abstract class ModelSettingsServiceContract extends FunSuite:
  protected def withSettings[A](use: ModelSettingsService => A): A

  private def written[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private val sonnetThenQwen = written(Chain.Spec.chain(Chain.Spec("claude-code:sonnet > local:qwen2.5-coder:32b")))
  private val haiku = written(Chain.Spec.chain(Chain.Spec("anthropic:claude-haiku-4-5")))

  private val configured: Vector[Allowance] = written(
    Allowance.Spec.allowances(
      Allowance.Spec("claude-code:* = 2M tokens/5h, 20M tokens/7d, reserve 20%; local:qwen2.5-coder:32b = 1 usd/day")
    )
  )

  private val defaults = ModelSettings.Defaults(
    chains = Map(AgentRole.Extractor -> Right(sonnetThenQwen)),
    fallthrough = Set(AgentRole.Reviewer),
    allowances = Right(configured),
    prices = Right(Map.empty)
  )

  private def allowance(spec: Allowance.Spec): Allowance =
    written(Allowance.Spec.allowances(spec)) match
      case Vector(one) => one
      case other       => fail(s"${other.length} allowances read")

  private def chainOf(saved: ModelSettings, role: AgentRole): (Option[Chain], ModelSettings.Source) =
    val inEffect = saved.chain(role, defaults)
    (inEffect.value.toOption, inEffect.source)

  private def allowancesOf(saved: ModelSettings): Vector[(Option[Allowance], ModelSettings.Source)] =
    saved.allowancesIn(defaults).map(inEffect => (inEffect.value.read.toOption, inEffect.source))

  test("with nothing saved, config decides: the role's chain, its fallthrough and the allowances"):
    withSettings { settings =>
      val saved = written(settings.saved)
      assert(saved.chains.isEmpty && saved.fallthrough.isEmpty && saved.allowances.isEmpty)
      assertEquals(chainOf(saved, AgentRole.Extractor), (Some(sonnetThenQwen), ModelSettings.Source.Config))
      assertEquals(chainOf(saved, AgentRole.Writer), (Some(Chain.empty), ModelSettings.Source.Config))
      assertEquals(saved.fallthroughOf(AgentRole.Reviewer, defaults).value, Chain.Fallthrough.Allowed)
      assertEquals(saved.fallthroughOf(AgentRole.Writer, defaults).value, Chain.Fallthrough.Refused)
      assertEquals(allowancesOf(saved), configured.map(read => (Some(read), ModelSettings.Source.Config)))
    }

  test("a saved chain naming a provider no plugin registers reads back exactly as written"):
    withSettings { settings =>
      val gone = written(Chain.Spec.chain(Chain.Spec("zq-gone:m > local:qwen2.5-coder:32b")))
      assertEquals(written(settings.chainSet(AgentRole.Extractor, gone)), gone)
      assertEquals(chainOf(written(settings.saved), AgentRole.Extractor), (Some(gone), ModelSettings.Source.Saved))
    }

  test("a saved chain wins over config until it is reset; a second reset changes nothing"):
    withSettings { settings =>
      assertEquals(written(settings.chainSet(AgentRole.Extractor, haiku)), haiku)
      assertEquals(chainOf(written(settings.saved), AgentRole.Extractor), (Some(haiku), ModelSettings.Source.Saved))
      assertEquals(written(settings.chainReset(AgentRole.Extractor)), ModelSettings.Reset.Removed)
      assertEquals(written(settings.chainReset(AgentRole.Extractor)), ModelSettings.Reset.Unchanged)
      assertEquals(
        chainOf(written(settings.saved), AgentRole.Extractor),
        (Some(sonnetThenQwen), ModelSettings.Source.Config)
      )
    }

  test("an empty saved chain is kept as the role's choice, apart from config's"):
    withSettings { settings =>
      val _ = written(settings.chainSet(AgentRole.Extractor, Chain.empty))
      assertEquals(
        chainOf(written(settings.saved), AgentRole.Extractor),
        (Some(Chain.empty), ModelSettings.Source.Saved)
      )
    }

  test("a saved fallthrough wins over config either way, and its reset goes back to config"):
    withSettings { settings =>
      val _ = written(settings.fallthroughSet(AgentRole.Reviewer, Chain.Fallthrough.Refused))
      val _ = written(settings.fallthroughSet(AgentRole.Writer, Chain.Fallthrough.Allowed))
      val saved = written(settings.saved)
      assertEquals(
        saved.fallthroughOf(AgentRole.Reviewer, defaults),
        ModelSettings.InEffect(Chain.Fallthrough.Refused, ModelSettings.Source.Saved)
      )
      assertEquals(saved.fallthroughOf(AgentRole.Writer, defaults).value, Chain.Fallthrough.Allowed)
      assertEquals(written(settings.fallthroughReset(AgentRole.Reviewer)), ModelSettings.Reset.Removed)
      assertEquals(
        written(settings.saved).fallthroughOf(AgentRole.Reviewer, defaults),
        ModelSettings.InEffect(Chain.Fallthrough.Allowed, ModelSettings.Source.Config)
      )
    }

  test("a saved allowance replaces config's for its target, keeps its limits and reserve, and resets to config"):
    withSettings { settings =>
      val replacing = allowance(Allowance.Spec("claude-code:* = 500k tokens/5h, $5/day, reserve 10%"))
      val added = allowance(Allowance.Spec("anthropic:claude-haiku-4-5 = 2.5 usd/week"))
      val _ = written(settings.allowanceSet(added))
      val _ = written(settings.allowanceSet(replacing))
      assertEquals(
        allowancesOf(written(settings.saved)),
        Vector(
          (Some(configured(1)), ModelSettings.Source.Config),
          (Some(added), ModelSettings.Source.Saved),
          (Some(replacing), ModelSettings.Source.Saved)
        )
      )
      assertEquals(written(settings.allowanceReset(replacing.target)), ModelSettings.Reset.Removed)
      assertEquals(written(settings.allowanceReset(replacing.target)), ModelSettings.Reset.Unchanged)
      assertEquals(
        allowancesOf(written(settings.saved)).map(_._1),
        Vector(Some(configured(0)), Some(configured(1)), Some(added))
      )
    }

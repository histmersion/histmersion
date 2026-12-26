package com.histmersion
package domain.automation.models

import plugin.api.{AiFailure, AiUsage, Http}
import util.nonempty.NonEmptyVector

import munit.FunSuite

final class ChargedFailureSuite extends FunSuite:
  private val ref = ModelRef(ModelRef.Provider("anthropic"), ModelRef.Model("claude-sonnet-4-5"))
  private val unreadable = AiFailure.Unreadable(Http.Url("http://127.0.0.1:1/v1"), AiFailure.Reason("no turn"))

  private def spent(tokens: Long): AiUsage =
    AiUsage(
      input = AiUsage.Tokens.of(tokens),
      output = AiUsage.Tokens.of(tokens / 10),
      cacheRead = AiUsage.Tokens.of(0L),
      cacheWrite = AiUsage.Tokens.of(0L),
      reasoning = AiUsage.Tokens.of(0L)
    )

  test("a charged failure is the failure's own problem first, then its usage, which the reservation reads"):
    val problems = PluginModelClients.problems(ref, AiFailure.Charged(unreadable, spent(1200L)))
    assertEquals(problems.head, PluginModelClients.problem(ref, unreadable))
    assertEquals(problems.length, 2)
    assertEquals(ModelClient.Charged.reported(Left(problems)), Some(PluginModelClient.usage(spent(1200L))))

  test("an uncharged failure reports one problem and no usage"):
    val problems = PluginModelClients.problems(ref, unreadable)
    assertEquals(problems, NonEmptyVector.one(PluginModelClients.problem(ref, unreadable)))
    assertEquals(ModelClient.Charged.reported(Left(problems)), None)

  test("law: charges nested in charges add up, and the innermost failure decides the problem"):
    val nested = AiFailure.Charged(AiFailure.Charged(AiFailure.Limited(None), spent(100L)), spent(50L))
    val problems = PluginModelClients.problems(ref, nested)
    assertEquals(problems.head, PluginModelClients.problem(ref, AiFailure.Limited(None)))
    assertEquals(PluginModelClients.problem(ref, nested), PluginModelClients.problem(ref, AiFailure.Limited(None)))
    assertEquals(ModelClient.Charged.reported(Left(problems)), Some(PluginModelClient.usage(spent(150L))))

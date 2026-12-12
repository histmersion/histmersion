package com.histmersion
package config.library

import domain.library.acquisition.Acquiring

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class AcquirePolicyConfigSuite extends FunSuite:
  private def policy(text: String) =
    AcquirePolicyConfig.settings(ConfigFactory.parseString(text).resolve()).map(_.policy)

  test("the person's switch controls unauthorised fetchers; the legacy agent switch grants no permission"):
    assertEquals(
      policy("histmersion.acquire { allow-unauthorised = false, agents-may-use-unauthorised = false, chain = \"\" }"),
      Right(Acquiring.Policy(unauthorised = Acquiring.Allowance.Withheld))
    )
    assertEquals(
      policy("histmersion.acquire { allow-unauthorised = true, agents-may-use-unauthorised = true }"),
      Right(Acquiring.Policy(unauthorised = Acquiring.Allowance.Allowed))
    )

  test("a missing or malformed switch is refused"):
    assert(policy("histmersion.acquire { }").isLeft)
    assert(policy("histmersion.acquire { allow-unauthorised = maybe, agents-may-use-unauthorised = false }").isLeft)

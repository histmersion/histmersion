package com.histmersion
package domain.automation.models

import kernel.boundary.text.Show.shown

import munit.FunSuite

final class ModelWordingSuite extends FunSuite:
  private def formatted(spec: String, used: BigDecimal, held: BigDecimal): String =
    val allowance = Allowance.Spec
      .allowances(Allowance.Spec.lift.carried(Misread.Text.of(spec)))
      .fold(problems => fail(problems.toString), _.headOption.getOrElse(fail("allowance")))
    val limit = allowance.limits.headOption.getOrElse(fail("limit"))
    val standing = Admissions.Standing(
      Admissions.Cap(
        Admissions.Cap.Key("fixture"),
        limit.measure,
        Admissions.Units.cap(
          limit.measure,
          Limit.Amount.value(limit.amount) * (100 - Allowance.Reserve.percent(allowance.reserve)) / 100
        ),
        Some(limit.window)
      ),
      settled = Admissions.Units.of(limit.measure, used),
      reserved = Admissions.Units.of(limit.measure, held),
      available = Admissions.Units.none
    )
    ModelWording
      .line(
        ModelPicker.Problem.Spent(
          ModelRef(ModelRef.Provider("local"), ModelRef.Model("zzA")),
          ModelPicker.Exhaustion(standing, Some(ModelPicker.AllowanceLimit(limit, allowance.reserve)))
        )
      )
      .shown

  test("an allowance warning retains master's compact limit and unrounded token count"):
    assertEquals(
      formatted("local:zzA = 1k tokens/1h", used = BigDecimal(1500), held = BigDecimal(0)),
      "local:zzA: below its allowance: 1k tokens/1h (1500 used, reserve 0)"
    )

  test("larger integral token groups use master's uppercase M and G suffixes"):
    assertEquals(
      formatted("local:zzA = 1M tokens/1h", used = BigDecimal(2000000), held = BigDecimal(0)),
      "local:zzA: below its allowance: 1M tokens/1h (2M used, reserve 0)"
    )
    assertEquals(
      formatted("local:zzA = 1G tokens/1h", used = BigDecimal(2000000000), held = BigDecimal(0)),
      "local:zzA: below its allowance: 1G tokens/1h (2G used, reserve 0)"
    )

  test("USD usage and reserve retain their unit and four-decimal display rounding"):
    assertEquals(
      formatted("local:zzA = 5 usd/1h, reserve 20%", used = BigDecimal("6.123456"), held = BigDecimal(0)),
      "local:zzA: below its allowance: 5 usd/1h (6.1235 USD used, reserve 1 USD)"
    )

  test("outstanding reservations are named separately from settled usage and configured reserve"):
    assertEquals(
      formatted("local:zzA = 1k tokens/1h, reserve 20%", used = BigDecimal(700), held = BigDecimal(100)),
      "local:zzA: below its allowance: 1k tokens/1h (700 used, reserve 200, 100 held)"
    )

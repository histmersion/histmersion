package com.histmersion
package architecture

import arch4s.core.ScalaTypes
import arch4s.lang.Arch4sAssertionError
import munit.FunSuite

import scala.concurrent.duration.Duration

final class ConversionSuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  test("M-ARCH-CONVERSION canary: explicit mappings fail and Chimney expansions pass"):
    val fixtures = ScalaTypes(TastyModel.fixtures.types.filter(_.packageName.endsWith(".canaries.conversions")))
    val prefix = "com.histmersion.architecture.canaries.conversions.Mapping."
    val layers = Map(prefix + "Domain" -> "model", prefix + "Wire" -> "wire", prefix + "Stored" -> "infra")
    val rule = ConversionRule.chimney(layers)
    val error = intercept[Arch4sAssertionError](rule.check(fixtures))
    assert(error.getMessage.nn.contains("[M-ARCH-CONVERSION]"))
    assert(error.getMessage.nn.contains("handwritten"))
    assert(error.getMessage.nn.contains("persisted"))
    assert(!error.getMessage.nn.contains("generated"))
    assert(!error.getMessage.nn.contains("restored"))

  test("M-ARCH-CONVERSION: detectable application mappings use Chimney"):
    val model = TastyModel.production
    val layers = TastyModel.layers(model)
    assert(Set("model", "wire", "infra").subsetOf(layers.values.toSet))
    ConversionRule.chimney(layers).check(model)

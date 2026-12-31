package com.histmersion
package server

import kernel.Newtype
import util.data.exchange.{Bundle, MergePlanner}

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class MergeMetadataSuite extends FunSuite:
  test("planning legacy records preserves the absence of creator metadata") {
    val fixture = MergeOracleFixture()
    val request = fixture.request(fixture.foreign)
    val input = fixture.input(request, incoming = fixture.foreign, here = fixture.local)
    val result = fixture.accepted(MergePlanner.decide(input, request.answers, request.editions))
    assert(result.merge.folds.nonEmpty)
    result.lines.foreach { line =>
      assert(DataOracle.json(Text.raw(line.payload)).asObject.get("creator").isEmpty, line.kind.toString)
    }
  }

  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))

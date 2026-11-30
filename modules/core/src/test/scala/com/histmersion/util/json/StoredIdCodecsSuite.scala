package com.histmersion
package util.json

import com.histmersion.domain.Proposal
import com.histmersion.domain.PlanAnswer
import com.histmersion.util.json.RawJson
import com.histmersion.domain.research.workflows.ResearchTransformers.given
import com.histmersion.testsupport.CheckpointCodecs.given
import com.histmersion.domain.KernelTransformers.given

import com.histmersion.testsupport.ComparedByValue.given

import com.histmersion.lint.{tolerated, LintRule}

/** Rows stored when ids were plain text still load, whatever the id looks like. */
@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
class StoredIdCodecsSuite extends munit.FunSuite:

  test("a stored proposal with an id that is not a citekey decodes"):
    val row =
      """{"kind":"edge","citekey":"A","status":null,"edgeKind":"challenges","target":"b","evidence":"e","quote":"q"}"""
    val p = RawJson.decode[Proposal](row).fold(e => fail(e), identity)
    assertEquals(p.citekey.value, "A")
    assertEquals(p.target.map(_.value), Some("b"))

  test("a stored proposed work with a DOI written as a link decodes"):
    val row =
      """{"rationale":"r","subGoals":[],"queries":[],"works":[{"doi":"https://doi.org/10.1/x","why":"w"}],"dropped":[]}"""
    val p = RawJson.decode[PlanAnswer.Proposed](row).fold(e => fail(e), identity)
    assertEquals(p.works.map(_.doi.value), List("https://doi.org/10.1/x"))

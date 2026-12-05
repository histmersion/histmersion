package com.histmersion.domain.library.checks

import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.checks.Check.{Count, Detail, Field, Form, Text}
import com.histmersion.domain.library.checks.CheckControllers.{written, Line}
import com.histmersion.domain.library.citations.Edge
import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.sources.Source
import munit.FunSuite

final class CheckControllersSuite extends FunSuite:
  test("a source's detail is its title, cut at 80 characters, a finding's its id and claim cut at 70"):
    assertEquals(written(Detail.Titled(Source.Title("Edges"))), Line("Edges"))
    assertEquals(
      written(
        Detail.Titled(
          Source.Title("0123456789012345678901234567890123456789012345678901234567890123456789012345𐎀𐎀𐎀𐎀𐎀")
        )
      ),
      Line("0123456789012345678901234567890123456789012345678901234567890123456789012345𐎀𐎀𐎀𐎀")
    )
    assertEquals(
      written(
        Detail.Claimed(
          Finding.Id("zq2001_x#1"),
          Finding.Claim("0123456789012345678901234567890123456789012345678901234567890123456789XYZ")
        )
      ),
      Line("zq2001_x#1 — 0123456789012345678901234567890123456789012345678901234567890123456789")
    )

  test("a dangling edge names its kind, its target, what the target looks like and the closest citekeys"):
    assertEquals(
      written(
        Detail
          .Dangling(Edge.Kind.Cites, Edge.Name("zxb2002"), Form.CitekeyShaped, Vector(Citekey("zxb2002_nofindings")))
      ),
      Line("cites → zxb2002 (no such source) — closest: zxb2002_nofindings")
    )
    assertEquals(
      written(Detail.Dangling(Edge.Kind.SupersededBy, Edge.Name("bronze_age"), Form.Concept, Vector.empty)),
      Line("superseded_by → bronze_age (no such source — looks like a concept/article link, not a citekey)")
    )

  test("a short target resolves to its one continuation, or is ambiguous between the first ones and the rest"):
    assertEquals(
      written(Detail.Resolves(Edge.Kind.Cites, Edge.Name("zxb2002"), Citekey("zxb2002_nofindings"))),
      Line("cites → zxb2002 resolves to zxb2002_nofindings (fixable: lint --fix)")
    )
    assertEquals(
      written(
        Detail.Ambiguous(
          Edge.Kind.ReviewOf,
          Edge.Name("zq1990"),
          Vector(Citekey("zq1990_a"), Citekey("zq1990_b")),
          Count(2)
        )
      ),
      Line("review_of → zq1990 ambiguous between zq1990_a, zq1990_b, +2 more")
    )
    assertEquals(
      written(Detail.Ambiguous(Edge.Kind.Cites, Edge.Name("zq1990"), Vector(Citekey("zq1990_a")), Count(0))),
      Line("cites → zq1990 ambiguous between zq1990_a")
    )

  test("duplicates, stale bodies, figure links, tags, years and authors, as master's report words them"):
    assertEquals(
      written(Detail.Duplicate(Field.Doi, Text("10.9999/zx.dup"), Vector(Citekey("zxh2008_doib")))),
      Line("doi 10.9999/zx.dup — also on zxh2008_doib")
    )
    assertEquals(
      written(Detail.Duplicate(Field.Sha256, Text("aa"), Vector(Citekey("zq_a"), Citekey("zq_b")))),
      Line("sha256 aa — also on zq_a, zq_b")
    )
    assertEquals(written(Detail.Unindexed(Count(112))), Line("body of 112 chars, 0 chunks"))
    assertEquals(written(Detail.Figures(Count(1))), Line("1 figure link(s) still on a figures/ path"))
    assertEquals(
      written(Detail.Tagged(Source.Tag("zx-oracle"), Text("zx_oracle"))),
      Line("tag 'zx-oracle' → 'zx_oracle'")
    )
    assertEquals(
      written(Detail.Mismatch(Text("2014"), Year(2016L))),
      Line("citekey has 2014 but stored year is 2016")
    )
    assertEquals(
      written(Detail.Piped(Source.Author("Zxauthor, Ann | Zxwriter, Bo"))),
      Line("author 'Zxauthor, Ann | Zxwriter, Bo'")
    )

package com.histmersion.domain.library.sources

import com.histmersion.domain.library.Citekey
import munit.FunSuite

final class LinkSuite extends FunSuite:
  private def link(name: Citekey, citekey: Citekey, rank: Source.Link.Rank) =
    Source.Link(name = name, citekey = citekey, rank = rank)

  test("the best rank wins: the citekey itself, then a former one, then the one it begins"):
    assertEquals(
      Source.Link.chosen(
        Vector(
          link(Citekey("zq2001"), Citekey("zq2001_b"), Source.Link.Rank.Prefix),
          link(Citekey("zq2001"), Citekey("zq2001_c"), Source.Link.Rank.Former),
          link(Citekey("zq2002_x"), Citekey("zq2002_x"), Source.Link.Rank.Exact),
          link(Citekey("zq2002_x"), Citekey("zq2002_x_y"), Source.Link.Rank.Prefix)
        )
      ),
      Map(Citekey("zq2001") -> Citekey("zq2001_c"), Citekey("zq2002_x") -> Citekey("zq2002_x"))
    )

  test("two sources at the best rank link neither"):
    assertEquals(
      Source.Link.chosen(
        Vector(
          link(Citekey("zq2001"), Citekey("zq2001_b"), Source.Link.Rank.Prefix),
          link(Citekey("zq2001"), Citekey("zq2001_c"), Source.Link.Rank.Prefix)
        )
      ),
      Map.empty
    )

  test("a citekey continues a name when it begins with it and an underscore, an underscore matching any character"):
    assert(Citekey("zq2001_b").continues(Citekey("zq2001")))
    assert(Citekey("zqa2001_b").continues(Citekey("zq_2001")))
    assert(!Citekey("zq2001").continues(Citekey("zq2001")))
    assert(!Citekey("zq2001b_c").continues(Citekey("zq2001")))

package com.histmersion
package util.text

class LinkSyntaxSuite extends munit.FunSuite:

  test("a target is stored without its label or anchor, in lower case; an anchor or a file name is none"):
    assertEquals(LinkSyntax.Text("Smith1987_Tin|Smith").target, Some(LinkSyntax.Target("smith1987_tin")))
    assertEquals(LinkSyntax.Text("bronze_age#dates").target, Some(LinkSyntax.Target("bronze_age")))
    assertEquals(LinkSyntax.Text("#top").target, None)
    assertEquals(LinkSyntax.Text("Map of Troy.png").target, None)

  test("the distinct targets a text links, in order; embeds and escaped brackets are read as written"):
    assertEquals(
      LinkSyntax.Text("[[b2001_x]] then ![[pic.png]] and [[a1999_y|A]] \\[\\[b2001_x\\]\\] [[c]]").targets,
      List(LinkSyntax.Target("b2001_x"), LinkSyntax.Target("a1999_y"), LinkSyntax.Target("c"))
    )

  test("a pair is two different keys around >, -> or →, brackets and case dropped"):
    assertEquals(LinkSyntax.pairKeys("[[Smith1987]] > frazer1922"), Some(("smith1987", "frazer1922")))
    assertEquals(LinkSyntax.pairKeys("a->b"), Some(("a", "b")))
    assertEquals(LinkSyntax.pairKeys("a→b"), Some(("a", "b")))
    assertEquals(LinkSyntax.pairKeys("a>a"), None)
    assertEquals(LinkSyntax.pairKeys("a>b>c"), None)
    assertEquals(LinkSyntax.pairKeys(">b"), None)

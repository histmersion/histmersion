package com.histmersion
package util.text

class SearchSyntaxSuite extends munit.FunSuite:

  test("a query is shown in double quotes, its quotes and backslashes escaped"):
    assertEquals(SearchSyntax.quoted("tin"), "\"tin\"")
    assertEquals(SearchSyntax.quoted("a \"b\" c\\d"), "\"a \\\"b\\\" c\\\\d\"")
    assertEquals(SearchSyntax.quoted(""), "\"\"")

package com.histmersion
package cli.rendering

import api.research.articles.ArticleOperations
import cli.CatalogueRendering
import cli.kernel.Invocation
import kernel.boundary.cli.NewtypeCli.spelled

import munit.FunSuite

final class ArticleExportSuite extends FunSuite:
  test("article import renders the count result through its descriptor"):
    val command = ArticleOperations.command(ArticleOperations.ImportArticle)
    assertEquals(command.words.map(_.spelled), Vector("article", "import"))
    val invocation = Invocation(command, Vector.empty, Vector.empty, Some("""{"text":"---\n---\n"}"""))
    assertEquals(
      CatalogueRendering.every
        .markdown(invocation, 200, """{"imported":1,"failed":[],"edgesResolved":0,"skipped":[]}""")
        .map(_.spelled),
      Some("Imported: 1; skipped: 0; failed: 0")
    )

  test("article export takes a slug and renders the server's note verbatim"):
    val command = ArticleOperations.command(ArticleOperations.ExportArticle)
    assertEquals(command.words.map(_.spelled), Vector("article", "export"))
    val invocation = Invocation(command, Vector("zr_walls"), Vector.empty, None)
    val note = "---\ntype: concept\nslug: zr_walls\n---\n\n# The walls\n"
    assertEquals(CatalogueRendering.every.markdown(invocation, 200, note).map(_.spelled), Some(note))
    assertEquals(CatalogueRendering.every.markdown(invocation, 404, "{}"), None)

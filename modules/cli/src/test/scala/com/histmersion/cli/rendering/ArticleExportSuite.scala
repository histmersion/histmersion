package com.histmersion
package cli.rendering

import api.research.articles.ArticleOperations
import cli.CatalogueRendering
import cli.kernel.Invocation
import kernel.boundary.cli.NewtypeCli.spelled

import munit.FunSuite

final class ArticleExportSuite extends FunSuite:
  test("article export takes a slug and renders the server's note verbatim"):
    val command = ArticleOperations.command(ArticleOperations.ExportArticle)
    assertEquals(command.words.map(_.spelled), Vector("article", "export"))
    val invocation = Invocation(command, Vector("zr_walls"), Vector.empty, None)
    val note = "---\ntype: concept\nslug: zr_walls\n---\n\n# The walls\n"
    assertEquals(CatalogueRendering.every.markdown(invocation, 200, note).map(_.spelled), Some(note))
    assertEquals(CatalogueRendering.every.markdown(invocation, 404, "{}"), None)

package com.histmersion.enforcement.rules

import dotty.tools.dotc.core.Comments.Comment
import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.parsing.Scanners.Scanner
import dotty.tools.dotc.parsing.Tokens
import dotty.tools.dotc.report
import dotty.tools.dotc.util.SourceFile
import dotty.tools.dotc.util.SourcePosition

final class SourceRules(placement: Placement):
  private val suppressions =
    List("scalafmt: off", "scalafmt:off", "format: off", "format:off", "scalafix:off", "scalafix: off")

  private def scaladocAllowed: Boolean = placement.isPart("plugin-api", "plugin-testkit")

  def check(source: SourceFile)(using Context): Unit =
    comments(source).foreach { comment =>
      val position = SourcePosition(source, comment.span)
      if suppressions.exists(comment.raw.contains) then
        report.error(Rule.Suppress.message("a formatter or linter switch is not allowed: fix the code"), position)
      else if scaladocAllowed && comment.isDocComment then
        val following = source.textContent.drop(comment.span.end)
        DocRules.problems(comment.raw, following).foreach(problem => report.error(Rule.Doc.message(problem), position))
      else
        report.error(
          Rule.Comment.message(
            "a comment in code: say it with a name or a type; a decision goes in docs/adr, a shortcut in an issue"
          ),
          position
        )
    }

  private def comments(source: SourceFile)(using Context): List[Comment] =
    val scanner = Scanner(source)
    while scanner.token != Tokens.EOF do scanner.nextToken()
    scanner.comments

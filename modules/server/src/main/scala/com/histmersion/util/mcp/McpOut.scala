package com.histmersion
package util.mcp

import com.histmersion.util.problem.{Problem, Problems}
import com.histmersion.util.problem.Text.sentences
import chimp.protocol.ToolContent
import chimp.server.{NoStructuredOutput, ToolResult}
import com.histmersion.api.Api
import com.histmersion.util.mcp.ChimpJson.structured
import com.histmersion.lint.{tolerated, LintRule}

object McpOut:
  type Markdown = String

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def refusalText(e: Api.Error): Markdown = e.problems.sentences.map(s => s"_${s}_").mkString("\n")

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def text(md: Markdown): ToolResult[NoStructuredOutput] = ToolResult.text(md)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def error(e: Api.Error): ToolResult[NoStructuredOutput] = refusalWith(Nil)(e)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def error(e: Api.Error, more: Markdown): ToolResult[NoStructuredOutput] = refusalWith(List(more))(e)

  private def refusalWith(more: List[Markdown])(e: Api.Error): ToolResult[NoStructuredOutput] =
    ToolResult(
      List(ToolContent.Text(text = (refusalText(e) :: more).mkString("\n\n"))),
      structuredContent = Some(e.structured),
      isError = true
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def refused(problems: Problems): ToolResult[NoStructuredOutput] = error(Api.Error(problems))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def unknown(typeName: Problem.TypeName, raw: String, known: Problem.Raw*): ToolResult[NoStructuredOutput] =
    refused(Problem.Invalid.Unknown.here(typeName, Problem.Raw(raw), known.toVector))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def missing(field: Problem.Field): ToolResult[NoStructuredOutput] = refused(Problem.Invalid.Missing.here(field))

  def of[A](r: Either[Api.Error, A])(md: A => Markdown): ToolResult[NoStructuredOutput] =
    r.fold(e => error(e), a => text(md(a)))

  def ofText(r: Either[Api.Error, Markdown]): ToolResult[NoStructuredOutput] = of(r)(identity)

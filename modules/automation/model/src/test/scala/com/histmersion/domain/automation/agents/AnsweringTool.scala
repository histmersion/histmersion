package com.histmersion
package domain.automation.agents

import domain.kernel.problem.Problems

final class AnsweringTool[T <: Tool](answer: Tool.Contribution.Answer, val reads: Set[Tool.Contribution.Read])(using
    Tool.Named[T]
) extends Tool.Contribution.Of[T]:
  def description: Tool.Contribution.Description = Tool.Contribution.Description("answers one fixed text")
  def inputSchema: Tool.Contribution.Schema = Tool.Contribution.Schema("{\"type\":\"object\"}")
  def call(arguments: Tool.Contribution.Arguments)(using Tool.Grant[T]): Either[Problems, Tool.Contribution.Answer] =
    Right(answer)

object AnsweringTool:
  private def library = Set(Tool.Contribution.Read.Library)
  private def research = Set(Tool.Contribution.Read.Research)

  def contributed: Vector[Tool.Contribution] =
    Vector(
      AnsweringTool[Tool.GetSource](Tool.Contribution.Answer("get_source answered"), library),
      AnsweringTool[Tool.Passages](Tool.Contribution.Answer("passages answered"), library),
      AnsweringTool[Tool.Search](Tool.Contribution.Answer("search answered"), library),
      AnsweringTool[Tool.Facets](Tool.Contribution.Answer("facets answered"), library),
      AnsweringTool[Tool.Neighbors](Tool.Contribution.Answer("neighbors answered"), library),
      AnsweringTool[Tool.Query](Tool.Contribution.Answer("query answered"), library),
      AnsweringTool[Tool.GetArticle](Tool.Contribution.Answer("get_article answered"), research),
      AnsweringTool[Tool.Followups](Tool.Contribution.Answer("followups answered"), library),
      AnsweringTool[Tool.CheckEdits](Tool.Contribution.Answer("check_edits answered"), research),
      AnsweringTool[Tool.ArticleCoverage](Tool.Contribution.Answer("article_coverage answered"), library ++ research)
    )

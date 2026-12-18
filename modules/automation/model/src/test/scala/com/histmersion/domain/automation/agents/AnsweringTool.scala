package com.histmersion
package domain.automation.agents

import domain.kernel.problem.Problems

final class AnsweringTool[T <: AgentTool](
    answer: AgentTool.Contribution.Answer,
    val reads: Set[AgentTool.Contribution.Read]
)(using
    AgentTool.Named[T]
) extends AgentTool.Contribution.Of[T]:
  def description: AgentTool.Contribution.Description = AgentTool.Contribution.Description("answers one fixed text")
  def inputSchema: AgentTool.Contribution.Schema = AgentTool.Contribution.Schema("{\"type\":\"object\"}")
  def call(arguments: AgentTool.Contribution.Arguments)(using
      AgentTool.Grant[T]
  ): Either[Problems, AgentTool.Contribution.Answer] =
    Right(answer)

object AnsweringTool:
  private def library = Set(AgentTool.Contribution.Read.Library)
  private def research = Set(AgentTool.Contribution.Read.Research)

  def contributed: Vector[AgentTool.Contribution] =
    Vector(
      AnsweringTool[AgentTool.GetSource](AgentTool.Contribution.Answer("get_source answered"), library),
      AnsweringTool[AgentTool.Passages](AgentTool.Contribution.Answer("passages answered"), library),
      AnsweringTool[AgentTool.Search](AgentTool.Contribution.Answer("search answered"), library),
      AnsweringTool[AgentTool.Facets](AgentTool.Contribution.Answer("facets answered"), library),
      AnsweringTool[AgentTool.Neighbors](AgentTool.Contribution.Answer("neighbors answered"), library),
      AnsweringTool[AgentTool.Query](AgentTool.Contribution.Answer("query answered"), library),
      AnsweringTool[AgentTool.GetArticle](AgentTool.Contribution.Answer("get_article answered"), research),
      AnsweringTool[AgentTool.Followups](AgentTool.Contribution.Answer("followups answered"), library),
      AnsweringTool[AgentTool.CheckEdits](AgentTool.Contribution.Answer("check_edits answered"), research),
      AnsweringTool[AgentTool.ArticleCoverage](
        AgentTool.Contribution.Answer("article_coverage answered"),
        library ++ research
      )
    )

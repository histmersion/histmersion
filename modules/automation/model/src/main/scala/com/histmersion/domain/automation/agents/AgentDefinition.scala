package com.histmersion
package domain.automation.agents

import kernel.Newtype

import AgentTool.*
import io.github.iltotore.iron.constraint.any.Pure

abstract class AgentDefinition[Ts <: Tuple](val name: AgentDefinition.Name, val role: AgentRole)(using
    offered: AgentTool.Names[Ts]
):
  final type Granting = AgentTool.All[Ts]
  final def tools: Vector[ToolName] = offered.names

object AgentDefinition:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    val listed: Ordering[Name] = Ordering.by(unwrap)
    private[automation] def written(raw: String): Name = carry(raw)
    private[automation] def text(name: Name): String = unwrap(name)

  object AcquisitionRanker extends AgentDefinition[EmptyTuple](Name("acquisition-ranker"), AgentRole.Planner)
  object ArticleColdReader extends AgentDefinition[EmptyTuple](Name("article-cold-reader"), AgentRole.ColdReader)
  object ArticleFixer
      extends AgentDefinition[(GetSource, Passages, Neighbors, Search, Query, CheckEdits)](
        Name("article-fixer"),
        AgentRole.Fixer
      )
  object ArticlePlanner
      extends AgentDefinition[(Search, Facets, GetArticle, ArticleCoverage, GetSource)](
        Name("article-planner"),
        AgentRole.Planner
      )
  object ArticleRulesReviewer
      extends AgentDefinition[(GetSource, Passages, Neighbors, Search, Query, ArticleCoverage)](
        Name("article-rules-reviewer"),
        AgentRole.Reviewer
      )
  object ArticleSkeptic
      extends AgentDefinition[(GetSource, Passages, Neighbors, Search, Query, Followups)](
        Name("article-skeptic"),
        AgentRole.Skeptic
      )
  object CompileExtractor extends AgentDefinition[EmptyTuple](Name("compile-extractor"), AgentRole.Extractor)
  object CompileWriter extends AgentDefinition[Tuple1[CheckEdits]](Name("compile-writer"), AgentRole.Writer)
  object EnrichClassify extends AgentDefinition[(Facets, Search)](Name("enrich-classify"), AgentRole.Extractor)
  object EnrichFindings extends AgentDefinition[EmptyTuple](Name("enrich-findings"), AgentRole.Extractor)
  object EnrichNotes extends AgentDefinition[EmptyTuple](Name("enrich-notes"), AgentRole.Extractor)
  object FilterInferrer
      extends AgentDefinition[(Search, Facets, GetArticle, GetSource)](Name("filter-inferrer"), AgentRole.Planner)
  object GoalPlanner extends AgentDefinition[(Search, Facets, GetSource)](Name("goal-planner"), AgentRole.Planner)
  object HintReader extends AgentDefinition[EmptyTuple](Name("hint-reader"), AgentRole.Planner)
  object Probe extends AgentDefinition[Tuple1[GetSource]](Name("probe"), AgentRole.Probe)

  def bundled: Vector[AgentDefinition[?]] =
    Vector(
      AcquisitionRanker,
      ArticleColdReader,
      ArticleFixer,
      ArticlePlanner,
      ArticleRulesReviewer,
      ArticleSkeptic,
      CompileExtractor,
      CompileWriter,
      EnrichClassify,
      EnrichFindings,
      EnrichNotes,
      FilterInferrer,
      GoalPlanner,
      HintReader,
      Probe
    )

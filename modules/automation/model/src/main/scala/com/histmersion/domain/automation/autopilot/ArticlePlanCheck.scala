package com.histmersion
package domain.automation.autopilot

final case class ArticlePlanCheck(articles: Vector[ArticlePlanCheck.Article], least: AutopilotPolicy.Count)
    derives CanEqual:
  def size: AutopilotPolicy.Count = AutopilotPolicy.Count.size(articles)

  def verdict(today: AutopilotPolicy.Count, cap: AutopilotPolicy.Count): Ruling =
    val floor = AutopilotPolicy.Count.of(AutopilotPolicy.Count.number(least).max(1))
    val failed = articles.flatMap(article =>
      if article.slug == ArticlePlanCheck.Availability.Taken then Some(Ruling.Failed.SlugTaken(article.name))
      else if AutopilotPolicy.Count.number(article.hits) < AutopilotPolicy.Count.number(floor) then
        Some(Ruling.Failed.FewSources(article.name, hits = article.hits, least = floor))
      else None
    )
    val planned = AutopilotPolicy.Count.number(size)
    val ceiling = AutopilotPolicy.Count.number(cap)
    if articles.isEmpty then Ruling.Reject(Ruling.Rejected.PlanEmpty)
    else if failed.nonEmpty then Ruling.Reject(Ruling.Rejected.PlanChecks(failed))
    else if planned > ceiling then Ruling.Leave(Ruling.Held.OverCap(articles = size, cap = cap))
    else if AutopilotPolicy.Count.counted(today) + planned > ceiling then
      Ruling.Leave(Ruling.Held.CapReached(today = today, cap = cap))
    else Ruling.Approve(Ruling.Approved.Plan(articles = size, least = floor, today = today, cap = cap))

object ArticlePlanCheck:
  enum Availability derives CanEqual:
    case Free, Taken

  final case class Article(name: Ruling.Slug, slug: Availability, hits: AutopilotPolicy.Count) derives CanEqual

package com.histmersion
package domain.automation.autopilot

final case class ArticlePublishCheck(
    name: Ruling.Slug,
    change: ArticlePublishCheck.Change,
    filter: ArticlePublishCheck.Filter,
    hits: Option[AutopilotPolicy.Count],
    problems: Vector[Ruling.Problem],
    cited: AutopilotPolicy.Count,
    slug: ArticlePlanCheck.Availability,
    least: AutopilotPolicy.Count
) derives CanEqual:
  def verdict(today: AutopilotPolicy.Count, cap: AutopilotPolicy.Count): Ruling =
    hits match
      case _ if filter == ArticlePublishCheck.Filter.Unrecorded => Ruling.Reject(Ruling.Rejected.NoFilter)
      case Some(found) if AutopilotPolicy.Count.number(found) >= AutopilotPolicy.Count.number(least) =>
        if problems.nonEmpty then Ruling.Reject(Ruling.Rejected.SelfCheck(problems))
        else if AutopilotPolicy.Count.number(cited) <= 0 then Ruling.Reject(Ruling.Rejected.NothingCited)
        else if change == ArticlePublishCheck.Change.Create && slug == ArticlePlanCheck.Availability.Taken then
          Ruling.Reject(Ruling.Rejected.DraftSlugTaken(name))
        else if AutopilotPolicy.Count.counted(today) >= AutopilotPolicy.Count.number(cap) then
          Ruling.Leave(Ruling.Held.CapReached(today = today, cap = cap))
        else
          Ruling.Approve(
            Ruling.Approved.Publish(hits = found, cited = cited, least = least, today = today, cap = cap)
          )
      case Some(_) | None => Ruling.Reject(Ruling.Rejected.DraftSources(hits, least))

object ArticlePublishCheck:
  enum Change derives CanEqual:
    case Create, Update

  enum Filter derives CanEqual:
    case Recorded, Unrecorded

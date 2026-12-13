package com.histmersion
package domain.library.acquisition

import api.kernel.problem.Problem
import api.library.acquisition.{Candidate, Research, Worklist}
import domain.automation.subjects.{OpenWork, Proposal}

private[acquisition] object ProposalWire:
  private def count(value: Option[OpenWork.Number]): Option[Candidate.Count] =
    value.map(Candidate.Count.lift.carried(_))
  private def flag(value: Option[OpenWork.Flag]): Option[Candidate.OpenAccess] =
    value.map(Candidate.OpenAccess.lift.carried(_))
  private def labels(values: Vector[OpenWork.Text]): Vector[Worklist.Label] = values.map(Worklist.Label.lift.carried(_))

  def selection(s: Proposal.Selection): Research.Selection = Research.Selection(
    query = s.query.map(Worklist.Text.lift.carried(_)),
    topics = labels(s.topics),
    tags = labels(s.tags),
    status = labels(s.status),
    places = labels(s.places),
    authors = labels(s.authors),
    from = count(s.from),
    to = count(s.to),
    extraQueries = s.extraQueries.map(Worklist.Text.lift.carried(_))
  )

  def filter(f: Proposal.Filtered): Research.FilterProposal = Research.FilterProposal(
    slug = Worklist.Label.lift.carried(f.slug),
    filter = selection(f.filter),
    rationale = Worklist.Text.lift.carried(f.rationale),
    total = Candidate.Count.lift.carried(f.total),
    cited = Candidate.Count.lift.carried(f.cited),
    citedIn = Candidate.Count.lift.carried(f.citedIn),
    missed = f.missed.map(Worklist.Label.lift.carried(_)),
    sample = f.sample.map(Worklist.Label.lift.carried(_))
  )

  private def issue(i: OpenWork.Issue): Problem = Problem(
    group = Problem.Group.lift.carried(i.group),
    `case` = Problem.Case.lift.carried(i.kind),
    text = Problem.Text.lift.carried(i.text)
  )

  def articles(p: Proposal.Planned): Research.ArticlePlan = Research.ArticlePlan(
    goal = Worklist.Goal.lift.carried(p.goal),
    rationale = Worklist.Text.lift.carried(p.rationale),
    articles = p.articles.map(a =>
      Research.ProposedArticle(
        slug = Worklist.Label.lift.carried(a.slug),
        title = Worklist.Text.lift.carried(a.title),
        kind = Worklist.Label.lift.carried(a.kind),
        filter = selection(a.filter),
        why = Worklist.Text.lift.carried(a.why),
        hits = Candidate.Count.lift.carried(a.hits),
        overlap = Research.Ratio.lift.carried(a.overlap),
        overlapWith = a.overlapWith.map(Worklist.Label.lift.carried(_))
      )
    ),
    dropped = p.dropped.map(issue)
  )

  def article(d: Proposal.Draft): Research.Draft = Research.Draft(
    slug = Worklist.Label.lift.carried(d.slug),
    mode = Worklist.Label.lift.carried(d.mode),
    title = Worklist.Text.lift.carried(d.title),
    kind = Worklist.Label.lift.carried(d.kind),
    text = Worklist.Text.lift.carried(d.text),
    summary = d.summary.map(Worklist.Text.lift.carried(_)),
    section = d.section.map(Worklist.Text.lift.carried(_)),
    cited = d.cited.map(Worklist.Label.lift.carried(_)),
    notUsed = d.notUsed.map(Worklist.Label.lift.carried(_)),
    problems = d.problems.map(Worklist.Text.lift.carried(_)),
    filter = Worklist.Text.lift.carried(d.filter),
    reasons =
      d.reasons.map(r => Research.Reason(Worklist.Label.lift.carried(r.citekey), Worklist.Text.lift.carried(r.reason)))
  )

  private def configuration(c: Proposal.Configuration): Research.Configuration = Research.Configuration(
    maxRuns = count(c.maxRuns),
    maxOpen = count(c.maxOpen),
    rounds = count(c.rounds),
    maxRunsPerArticle = count(c.maxRunsPerArticle),
    noProgressRuns = count(c.noProgressRuns),
    reopenLimit = count(c.reopenLimit),
    cooldownMinutes = count(c.cooldownMinutes),
    lowWater = count(c.lowWater),
    refillBatch = count(c.refillBatch),
    maxFailures = count(c.maxFailures),
    budgetUsd = c.budgetUsd.map(Research.Ratio.lift.carried(_)),
    includeTags = c.includeTags.map(labels),
    includeGoal = c.includeGoal.map(Worklist.Goal.lift.carried(_)),
    models = c.models.map(
      _.map(m =>
        Research.Model(role = Worklist.Label.lift.carried(m.role), model = Worklist.Label.lift.carried(m.model))
      )
    ),
    staleAfterDays = count(c.staleAfterDays),
    inferFilter = flag(c.inferFilter),
    minSources = count(c.minSources),
    maxArticles = count(c.maxArticles),
    sweeps = c.sweeps.map(labels),
    autoIngest = flag(c.autoIngest),
    autoIngestPerDay = count(c.autoIngestPerDay),
    dailyUsd = c.dailyUsd.map(Research.Ratio.lift.carried(_)),
    autoApprove = flag(c.autoApprove),
    extendMinNew = count(c.extendMinNew)
  )

  def hint(h: Proposal.Hinted): Research.Hint = Research.Hint(
    managerId = Worklist.Label.lift.carried(h.managerId),
    hint = Research.ApprovalId.lift.carried(h.hint),
    text = Worklist.Text.lift.carried(h.text),
    effect = Research.Effect(
      action = Worklist.Label.lift.carried(h.effect.action),
      targets = h.effect.targets.map(Worklist.Label.lift.carried(_)),
      tag = h.effect.tag.map(Worklist.Label.lift.carried(_)),
      topic = h.effect.topic.map(Worklist.Label.lift.carried(_)),
      goal = h.effect.goal.map(Worklist.Goal.lift.carried(_)),
      until = h.effect.until.map(Worklist.Label.lift.carried(_)),
      untilSource = h.effect.untilSource.map(Worklist.Label.lift.carried(_)),
      priority = count(h.effect.priority),
      config = h.effect.config.map(configuration)
    ),
    by = Worklist.Label.lift.carried(h.by),
    why = Worklist.Text.lift.carried(h.why)
  )

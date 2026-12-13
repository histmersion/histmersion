package com.histmersion
package domain.library.acquisition

import api.kernel.problem.Problem
import api.library.acquisition.{Candidate, Research, Worklist as WireWorklist}
import domain.automation.subjects.{Approval, OpenWork, OpenWorkService, Proposal, Subject}
import domain.kernel.problem.Problems
import util.runtime.Live

final class OpenWorkControllers(service: OpenWorkService, automatic: Live[Set[Approval.Kind]]):
  def read(
      now: Worklist.Time,
      goal: Option[WireWorklist.Goal],
      kind: Option[Research.Kind]
  ): Either[Problems, Vector[(Research.Item, Worklist.Actor)]] =
    service.read(OpenWork.Time.lift.carried(now)).map { snapshot =>
      val decisions = snapshot.decisions
        .filter(d => goal.forall(g => d.subject.contains(Subject.lift.carried(g))))
        .map { decision =>
          val actor =
            if Set(Approval.Kind("goal-plan"), Approval.Kind("article-plan"), Approval.Kind("article-publish"))
                .contains(decision.kind) &&
              decision.checked.fold(automatic.current.contains(decision.kind))(_ == OpenWork.Flag(literal = true))
            then Worklist.Actor.Agents
            else Worklist.Actor.Person
          Research.Item.Decision(wire(decision), who(actor)) -> actor
        }
      val tasks = snapshot.tasks
        .filter(task => goal.forall(g => task.goal.contains(domain.automation.subjects.Goal.Slug.lift.carried(g))))
        .map { task =>
          val actor = person(task.actor)
          Research.Item.Task(
            WireWorklist.Id.lift.carried(task.id),
            WireWorklist.Text.lift.carried(task.text),
            who(actor),
            Some(AcquisitionControllers.creation(task.creator)),
            task.goal.map(WireWorklist.Goal.lift.carried(_))
          ) -> actor
        }
      val runs = if goal.isDefined then Vector.empty
      else
        snapshot.runs.map { run =>
          val actor = person(run.actor)
          Research.Item.PausedRun(
            WireWorklist.Job.lift.carried(run.run),
            WireWorklist.Label.lift.carried(run.pipeline),
            run.cause.map(issue =>
              Problem(
                Problem.Group.lift.carried(issue.group),
                Problem.Case.lift.carried(issue.kind),
                Problem.Text.lift.carried(issue.text)
              )
            ),
            run.resumes.map(at => WireWorklist.At.seconds(WireWorklist.At.lift.carried(at))),
            who(actor)
          ) -> actor
        }
      (if kind.forall(_ == Research.Kind("decision")) then decisions else Vector.empty) ++
        (if kind.forall(_ == Research.Kind("task")) then tasks else Vector.empty) ++
        (if kind.forall(_ == Research.Kind("run")) then runs else Vector.empty)
    }

  private def person(actor: OpenWork.Actor): Worklist.Actor = actor match
    case OpenWork.Actor.Owner  => Worklist.Actor.Person
    case OpenWork.Actor.Agents => Worklist.Actor.Agents

  private def who(actor: Worklist.Actor): Research.Actor = actor match
    case Worklist.Actor.Person => Research.Actor.Owner
    case Worklist.Actor.Agents => Research.Actor.Agents

  private def wire(d: OpenWork.Decision): Research.Approval = Research.Approval(
    id = Research.ApprovalId.lift.carried(d.id),
    runId = d.run.map(WireWorklist.Job.lift.carried(_)),
    kind = Research.Kind.lift.carried(d.kind),
    citekey = d.citekey.map(WireWorklist.Label.lift.carried(_)).getOrElse(WireWorklist.Label("")),
    status = d.status.map(WireWorklist.Label.lift.carried(_)),
    current = d.current.map(WireWorklist.Label.lift.carried(_)),
    edgeKind = d.edgeKind.map(WireWorklist.Label.lift.carried(_)),
    target = d.target.map(WireWorklist.Label.lift.carried(_)),
    evidence = d.evidence.map(WireWorklist.Text.lift.carried(_)).getOrElse(WireWorklist.Text("")),
    quote = d.quote.map(WireWorklist.Text.lift.carried(_)),
    state = WireWorklist.Status("open"),
    note = d.note.map(WireWorklist.Text.lift.carried(_)),
    result = d.result.map(WireWorklist.Text.lift.carried(_)),
    createdAt = WireWorklist.At.seconds(WireWorklist.At.lift.carried(d.created)),
    decidedAt = d.decided.map(at => WireWorklist.At.seconds(WireWorklist.At.lift.carried(at))),
    subject = d.subject.map(WireWorklist.Label.lift.carried(_)),
    plan = d.plan.map(plan),
    article = d.payload.collect { case Proposal.Published(value) => ProposalWire.article(value) },
    filter = d.payload.collect { case Proposal.Filter(value) => ProposalWire.filter(value) },
    articles = d.payload.collect { case Proposal.Articles(value) => ProposalWire.articles(value) },
    hintEffect = d.payload.collect { case Proposal.Hint(value) => ProposalWire.hint(value) },
    creator = Some(AcquisitionControllers.creation(d.creator))
  )

  private def plan(p: OpenWork.Plan): Research.Plan = Research.Plan(
    goal = WireWorklist.Goal.lift.carried(p.goal),
    rationale = WireWorklist.Text.lift.carried(p.rationale),
    subGoals = p.subGoals.map(g =>
      Research.SubGoal(
        WireWorklist.Goal.lift.carried(g.slug),
        WireWorklist.Text.lift.carried(g.title),
        g.notes.map(WireWorklist.Text.lift.carried(_)),
        g.tags.map(WireWorklist.Label.lift.carried(_))
      )
    ),
    queries = p.queries.map(WireWorklist.Text.lift.carried(_)),
    works = p.works.map(w =>
      Research.Work(
        doi = Candidate.Doi.lift.carried(w.doi),
        title = w.title.map(Candidate.Title.lift.carried(_)),
        year = w.year.map(Candidate.Count.lift.carried(_)),
        authors = w.authors.map(Candidate.Author.lift.carried(_)),
        citekey = w.citekey.map(WireWorklist.Label.lift.carried(_)),
        inCorpus = Candidate.OpenAccess.lift.carried(w.inCorpus),
        isOa = Candidate.OpenAccess.lift.carried(w.isOa),
        why = WireWorklist.Text.lift.carried(w.why)
      )
    ),
    dropped = p.dropped.map(WireWorklist.Text.lift.carried(_))
  )

package com.histmersion
package web.automation

import api.automation.agents.RunInfo
import api.automation.approvals.{Approval, ApprovalOperations}
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.explore.results.{Paged, Pages, Sidebar}
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.{Classes, Confirmation}
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.Router
import web.research.Research
import web.shell.Route

import com.raquo.laminar.api.L.*

import scala.scalajs.js.URIUtils.encodeURIComponent

final class DecisionsView(router: Router[Route], transport: Fetcher, settings: UiConfig):
  import DecisionsView.given

  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(ApprovalOperations, ApprovalOperations.ListApprovals, transport)
      val digest = Request.of(ApprovalOperations, ApprovalOperations.Digest, transport)
      val pages = Pages[Approval.Query, Approval.Page, Approval, Approval.Id, Approval.Id](
        request,
        page => (page.approvals, page.next)
      )
      val state = Var(Approval.Word.open)
      val kind = Var(Option.empty[Approval.Word])
      def first(): Unit =
        pages.ask(DecisionsView.query(state.now(), kind.now(), settings, before = None))
        digest.run(())
      def decided(): Unit = first()
      div(
        Classes.of(Class.ActivityPane),
        pages.binders,
        child <-- digest.state
          .map(_.shown)
          .distinct
          .map(_.fold(emptyNode)(found => summary(found, held, () => decided()))),
        div(
          Classes.of(Class.Toolbar),
          div(
            Classes.of(Class.BtnGroup),
            role := "group",
            aria.label := "Decision state",
            DecisionsView.states.map { shown =>
              button(
                typ := "button",
                Classes.of(Class.Btn, Class.BtnToggle),
                Classes.when(state.signal.map(_ == shown), Class.IsCurrent),
                aria.pressed <-- state.signal.map(_ == shown).map(_.toString),
                DecisionsView.stateLabel(shown),
                onClick --> { _ => state.set(shown); first() }
              )
            }
          ),
          select(
            Classes.of(Class.Field),
            aria.label := "Kind",
            children <-- pages.state
              .map(_.shown.toVector.flatMap(_.kinds.map(_.value)))
              .combineWith(kind.signal)
              .map((offered, chosen) => None +: (offered ++ chosen.toVector).distinct.map(Some(_)))
              .distinct
              .map(
                _.map(choice =>
                  option(
                    value := choice.fold("")(DecisionsView.written(_)),
                    selected := choice == kind.now(),
                    choice.fold("Every kind")(DecisionsView.kindLabel)
                  )
                )
              ),
            onChange.mapToValue --> { text => kind.set(RunSelection.entry[Approval.Word](text)); first() }
          ),
          Research.button("Refresh", () => first())
        ),
        p(
          Classes.bound(pages.state.map(Sidebar.statusClasses)),
          role := "status",
          child.text <-- pages.state.map(Sidebar.line[Approval.Page](_ => ""))
        ),
        child <-- pages.rows
          .map(_.rows.isEmpty)
          .combineWith(pages.state.map(_.shown.isDefined))
          .distinct
          .map((empty, answered) =>
            if empty && answered then p(Classes.of(Class.Status), "Nothing waits for you.") else emptyNode
          ),
        div(children <-- pages.rows.map(_.rows).split(_.id)((_, approval, _) => row(approval, held, () => decided()))),
        button(
          typ := "button",
          Classes.of(Class.Btn),
          "Show older",
          disabled <-- pages.rows.map(_.next.isEmpty),
          onClick --> (_ =>
            pages.more(cursor => DecisionsView.query(state.now(), kind.now(), settings, before = Some(cursor)))
          )
        ),
        onMountCallback(_ => first())
      )
    }

  def oldest(held: Entitlements, shown: Int): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(ApprovalOperations, ApprovalOperations.ListApprovals, transport)
      def load(): Unit = request.run(DecisionsView.query(Approval.Word.open, None, settings, before = None))
      div(
        p(
          Classes.bound(request.state.map(Sidebar.statusClasses)),
          child.text <-- request.state.map(Sidebar.line[Approval.Page](_ => ""))
        ),
        child <-- request.state.map(_.shown.map(page => DecisionsView.oldestFirst(page.approvals))).distinct.map {
          case None                       => emptyNode
          case Some(open) if open.isEmpty => p(Classes.of(Class.CardRow, Class.Muted), "Nothing waits for you.")
          case Some(open)                 =>
            div(open.take(shown).map(approval => row(approval, held, () => load())))
        },
        onMountCallback(_ => load())
      )
    }

  private def summary(digest: Approval.Digest, held: Entitlements, decided: () => Unit): HtmlElement =
    div(
      p(Classes.of(Class.Status), DecisionsView.digestLine(digest)),
      if digest.kinds.isEmpty then emptyNode
      else
        table(
          Classes.of(Class.DataTable),
          thead(tr(th("Kind"), th("Open"), th("Oldest"), th("Decided by"), th(""))),
          tbody(
            digest.kinds.map(group =>
              tr(
                td(DecisionsView.kindLabel(group.kind)),
                td(DecisionsView.written(group.count)),
                td(DecisionsView.written(group.oldest)),
                td(DecisionsView.written(group.decidedBy)),
                td(held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => decideAll(group, write, decided)))
              )
            )
          )
        )
    )

  private def decideAll(
      group: Approval.Group,
      allowed: Allowed[Permission.ResearchWrite],
      decided: () => Unit
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(ApprovalOperations, ApprovalOperations.DecideAll, transport)
    def bulk(decision: Approval.Word): Approval.Bulk =
      Approval.Bulk(
        decision = decision,
        kind = Some(group.kind),
        subject = None,
        ids = Some(group.ids),
        note = None,
        dryRun = None,
        limit = None
      )
    span(
      Classes.of(Class.BtnGroup),
      Confirmation(
        action = "Accept all",
        question =
          s"Accept all ${DecisionsView.written(group.count)} ${DecisionsView.kindLabel(group.kind)} decisions?",
        act = () => request.run(bulk(Approval.Word("approve")))
      ).element,
      Confirmation(
        action = "Reject all",
        question =
          s"Reject all ${DecisionsView.written(group.count)} ${DecisionsView.kindLabel(group.kind)} decisions?",
        act = () => request.run(bulk(Approval.Word("reject")))
      ).element,
      Research.status(request, (result: Approval.BulkResult) => DecisionsView.bulkLine(result)),
      Research.after(request, (_: Approval.BulkResult) => decided())
    )

  def row(approval: Approval, held: Entitlements, decided: () => Unit): HtmlElement =
    div(
      Classes.of(Class.CardRow, Class.DecisionRow),
      div(Classes.of(Class.DecisionQuestion), DecisionsView.question(approval)),
      div(
        Classes.of(Class.DecisionReason, Class.Muted),
        DecisionsView.reason(approval).map(text => span(s"Reason given: $text ")),
        approval.runId
          .flatMap(DecisionsView.run)
          .map(id => span("Proposed by ", a(Route.followed(Route.RunPage(id), router.go), "agent work"), ".")),
        DecisionsView.decidedLine(approval).map(text => span(" ", text))
      ),
      div(
        Classes.of(Class.BtnGroup),
        evidence(approval),
        if approval.state == Approval.Word.open then
          held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => decide(approval, write, decided))
        else emptyNode
      )
    )

  private def evidence(approval: Approval): Seq[HtmlElement] =
    DecisionsView.evidence(approval).map {
      case DecisionsView.Evidence.Page(label, address) => a(Classes.of(Class.Btn), href := address, label)
      case DecisionsView.Evidence.Inside(label, route) =>
        a(Classes.of(Class.Btn), Route.followed(route, router.go), label)
    }

  private def decide(approval: Approval, allowed: Allowed[Permission.ResearchWrite], decided: () => Unit): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(ApprovalOperations, ApprovalOperations.Decide, transport)
    val busy = request.state.map(DecisionsView.busy)
    span(
      Classes.of(Class.BtnGroup),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnPrimary),
        "Accept",
        disabled <-- busy,
        onClick --> (_ => request.run((approval.id, Approval.Word("approve"), Approval.Decision(note = None))))
      ),
      button(
        typ := "button",
        Classes.of(Class.Btn),
        "Reject",
        disabled <-- busy,
        onClick --> (_ => request.run((approval.id, Approval.Word("reject"), Approval.Decision(note = None))))
      ),
      Research.after(request, (_: Approval) => decided()),
      child <-- request.state
        .map(RunControls.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => span(Classes.of(Class.Status, Class.StatusFailed), role := "status", reason)))
    )

object DecisionsView:
  given Paged.Keyed[Approval, Approval.Id] = _.id

  enum Evidence derives CanEqual:
    case Page(label: String, address: String)
    case Inside(label: String, route: Route)

  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def states: Vector[Approval.Word] =
    Vector(
      Approval.Word.open,
      Approval.Word("approved"),
      Approval.Word("rejected"),
      Approval.Word("failed"),
      Approval.Word("all")
    )

  def stateLabel(state: Approval.Word): String =
    if state == Approval.Word.open then "Waiting"
    else if state == Approval.Word("approved") then "Accepted"
    else if state == Approval.Word("rejected") then "Rejected"
    else if state == Approval.Word("failed") then "Failed"
    else if state == Approval.Word("all") then "All"
    else written(state)

  def kindLabel(kind: Approval.Word): String = written(kind) match
    case "status-change"   => "source status"
    case "edge"            => "disagreement"
    case "article-publish" => "article publication"
    case "article-filter"  => "article filter"
    case "goal-plan"       => "goal plan"
    case "article-plan"    => "article plan"
    case "hint-effect"     => "hint"
    case other             => other.replace('-', ' ')

  def query(
      state: Approval.Word,
      kind: Option[Approval.Word],
      settings: UiConfig,
      before: Option[Approval.Id]
  ): Approval.Query =
    Approval.Query(
      state = Some(state),
      kind = kind,
      subject = None,
      goal = None,
      decidedBy = None,
      limit = Some(Approval.Count.lift.rewrapped(settings.pageSize)),
      before = before,
      upTo = None
    )

  def oldestFirst(approvals: Vector[Approval]): Vector[Approval] =
    approvals
      .filter(_.state == Approval.Word.open)
      .sortBy(approval => (written(approval.createdAt), written(approval.id).toLongOption))

  def question(approval: Approval): String =
    val subject = approval.subject.orElse(approval.citekey).fold("")(written(_))
    val kind = written(approval.kind)
    kind match
      case "status-change" =>
        s"Mark $subject as ${approval.status.fold("?")(written(_))}" +
          approval.current.fold("")(now => s" (now ${written(now)})") + "?"
      case "edge" =>
        s"Record that $subject ${approval.edgeKind.fold("?")(written(_))} ${approval.target.fold("?")(written(_))}?"
      case "article-publish" => s"Publish the article $subject?"
      case "article-filter"  => s"Give the article $subject its new filter?"
      case "goal-plan"       => s"Approve the plan of the goal $subject?"
      case "article-plan"    => s"Approve the article plan of $subject?"
      case "hint-effect"     => s"Let the hint act on the manager $subject?"
      case _                 => s"Accept the ${kindLabel(approval.kind)} $subject?"

  def reason(approval: Approval): Option[String] =
    approval.evidence
      .map(written(_))
      .filter(_.nonEmpty)
      .map(text => if text.length > 240 then s"${text.take(240)}…" else text)

  def decidedLine(approval: Approval): Option[String] =
    approval.decidedAt.map(at =>
      s"${stateLabel(approval.state)} ${written(at)}" + approval.decidedBy.fold("")(by => s" by ${written(by)}")
    )

  def run(id: Approval.Run): Option[RunInfo.Id] = summon[DomValue[RunInfo.Id]].read(written(id)).toOption

  private def page(path: String, value: Approval.Word): String = s"/$path/${encodeURIComponent(written(value))}"

  def evidence(approval: Approval): Vector[Evidence] =
    def source(label: String, key: Approval.Word): Evidence =
      Evidence.Page(label = label, address = page("source", key))
    val own = written(approval.kind) match
      case "status-change" =>
        approval.citekey.toVector.map(key => source("See the evidence", key))
      case "edge" =>
        approval.citekey.toVector.map(key => source("See the evidence", key)) ++
          approval.target.toVector.map(target => source("Compare the two", target))
      case "article-publish" | "article-filter" =>
        approval.subject.toVector.map(slug => Evidence.Page(label = "Read it first", address = page("article", slug)))
      case "goal-plan" | "article-plan" =>
        approval.subject.toVector.map(slug =>
          Evidence.Inside("Read the plan first", Route.GoalPage(Goal.Slug.lift.rewrapped(slug)))
        )
      case "hint-effect" =>
        approval.subject.toVector.map(id =>
          Evidence.Inside("See the manager", Route.ManagerPage(ManagerInfo.Id.lift.rewrapped(id)))
        )
      case _ => Vector.empty
    own

  def busy[O](state: Loaded[O]): Boolean = state match
    case Loaded.Loading(_)                                                                         => true
    case Loaded.Idle | Loaded.Ready(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => false

  def digestLine(digest: Approval.Digest): String =
    if digest.total == Approval.Count(0) then "Nothing waits for your decision."
    else s"${written(digest.total)} decisions wait for you."

  def bulkLine(result: Approval.BulkResult): String =
    s"${result.decided.size} of ${written(result.matched)} decided; ${result.failed.size} refused; ${written(result.left)} still open."

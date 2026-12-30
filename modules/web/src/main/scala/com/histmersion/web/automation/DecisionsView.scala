package com.histmersion
package web.automation

import api.automation.agents.RunInfo
import api.automation.approvals.{Approval, ApprovalOperations}
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.kernel.creator.Creation
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.instance.UiConfig
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.explore.results.{Paged, Pages, Sidebar}
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.{Classes, Confirmation}
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.Router
import web.research.Research
import web.shell.{ResearchSection, Route}

import com.raquo.laminar.api.L.*
import hearth.kindlings.jsoniterjson.Json
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Duration, Instant}
import java.util.Locale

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
      val decider = Var(Option.empty[Approval.Word])
      val subject = Var("")
      val picked = Var(Set.empty[Approval.Id])
      def first(): Unit =
        picked.set(Set.empty)
        pages.ask(
          DecisionsView.query(
            state.now(),
            kind = kind.now(),
            settings,
            before = None,
            subject = DecisionsView.subjectOf(subject.now()),
            decidedBy = decider.now()
          )
        )
        digest.run(())
      def decided(): Unit = first()
      val facets = pages.state.map(_.shown)
      val openShown = pages.rows.map(_.rows.filter(_.state == Approval.Word.open))
      div(
        Classes.of(Class.ApprovalsPane),
        pages.binders,
        child <-- digest.state
          .map(_.shown)
          .distinct
          .map(_.fold(emptyNode)(found => digestBar(found, chosen => { kind.set(Some(chosen)); first() }))),
        div(
          Classes.of(Class.Toolbar),
          div(
            Classes.of(Class.BtnGroup, Class.ApprovalsState),
            role := "group",
            aria.label := "Decision state",
            DecisionsView.states.map { shown =>
              button(
                typ := "button",
                Classes.of(Class.Btn, Class.BtnToggle),
                Classes.when(state.signal.map(_ == shown), Class.IsCurrent),
                aria.pressed <-- state.signal.map(_ == shown).map(_.toString),
                title := DecisionsView.stateMeaning(shown),
                DecisionsView.stateLabel(shown),
                child.text <-- facets.map(_.fold("")(page => DecisionsView.countOf(page, shown))),
                onClick --> { _ => state.set(shown); first() }
              )
            }
          ),
          Research.button("Refresh", () => first())
        ),
        div(
          Classes.of(Class.Toolbar, Class.ListFilters),
          span(Classes.of(Class.Muted), "Kind"),
          children <-- facets
            .map(_.fold(Vector.empty[Approval.Facet])(_.kinds))
            .combineWith(kind.signal)
            .map((offered, chosen) =>
              offered.map(facet =>
                button(
                  typ := "button",
                  Classes.of(Class.Fchip),
                  Classes.when(kind.signal.map(_.contains(facet.value)), Class.IsOn),
                  aria.pressed := chosen.contains(facet.value).toString,
                  title := DecisionsView.kindMeaning(facet.value),
                  s"${DecisionsView.kindLabel(facet.value)} ${DecisionsView.written(facet.count)}",
                  onClick --> { _ =>
                    kind.set(if chosen.contains(facet.value) then None else Some(facet.value)); first()
                  }
                )
              )
            ),
          span(Classes.of(Class.Muted), "decided by"),
          children <-- facets
            .map(_.fold(Vector.empty[Approval.Facet])(_.decidedBy))
            .combineWith(decider.signal)
            .map((offered, chosen) =>
              offered.map(facet =>
                button(
                  typ := "button",
                  Classes.of(Class.Fchip),
                  Classes.when(decider.signal.map(_.contains(facet.value)), Class.IsOn),
                  aria.pressed := chosen.contains(facet.value).toString,
                  title := DecisionsView.decidedByMeaning(facet.value),
                  s"${DecisionsView.written(facet.value)} ${DecisionsView.written(facet.count)}",
                  onClick --> { _ =>
                    decider.set(if chosen.contains(facet.value) then None else Some(facet.value)); first()
                  }
                )
              )
            ),
          input(
            typ := "search",
            Classes.of(Class.Field),
            placeholder := "subject: a goal, article, manager or citekey",
            aria.label := "Subject",
            controlled(value <-- subject.signal, onInput.mapToValue --> subject.writer),
            onChange --> (_ => first())
          )
        ),
        p(
          Classes.of(Class.Muted),
          "Changes agent runs proposed. Approving applies the change; rejecting keeps it on record and changes nothing."
        ),
        held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => bulkBar(openShown, picked, write, decided)),
        p(
          Classes.bound(pages.state.map(Sidebar.statusClasses)),
          role := "status",
          child.text <-- pages.state.map(Sidebar.line[Approval.Page](_ => ""))
        ),
        child <-- pages.rows
          .combineWith(facets, state.signal)
          .map((rows, page, shown) =>
            page.fold(emptyNode)(found =>
              if rows.rows.isEmpty then p(Classes.of(Class.Muted), "Nothing waits for a decision.")
              else
                p(
                  Classes.of(Class.Muted, Class.ListHeading),
                  DecisionsView.heading(rows.rows.size, found, shown, kind.now())
                )
            )
          ),
        ul(
          Classes.of(Class.ApprovalList),
          children <-- pages.rows
            .map(_.rows)
            .split(_.id)((_, approval, _) => item(approval, held, picked, () => decided()))
        ),
        button(
          typ := "button",
          Classes.of(Class.Btn),
          "Show older",
          disabled <-- pages.rows.map(_.next.isEmpty),
          onClick --> (_ =>
            pages.more(cursor =>
              DecisionsView.query(
                state.now(),
                kind = kind.now(),
                settings,
                before = Some(cursor),
                subject = DecisionsView.subjectOf(subject.now()),
                decidedBy = decider.now()
              )
            )
          )
        ),
        onMountCallback(_ => first())
      )
    }

  def card(held: Entitlements, shown: Int): HtmlElement =
    sectionTag(
      Classes.of(Class.Card, Class.ResearchDecisions),
      aria.label := "Needs your decision",
      held.allowed[Permission.ResearchRead].fold(Sidebar.refused) { allowed =>
        given Allowed[Permission.ResearchRead] = allowed
        val request = Request.of(ApprovalOperations, ApprovalOperations.ListApprovals, transport)
        val digest = Request.of(ApprovalOperations, ApprovalOperations.Digest, transport)
        val gathered = Var(Vector.empty[Approval])
        val open = Var(Option.empty[Vector[Approval]])
        def load(): Unit =
          gathered.set(Vector.empty)
          request.run(DecisionsView.query(Approval.Word.open, kind = None, settings, before = None, subject = None))
          digest.run(())
        div(
          div(
            Classes.of(Class.CardHead),
            h2("Needs your decision"),
            span(Classes.of(Class.Muted), child.text <-- digest.state.map(_.shown.fold("")(DecisionsView.waitedLine))),
            a(
              Classes.of(Class.CardLink),
              Route.followed(Route.Research(ResearchSection.Decisions), router.go),
              "All decisions"
            )
          ),
          p(
            Classes.bound(request.state.map(Sidebar.statusClasses)),
            child.text <-- request.state.map(Sidebar.line[Approval.Page](_ => ""))
          ),
          request.state --> {
            case Loaded.Ready(page) =>
              val all = gathered.now() ++ page.approvals
              gathered.set(all)
              page.next match
                case Some(cursor) =>
                  request.run(
                    DecisionsView.query(
                      Approval.Word.open,
                      kind = None,
                      settings,
                      before = Some(cursor),
                      subject = None
                    )
                  )
                case None => open.set(Some(DecisionsView.oldestFirst(all)))
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          },
          child <-- open.signal.distinct.map {
            case None                         => emptyNode
            case Some(found) if found.isEmpty => p(Classes.of(Class.CardRow, Class.Muted), "Nothing waits for you.")
            case Some(found)                  =>
              div(found.take(shown).map(approval => row(approval, held, () => load())))
          },
          onMountCallback(_ => load())
        )
      }
    )

  private def digestBar(digest: Approval.Digest, pick: Approval.Word => Unit): HtmlElement =
    if digest.total == Approval.Count(0) && digest.heldForPerson == Approval.Count(0) then
      div(Classes.of(Class.ApprovalsDigest))
    else
      div(
        Classes.of(Class.ApprovalsDigest),
        p(Classes.of(Class.Muted), DecisionsView.digestLine(digest)),
        DecisionsView.goalPlansLine(digest).map(line => p(Classes.of(Class.Muted), line)),
        div(
          Classes.of(Class.BtnGroup),
          digest.kinds.map(group =>
            button(
              typ := "button",
              Classes.of(Class.Btn),
              title := DecisionsView.kindMeaning(group.kind),
              DecisionsView.groupLine(group),
              onClick --> (_ => pick(group.kind))
            )
          )
        )
      )

  private def bulkBar(
      openShown: Signal[Vector[Approval]],
      picked: Var[Set[Approval.Id]],
      allowed: Allowed[Permission.ResearchWrite],
      decided: () => Unit
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(ApprovalOperations, ApprovalOperations.DecideAll, transport)
    val targets = openShown.combineWith(picked.signal).map((open, chosen) => open.filter(row => chosen(row.id)))
    def bulk(decision: Approval.Word, chosen: Vector[Approval]): Approval.Bulk =
      Approval.Bulk(
        decision = decision,
        kind = None,
        subject = None,
        ids = Some(chosen.map(_.id)),
        note = None,
        dryRun = None,
        limit = None
      )
    div(
      Classes.of(Class.BtnGroup, Class.ApprovalsBulk),
      Classes.when(openShown.map(_.isEmpty), Class.IsHidden),
      button(
        typ := "button",
        Classes.of(Class.Btn),
        child.text <-- openShown.map(open => s"select all ${open.size} shown"),
        onClick(_.sample(openShown)) --> (open => picked.set(open.map(_.id).toSet))
      ),
      button(
        typ := "button",
        Classes.of(Class.Btn),
        disabled <-- targets.map(_.isEmpty),
        "unselect",
        onClick --> (_ => picked.set(Set.empty))
      ),
      child <-- targets.map { chosen =>
        span(
          Classes.of(Class.BtnGroup),
          Confirmation(
            action = s"Approve selected (${chosen.size})",
            question = DecisionsView.confirmText(Approval.Word("approve"), chosen),
            act = () => if chosen.nonEmpty then request.run(bulk(Approval.Word("approve"), chosen))
          ).element,
          Confirmation(
            action = s"Reject selected (${chosen.size})",
            question = DecisionsView.confirmText(Approval.Word("reject"), chosen),
            act = () => if chosen.nonEmpty then request.run(bulk(Approval.Word("reject"), chosen))
          ).element
        )
      },
      Research.status(request, (result: Approval.BulkResult) => DecisionsView.bulkLine(result)),
      Research.after(request, (_: Approval.BulkResult) => decided())
    )

  private def item(
      approval: Approval,
      held: Entitlements,
      picked: Var[Set[Approval.Id]],
      decided: () => Unit
  ): HtmlElement =
    li(
      Classes.of(Class.JobRow, Class.ApprovalRow),
      if approval.state == Approval.Word.open && held.allowed[Permission.ResearchWrite].isDefined then
        input(
          typ := "checkbox",
          Classes.of(Class.ApprovalPick),
          aria.label := s"select approval ${DecisionsView.written(approval.id)}",
          checked <-- picked.signal.map(_(approval.id)),
          onClick.mapToChecked --> (on =>
            picked.update(chosen => if on then chosen + approval.id else chosen - approval.id)
          )
        )
      else emptyNode,
      span(
        Classes.of(Class.JobState),
        Classes.of(DecisionsView.stateClass(approval.state)*),
        DecisionsView.stateLabel(approval.state)
      ),
      div(
        Classes.of(Class.JobMain),
        div(Classes.of(Class.JobSubject, Class.ApprovalChange), change(approval)),
        DecisionsView
          .shownEvidence(approval)
          .fold(emptyNode)(text => p(Classes.of(Class.ApprovalEvidence), text)),
        DecisionsView
          .creatorLine(approval)
          .fold(emptyNode)(text => p(Classes.of(Class.ItemProvenance, Class.Muted), text)),
        proposal(approval),
        approval.quote
          .map(DecisionsView.written(_))
          .filter(_.nonEmpty)
          .fold(emptyNode)(text => blockQuote(Classes.of(Class.ApprovalQuote), text)),
        approval.note
          .map(DecisionsView.written(_))
          .filter(_.nonEmpty)
          .fold(emptyNode)(text => p(Classes.of(Class.Muted), s"note: $text")),
        approval.result
          .map(DecisionsView.written(_))
          .filter(_.nonEmpty)
          .fold(emptyNode)(text => p(Classes.of(Class.Muted), text)),
        div(
          Classes.of(Class.JobMeta, Class.Muted),
          span(s"#${DecisionsView.written(approval.id)}"),
          approval.runId
            .flatMap(DecisionsView.run)
            .zip(approval.runId)
            .fold(emptyNode)((id, run) =>
              span(" · ", a(Route.followed(Route.RunPage(id), router.go), s"run ${DecisionsView.written(run).take(8)}"))
            ),
          span(s" · ${DecisionsView.kindLabel(approval.kind)}"),
          span(s" · proposed ${DecisionsView.written(approval.createdAt)}"),
          DecisionsView.decidedLine(approval).fold(emptyNode)(text => span(s" · $text"))
        ),
        div(
          Classes.of(Class.BtnGroup, Class.ApprovalActions),
          evidence(approval),
          if approval.state == Approval.Word.open then
            held
              .allowed[Permission.ResearchWrite]
              .fold(emptyNode)(write => decide(approval, write, decided, DecisionsView.Form.Noted))
          else emptyNode
        )
      )
    )

  private def sourceLink(citekey: String): HtmlElement =
    a(href := s"/source/${encodeURIComponent(citekey)}", citekey)

  private def proposal(approval: Approval): Node =
    val fields = DecisionsView.fields(approval.proposal)
    DecisionsView.written(approval.kind) match
      case "goal-plan"       => planBlock(fields)
      case "article-publish" => draftBlock(fields)
      case _                 => emptyNode

  private def planBlock(plan: Map[String, Json]): HtmlElement =
    val subGoals = DecisionsView.objects(plan, "subGoals")
    val queries = DecisionsView.lines(plan, "queries")
    val works = DecisionsView.objects(plan, "works")
    val dropped = DecisionsView.lines(plan, "dropped")
    div(
      Classes.of(Class.ApprovalPlan),
      DecisionsView.text(plan, "rationale").filter(_.nonEmpty).map(text => p(Classes.of(Class.ApprovalEvidence), text)),
      if subGoals.isEmpty then emptyNode
      else
        div(
          h5("Sub-goals"),
          ul(
            subGoals.map(sub =>
              li(
                code(DecisionsView.text(sub, "slug").fold("?")(identity)),
                s" — ${DecisionsView.text(sub, "title").fold("?")(identity)}",
                DecisionsView
                  .text(sub, "notes")
                  .filter(_.nonEmpty)
                  .map(notes => span(Classes.of(Class.Muted), s": $notes"))
              )
            )
          )
        )
      ,
      if queries.isEmpty then emptyNode else div(h5("Search queries"), ul(queries.map(query => li(query)))),
      if works.isEmpty then emptyNode
      else
        div(
          h5("Works"),
          ul(works.map { work =>
            val doi = DecisionsView.text(work, "doi")
            li(
              DecisionsView.text(work, "title").orElse(doi).fold("?")(identity),
              s" (${DecisionsView.text(work, "year").fold("n.d.")(identity)}) ",
              doi.map(found => a(href := s"${DecisionsView.written(settings.doiResolver)}$found", found)),
              if DecisionsView.flag(work, "inCorpus") then
                span(" — in the corpus as ", DecisionsView.text(work, "citekey").fold(span("?"))(sourceLink))
              else
                span(
                  Classes.of(Class.Muted),
                  if DecisionsView.flag(work, "isOa") then " — to acquire (open access)" else " — to acquire"
                )
              ,
              DecisionsView.text(work, "why").filter(_.nonEmpty).map(why => div(Classes.of(Class.Muted), why))
            )
          })
        )
      ,
      if dropped.isEmpty then emptyNode
      else
        detailsTag(
          summaryTag(s"dropped by code (${dropped.size})"),
          ul(dropped.map(text => li(Classes.of(Class.Muted), text)))
        )
    )

  private def draftBlock(draft: Map[String, Json]): HtmlElement =
    val problems = DecisionsView.lines(draft, "problems")
    val notUsed = DecisionsView.lines(draft, "notUsed")
    div(
      Classes.of(Class.ApprovalDraft),
      p(Classes.of(Class.Muted), DecisionsView.draftLine(draft)),
      p(
        if problems.isEmpty then Classes.of(Class.FormOk) else Classes.of(Class.RunPaused),
        DecisionsView.selfCheck(problems.size)
      ),
      if problems.isEmpty then emptyNode else ul(problems.map(problem => li(problem))),
      if notUsed.isEmpty then emptyNode
      else
        detailsTag(
          summaryTag(s"not used (${notUsed.size})"),
          ul(notUsed.map(text => li(Classes.of(Class.Muted), text)))
        )
      ,
      DecisionsView
        .text(draft, "text")
        .map(text => detailsTag(summaryTag("the text"), pre(Classes.of(Class.TraceBody, Class.DraftText), text)))
    )

  private def change(approval: Approval): HtmlElement =
    def source(key: Approval.Word): HtmlElement = sourceLink(DecisionsView.written(key))
    DecisionsView.written(approval.kind) match
      case "edge" =>
        span(
          approval.citekey.fold(span("?"))(source),
          s" ${approval.edgeKind.fold("?")(kind => DecisionsView.written(kind).replace('_', ' '))} ",
          approval.target.fold(span("?"))(source)
        )
      case "status-change" =>
        span(
          "status of ",
          approval.citekey.fold(span("?"))(source),
          s": ${approval.current.fold("?")(DecisionsView.written(_))} → ",
          strong(approval.status.fold("?")(DecisionsView.written(_)))
        )
      case "article-publish" =>
        val subject = approval.subject.fold("?")(DecisionsView.written(_))
        if DecisionsView.text(DecisionsView.fields(approval.proposal), "mode").contains("create") then
          span("publish the new article ", strong(subject))
        else span("append a section to ", a(href := s"/article/${encodeURIComponent(subject)}", subject))
      case "goal-plan" =>
        span(
          "Plan for the goal ",
          approval.subject.fold(span("?"))(slug =>
            a(
              Route.followed(Route.GoalPage(Goal.Slug.lift.rewrapped(slug)), router.go),
              DecisionsView.written(slug)
            )
          )
        )
      case _ => span(DecisionsView.describe(approval))

  def row(approval: Approval, held: Entitlements, decided: () => Unit): HtmlElement =
    div(
      Classes.of(Class.CardRow, Class.DecisionRow),
      div(Classes.of(Class.DecisionQuestion), DecisionsView.question(approval)),
      div(
        Classes.of(Class.DecisionReason, Class.Muted),
        DecisionsView.reason(approval).map(text => span(s"Reason given: $text ")),
        approval.runId
          .flatMap(DecisionsView.run)
          .zip(approval.runId)
          .map((id, run) =>
            span("Proposed by ", a(Route.followed(Route.RunPage(id), router.go), DecisionsView.proposer(run)), ".")
          ),
        DecisionsView.decidedLine(approval).map(text => span(" ", text))
      ),
      div(
        Classes.of(Class.BtnGroup),
        evidence(approval),
        if approval.state == Approval.Word.open then
          held
            .allowed[Permission.ResearchWrite]
            .fold(emptyNode)(write => decide(approval, write, decided, DecisionsView.Form.Quick))
        else emptyNode
      )
    )

  private def evidence(approval: Approval): Seq[HtmlElement] =
    DecisionsView.evidence(approval).map {
      case DecisionsView.Evidence.Page(label, address) => a(Classes.of(Class.Btn), href := address, label)
      case DecisionsView.Evidence.Inside(label, route) =>
        a(Classes.of(Class.Btn), Route.followed(route, router.go), label)
    }

  private def decide(
      approval: Approval,
      allowed: Allowed[Permission.ResearchWrite],
      decided: () => Unit,
      form: DecisionsView.Form
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(ApprovalOperations, ApprovalOperations.Decide, transport)
    val busy = request.state.map(DecisionsView.busy)
    val note = Var("")
    def decision(word: Approval.Word): Unit =
      request.run((approval.id, word, Approval.Decision(note = DecisionsView.subjectOf(note.now()))))
    span(
      Classes.of(Class.BtnGroup),
      form match
        case DecisionsView.Form.Noted =>
          input(
            typ := "text",
            Classes.of(Class.Field),
            placeholder := "note (optional)",
            aria.label := "Note",
            controlled(value <-- note.signal, onInput.mapToValue --> note.writer)
          )
        case DecisionsView.Form.Quick => emptyNode
      ,
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnPrimary),
        form match
          case DecisionsView.Form.Noted => "Approve"
          case DecisionsView.Form.Quick => "Accept"
        ,
        disabled <-- busy,
        onClick --> (_ => decision(Approval.Word("approve")))
      ),
      button(
        typ := "button",
        Classes.of(Class.Btn),
        "Reject",
        disabled <-- busy,
        onClick --> (_ => decision(Approval.Word("reject")))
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

  enum Form derives CanEqual:
    case Quick, Noted

  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def fields(json: Json): Map[String, Json] = json match
    case Json.Obj(found)                                                    => found.fields.toMap
    case Json.Arr(_) | Json.Str(_) | Json.Num(_) | Json.Bool(_) | Json.Null => Map.empty

  def line(json: Json): Option[String] = json match
    case Json.Str(text)   => Some(text)
    case Json.Num(number) => number.toBigDecimal.map(_.bigDecimal.stripTrailingZeros.toPlainString)
    case Json.Bool(flag)  => Some(flag.toString)
    case Json.Obj(found)  =>
      val named = found.fields.toMap
      Vector("reason", "text", "why", "title")
        .flatMap(name => named.get(name).flatMap(line))
        .headOption
        .map(text => named.get("citekey").flatMap(line).fold(text)(citekey => s"$citekey: $text"))
    case Json.Arr(_) | Json.Null => None

  def text(found: Map[String, Json], name: String): Option[String] = found.get(name).flatMap(line)

  def lines(found: Map[String, Json], name: String): Vector[String] = found.get(name) match
    case Some(Json.Arr(values)) => values.flatMap(line)
    case _                      => Vector.empty

  def objects(found: Map[String, Json], name: String): Vector[Map[String, Json]] = found.get(name) match
    case Some(Json.Arr(values)) => values.map(fields).filter(_.nonEmpty)
    case _                      => Vector.empty

  def flag(found: Map[String, Json], name: String): Boolean = found.get(name).contains(Json.Bool(true))

  def shownEvidence(approval: Approval): Option[String] =
    val proposed = fields(approval.proposal)
    val rationale = text(proposed, "rationale")
    approval.evidence
      .map(written(_))
      .filter(_.nonEmpty)
      .filterNot(evidence => written(approval.kind) == "goal-plan" && rationale.contains(evidence))
      .orElse(Option.when(written(approval.kind) == "article-publish")(text(proposed, "summary")).flatten)
      .filter(_.nonEmpty)

  def selfCheck(problems: Int): String =
    if problems == 0 then "The code self-check found nothing."
    else
      s"The code self-check still found $problems problem${
          if problems == 1 then "" else "s"
        } after the writer's last attempt:"

  def draftLine(draft: Map[String, Json]): String =
    val cited = draft.get("cited") match
      case Some(Json.Arr(values)) => values.size
      case _                      => 0
    Vector(
      text(draft, "kind"),
      text(draft, "title").map(title => s"\"$title\""),
      text(draft, "section").map(section => s"under $section"),
      Some(s"cites $cited source${if cited == 1 then "" else "s"}"),
      text(draft, "filter")
    ).flatten.mkString(" · ")

  def decidedByMeaning(by: Approval.Word): String = written(by) match
    case "person"    => "Decided by a person: every decision that is not the autopilot's or an automatic one."
    case "autopilot" => "Decided by the autopilot's code checks, within the day's cap, with no person involved."
    case "auto"      => "Applied the moment it was proposed: its kind is set to be approved automatically."
    case other       => other

  def states: Vector[Approval.Word] =
    Vector(
      Approval.Word.open,
      Approval.Word("approved"),
      Approval.Word("rejected"),
      Approval.Word("failed"),
      Approval.Word("all")
    )

  def stateLabel(state: Approval.Word): String = written(state) match
    case "open"     => "Needs a decision"
    case "approved" => "Approved"
    case "rejected" => "Rejected"
    case "failed"   => "Failed"
    case "all"      => "All"
    case other      => other

  def stateMeaning(state: Approval.Word): String = written(state) match
    case "open"     => "Waiting for a decision: approve it to apply the change, or reject it."
    case "approved" => "Approved, and the change applied."
    case "rejected" => "Rejected: kept on record, and nothing changed."
    case "failed"   =>
      "Approved, but applying it failed (its subject had changed or was gone); the reason is on its row."
    case "all" => "Every approval, whatever its state."
    case other => other

  def stateClass(state: Approval.Word): Vector[Class] = written(state) match
    case "open"     => Vector(Class.StateOpen)
    case "approved" => Vector(Class.StateApproved)
    case "rejected" => Vector(Class.StateRejected)
    case "failed"   => Vector(Class.StateFailed)
    case _          => Vector.empty

  def kindLabel(kind: Approval.Word): String = written(kind) match
    case "status-change"   => "Change a source's status"
    case "edge"            => "Link two sources"
    case "article-publish" => "Make an article readable"
    case "article-filter"  => "Set an article's filter"
    case "goal-plan"       => "Plan a goal"
    case "article-plan"    => "Plan new articles"
    case "hint-effect"     => "Act on a hint"
    case other             => other.replace('-', ' ')

  def kindMeaning(kind: Approval.Word): String = written(kind) match
    case "goal-plan" =>
      "A research goal's plan: its sub-goals, search queries and works to read. " +
        "Approving creates them; that unblocks proposing the goal's articles."
    case "article-plan" =>
      "Which new articles a goal needs (propose-articles). " +
        "Approving unblocks its seeding manager to write drafts of them."
    case "article-publish" =>
      "Makes the draft an agent wrote (compile-article) readable as an article, " +
        "not yet reviewed (or appends its section). Approving unblocks its review."
    case "article-filter" =>
      "An article's coverage filter: which sources it should account for. " +
        "Approving records it on the article; its review waits for this decision."
    case "edge"          => "A link between two sources a run found: one challenges, refutes or updates the other."
    case "status-change" => "A source's status (current, contested, superseded…) a run proposes to change."
    case "hint-effect"   => "What a manager would do on a hint a person gave it."
    case other           => other

  def countOf(page: Approval.Page, state: Approval.Word): String =
    val counts = page.states.map(facet => written(facet.value) -> written(facet.count).toIntOption.fold(0)(identity))
    val total =
      if state == Approval.Word("all") then counts.map(_._2).sum
      else counts.find(_._1 == written(state)).fold(0)(_._2)
    if total > 0 then s" ${grouped(total)}" else ""

  def grouped(count: Int): String =
    count.toString.reverse.grouped(3).mkString(",").reverse

  def heading(shown: Int, page: Approval.Page, state: Approval.Word, kind: Option[Approval.Word]): String =
    val total = countOf(page, state).trim
    val qualifiers = (Option.when(state != Approval.Word("all"))(stateLabel(state)) ++ kind.map(kindLabel)).toVector
    val of = if total.nonEmpty && total != shown.toString then s"Latest $shown of $total" else s"$shown"
    (Vector(s"$of approvals") ++ qualifiers).mkString(" · ")

  def groupLine(group: Approval.Group): String =
    s"${kindLabel(group.kind)} ${written(group.count)} (oldest ${written(group.oldest).take(10)})" +
      (written(group.decidedBy) match
        case "checked" => " · the autopilot's checks decide them within the day's cap"
        case "waits"   => " · waiting: nobody needs to decide them now"
        case _         => " · a person decides")

  def confirmText(decision: Approval.Word, chosen: Vector[Approval]): String =
    val kinds = chosen
      .groupMapReduce(_.kind)(_ => 1)(_ + _)
      .toVector
      .sortBy(-_._2)
      .map((kind, count) => s"$count ${kindLabel(kind).toLowerCase(Locale.ROOT)}")
      .mkString(", ")
    val verb = if decision == Approval.Word("approve") then "Approve" else "Reject"
    s"$verb ${chosen.size} approval${if chosen.size == 1 then "" else "s"} ($kinds)?"

  def subjectOf(text: String): Option[Approval.Word] =
    summon[DomValue[Approval.Word]].read(text.trim).toOption.filter(word => written(word).nonEmpty)

  def creatorLine(approval: Approval): Option[String] =
    val creator = approval.creator
    val who = creator.kind match
      case Creation.Kind.Manual                               => Some("a person")
      case Creation.Kind.Unattributed | Creation.Kind.Unknown => None
      case Creation.Kind.Automated                            =>
        Some(
          creator.agent.fold("an automation")(agent =>
            agent.kind match
              case Creation.Agent.Runner.Model => "a model"
              case Creation.Agent.Runner.Code  => "code"
          )
        )
    who.map(by =>
      s"Created by $by" +
        creator.workflow.fold("")(flow => s" in workflow ${written(flow)}") +
        creator.plugin.fold("")(plugin => s" of ${written(plugin)}") +
        creator.surface.fold("")(surface => s" via ${surfaceWord(surface)}")
    )

  def surfaceWord(surface: Creation.Surface): String = surface match
    case Creation.Surface.Rest     => "the REST API"
    case Creation.Surface.Mcp      => "MCP"
    case Creation.Surface.Cli      => "the command line"
    case Creation.Surface.Web      => "the web page"
    case Creation.Surface.Internal => "the server itself"

  def query(
      state: Approval.Word,
      kind: Option[Approval.Word],
      settings: UiConfig,
      before: Option[Approval.Id],
      subject: Option[Approval.Word],
      decidedBy: Option[Approval.Word] = None
  ): Approval.Query =
    Approval.Query(
      state = Some(state),
      kind = kind,
      subject = subject,
      goal = None,
      decidedBy = decidedBy,
      limit = Some(Approval.Count.lift.rewrapped(settings.pageSize)),
      before = before,
      upTo = None
    )

  def oldestFirst(approvals: Vector[Approval]): Vector[Approval] =
    approvals
      .filter(_.state == Approval.Word.open)
      .sortBy(approval => (written(approval.createdAt), written(approval.id).toLongOption))

  def question(approval: Approval): String =
    val described = describe(approval)
    s"${described.take(1).toUpperCase(Locale.ROOT)}${described.drop(1)}?"

  def describe(approval: Approval): String =
    val citekey = approval.citekey.fold("?")(written(_))
    val subject = approval.subject.orElse(approval.citekey).fold("?")(written(_))
    written(approval.kind) match
      case "status-change" =>
        s"status of $citekey: ${approval.current.fold("?")(written(_))} → ${approval.status.fold("?")(written(_))}"
      case "edge" =>
        s"$citekey ${approval.edgeKind.fold("?")(kind => written(kind).replace('_', ' '))} " +
          approval.target.fold("?")(written(_))
      case "article-publish" => s"publish the article $subject"
      case "article-filter"  => s"record the coverage filter of $subject"
      case "goal-plan"       => s"plan for goal $subject"
      case "article-plan"    => s"compile new articles for goal $subject"
      case "hint-effect"     => s"manager $subject: an action"
      case other             => s"$other on $subject"

  def proposer(id: Approval.Run): String = s"agent work ${written(id).take(8)}"

  private object Stamp extends Newtype[Instant, Pure]:
    def instant(at: Approval.At): Instant = unwrap(lift.carried[Approval.At, Pure](at))

  def waited(span: Duration): String =
    if span.toHours < 1 then "less than an hour"
    else if span.toHours == 1 then "1 hour"
    else if span.toDays < 2 then s"${span.toHours} hours"
    else s"${span.toDays} days"

  def waitedLine(digest: Approval.Digest): String =
    digest.kinds.map(group => Stamp.instant(group.oldest)).minOption match
      case None         => ""
      case Some(oldest) =>
        s"${written(digest.total)} · oldest waiting ${waited(Duration.between(oldest, Stamp.instant(digest.at)))}"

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
    if digest.total == Approval.Count(0) && digest.heldForPerson == Approval.Count(0) then
      "Nothing waits for your decision."
    else
      s"Waiting for a person: ${written(digest.total)} approvals" +
        (if digest.heldForPerson == Approval.Count(0) then ""
         else
           val held = written(digest.heldForPerson)
           s", $held manager ${if held == "1" then "item" else "items"} held for a person") +
        " — pick a kind, then decide the shown ones at once."

  def goalPlansLine(digest: Approval.Digest): Option[String] =
    digest.goalPlansWait.map(wait => s"${written(wait).capitalize}; a person may still approve one.")

  def bulkLine(result: Approval.BulkResult): String =
    s"${result.decided.size} of ${written(result.matched)} decided; ${result.failed.size} refused; ${written(result.left)} still open."

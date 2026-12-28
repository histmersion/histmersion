package com.histmersion
package web.research

import api.automation.agents.RunInfo
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.automation.worklists.{QueueItem, QueueOperations}
import api.kernel.operation.Permission
import api.kernel.problem.Problem
import api.kernel.style.Class
import api.library.acquisition.{AcquisitionOperations, Research as Open, Worklist}
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.Router
import web.shell.{ResearchSection, Route}

import com.raquo.laminar.api.L.{button as buttonTag, *}
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Instant, Period}
import java.util.Locale

import scala.scalajs.js.URIUtils.encodeURIComponent

final class StateView(router: Router[Route], transport: Fetcher):
  import StateView.*

  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.LibraryRead].fold(Research.refused) { allowed =>
      given Allowed[Permission.LibraryRead] = allowed
      val state = Request.of(AcquisitionOperations, AcquisitionOperations.State, transport)
      val words = Var("")
      val expanded = Var(Set.empty[Worklist.Id])
      val loaded = state.state.map(_.shown)
      val filtered = loaded.combineWith(words.signal).map((found, typed) => found.map(narrowed(_, typed)))
      def load(): Unit = state.run((None, None, None))
      div(
        Classes.of(Class.ResearchState),
        h1(Classes.of(Class.PageTitle), "State"),
        div(
          Classes.of(Class.StateHead),
          h2(Classes.of(Class.StateTotals), child.text <-- loaded.map(_.fold("Loading…")(found => totals(found)))),
          input(
            typ := "search",
            Classes.of(Class.Field, Class.StateFilter),
            placeholder := "Filter by text",
            aria.label := "Filter the open items",
            onInput.mapToValue --> words.writer
          )
        ),
        Research.status(state, (_: Open.State) => ""),
        waiting(filtered, expanded, held, () => load()),
        theirs(filtered, expanded, held, () => load()),
        acquisitions(filtered, expanded),
        onMountCallback(_ => load())
      )
    }

  private def waiting(
      filtered: Signal[Option[Open.State]],
      expanded: Var[Set[Worklist.Id]],
      held: Entitlements,
      reload: () => Unit
  )(using Allowed[Permission.LibraryRead]): HtmlElement =
    val owner = filtered.map(_.fold(Vector.empty[(Step, Vector[Open.Item])])(owned))
    sectionTag(
      Classes.of(Class.Card, Class.StateWaiting),
      aria.label := "Waiting for you",
      div(Classes.of(Class.CardHead), h2("Waiting for you")),
      child <-- owner.map(found =>
        if found.isEmpty then p(Classes.of(Class.CardRow, Class.Muted), "Nothing waits for you.") else emptyNode
      ),
      Step.values.toVector.map(step =>
        group(step.wording, owner.map(_.find(_._1 == step).fold(Vector.empty)(_._2)), expanded, held, reload)
      )
    )

  private def theirs(
      filtered: Signal[Option[Open.State]],
      expanded: Var[Set[Worklist.Id]],
      held: Entitlements,
      reload: () => Unit
  )(using Allowed[Permission.LibraryRead]): HtmlElement =
    val agents = filtered.map(_.fold(Vector.empty[(When, Vector[Open.Item])])(handled))
    sectionTag(
      Classes.of(Class.Card, Class.StateAgents),
      aria.label := "Agents will handle",
      div(Classes.of(Class.CardHead), h2("Agents will handle")),
      child <-- agents.map(found =>
        if found.isEmpty then p(Classes.of(Class.CardRow, Class.Muted), "Nothing for the agents.") else emptyNode
      ),
      When.values.toVector.map(when =>
        group(when.wording, agents.map(_.find(_._1 == when).fold(Vector.empty)(_._2)), expanded, held, reload)
      )
    )

  private def group(
      title: String,
      items: Signal[Vector[Open.Item]],
      expanded: Var[Set[Worklist.Id]],
      held: Entitlements,
      reload: () => Unit
  )(using Allowed[Permission.LibraryRead]): HtmlElement =
    div(
      Classes.of(Class.StateGroup),
      Classes.when(items.map(_.isEmpty), Class.IsEmpty),
      h3(
        Classes.of(Class.StateGroupHead),
        title,
        " ",
        span(Classes.of(Class.Muted), child.text <-- items.map(found => found.size.toString))
      ),
      children <-- items.map(_.take(perGroup)).split(key)((_, first, _) => row(first, expanded, held, reload)),
      child <-- items.map(found =>
        if found.size > perGroup then
          p(Classes.of(Class.CardRow, Class.Muted), s"and ${found.size - perGroup} more: type to narrow")
        else emptyNode
      )
    )

  private def row(
      item: Open.Item,
      expanded: Var[Set[Worklist.Id]],
      held: Entitlements,
      reload: () => Unit
  )(using Allowed[Permission.LibraryRead]): HtmlElement =
    div(
      Classes.of(Class.CardRow, Class.StateRow),
      if unattributed(item) then span(Classes.of(Class.StateTag), "creator not recorded") else emptyNode,
      body(item, expanded, held, reload)
    )

  private def body(
      item: Open.Item,
      expanded: Var[Set[Worklist.Id]],
      held: Entitlements,
      reload: () => Unit
  )(using Allowed[Permission.LibraryRead]): Seq[Modifier[HtmlElement]] = item match
    case Open.Item.Decision(approval, _) =>
      Seq(
        div(Classes.of(Class.StateTitle), question(approval)),
        reason(approval).fold(emptyNode)(text => div(Classes.of(Class.Muted, Class.StateReason), text)),
        div(Classes.of(Class.BtnGroup, Class.StateActions), evidence(approval).map(link))
      )
    case Open.Item.Acquisition(id, text, verdict, _, _, _, _) =>
      Seq(
        div(Classes.of(Class.StateTitle), firstLine(text)),
        div(Classes.of(Class.Muted, Class.StateReason), verdictWording(verdict)),
        div(
          Classes.of(Class.BtnGroup, Class.StateActions),
          verdict match
            case Open.Verdict.ManualDownload(Some(url)) =>
              a(Classes.of(Class.Btn), href := written(url), target := "_blank", rel := "noopener", "Open the copy")
            case Open.Verdict.ManualDownload(None) | Open.Verdict.Unchecked(_) | Open.Verdict.Converting(_) |
                Open.Verdict.Retrying(_, _, _) | Open.Verdict.Stuck(_, _, _) | Open.Verdict.Borrow |
                Open.Verdict.NoFreeCopy(_) | Open.Verdict.NoIdentifier =>
              emptyNode
          ,
          expander(id, expanded)
        ),
        opened(id, expanded)
      )
    case Open.Item.Task(id, text, actor, _, _) =>
      Seq(
        div(Classes.of(Class.StateTitle), firstLine(text)),
        div(
          Classes.of(Class.BtnGroup, Class.StateActions),
          held.allowed[Permission.ResearchWrite].fold(emptyNode)(writing => hand(id, actor, writing, reload)),
          inside("See the backlog", Route.Research(ResearchSection.Backlog))
        )
      )
    case Open.Item.PausedRun(run, pipeline, cause, resumes, _) =>
      Seq(
        div(Classes.of(Class.StateTitle), s"Agent work ${written(pipeline)} is paused"),
        cause.fold(emptyNode)(problem => div(Classes.of(Class.Muted, Class.StateReason), sentence(problem))),
        resumes.fold(emptyNode)(at =>
          div(Classes.of(Class.Muted, Class.StateReason), s"It resumes by itself at ${shown(at)}")
        ),
        div(
          Classes.of(Class.BtnGroup, Class.StateActions),
          runOf(run).fold(emptyNode)(id => inside("See the run", Route.RunPage(id)))
        )
      )

  private def hand(
      id: Worklist.Id,
      actor: Open.Actor,
      allowed: Allowed[Permission.ResearchWrite],
      reload: () => Unit
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val patch = Request.of(QueueOperations, QueueOperations.PatchItem, transport)
    buttonTag(
      typ := "button",
      Classes.of(Class.Btn, Class.StateHand),
      disabled <-- patch.state.map(busy),
      if actor == Open.Actor.Owner then "Hand to the agents" else "Take it back",
      onClick --> (_ =>
        patch.run(
          (
            QueueItem.Id.lift.rewrapped(id),
            QueueItem.Patch(None, None, None, None, None, None, Some(handedTo(actor)))
          )
        )
      ),
      Research.after(patch, (_: QueueItem) => reload())
    )

  private def expander(id: Worklist.Id, expanded: Var[Set[Worklist.Id]]): HtmlElement =
    buttonTag(
      typ := "button",
      Classes.of(Class.Btn, Class.StateWhy),
      aria.expanded <-- expanded.signal.map(_.contains(id)),
      child.text <-- expanded.signal.map(open =>
        if open.contains(id) then "Hide the attempts" else "What the providers said"
      ),
      onClick --> (_ => expanded.update(open => if open.contains(id) then open - id else open + id))
    )

  private def opened(id: Worklist.Id, expanded: Var[Set[Worklist.Id]])(using
      Allowed[Permission.LibraryRead]
  ): Modifier[HtmlElement] =
    child <-- expanded.signal.map(_.contains(id)).distinct.map(open => if open then history(id) else emptyNode)

  private def history(id: Worklist.Id)(using Allowed[Permission.LibraryRead]): HtmlElement =
    val why = Request.of(AcquisitionOperations, AcquisitionOperations.Why, transport)
    div(
      Classes.of(Class.StateHistory),
      Research.status(why, (_: Open.History) => ""),
      child <-- why.state.map(_.shown).map {
        case None                                  => emptyNode
        case Some(found) if found.attempts.isEmpty => p(Classes.of(Class.Muted), "Not checked yet.")
        case Some(found)                           =>
          ul(
            Classes.of(Class.StateAttempts),
            found.attempts.map(attempt =>
              li(
                Classes.of(Class.StateAttempt),
                div(attemptLine(attempt)),
                attempt.oa.map(oaLine).filter(_.nonEmpty).fold(emptyNode)(line => div(Classes.of(Class.Muted), line)),
                ul(
                  attempt.answers.map(answer =>
                    li(Classes.of(Class.StateAnswer), s"${written(answer.fetcher)}: ${sentence(answer.why)}")
                  )
                )
              )
            )
          )
      },
      onMountCallback(_ => why.run(id))
    )

  private def acquisitions(
      filtered: Signal[Option[Open.State]],
      expanded: Var[Set[Worklist.Id]]
  )(using Allowed[Permission.LibraryRead]): HtmlElement =
    val rows = filtered.map(_.fold(Vector.empty[Open.Item.Acquisition])(acquired))
    sectionTag(
      Classes.of(Class.Card, Class.StateAcquisitions),
      aria.label := "Acquisitions",
      div(
        Classes.of(Class.CardHead),
        h2("Acquisitions"),
        span(Classes.of(Class.Muted), child.text <-- rows.map(found => found.size.toString))
      ),
      table(
        Classes.of(Class.StateTable),
        thead(tr(th("Work"), th("Verdict"), th("Last check"), th("Tries"), th())),
        tbody(
          children <-- rows.map(_.take(tableRows)).split(_.item) { (id, first, _) =>
            tr(
              td(firstLine(first.text)),
              td(verdictLabel(first.verdict)),
              td(first.last.fold("never")(shown)),
              td(written(first.tries)),
              td(expander(id, expanded), opened(id, expanded))
            )
          }
        )
      ),
      child <-- rows.map(found =>
        if found.size > tableRows then
          p(Classes.of(Class.CardRow, Class.Muted), s"Showing $tableRows of ${found.size}: type to narrow")
        else emptyNode
      )
    )

  private def link(evidence: Evidence): HtmlElement = evidence match
    case Evidence.Page(label, address) => a(Classes.of(Class.Btn), href := address, label)
    case Evidence.Inside(label, route) => inside(label, route)

  private def inside(label: String, route: Route): HtmlElement =
    a(Classes.of(Class.Btn), Route.followed(route, router.go), label)

object StateView:
  val perGroup: Int = 50
  val tableRows: Int = 200

  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def busy[O](state: Loaded[O]): Boolean = state match
    case Loaded.Loading(_)                                                                         => true
    case Loaded.Idle | Loaded.Ready(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => false

  enum Step(val wording: String) derives CanEqual:
    case Decide extends Step("Decide")
    case DownloadInBrowser extends Step("Download in the browser")
    case Borrow extends Step("Borrow")
    case BuyOrBorrow extends Step("No free legal copy found: buy or borrow")
    case AddIdentifier extends Step("Add an identifier")
    case LookAtStuckProvider extends Step("Look at a stuck provider")
    case ResumeRun extends Step("Resume a paused run")
    case DoTask extends Step("Do a task")

  enum When(val wording: String) derives CanEqual:
    case Now extends When("Now")
    case Today extends When("Today")
    case Later extends When("Later")

  enum Evidence derives CanEqual:
    case Page(label: String, address: String)
    case Inside(label: String, route: Route)

  private object Stamp extends Newtype[Instant, Pure]:
    def instant(at: Worklist.At): Instant = unwrap(lift.carried[Worklist.At, Pure](at))

  def who(item: Open.Item): Open.Actor = item match
    case Open.Item.Decision(_, actor)               => actor
    case Open.Item.Acquisition(_, _, v, _, _, _, _) => verdictWho(v)
    case Open.Item.Task(_, _, actor, _, _)          => actor
    case Open.Item.PausedRun(_, _, _, _, actor)     => actor

  def verdictWho(verdict: Open.Verdict): Open.Actor = verdict match
    case Open.Verdict.Unchecked(_) | Open.Verdict.Converting(_) | Open.Verdict.Retrying(_, _, _) => Open.Actor.Agents
    case Open.Verdict.Stuck(_, _, _) | Open.Verdict.ManualDownload(_) | Open.Verdict.Borrow |
        Open.Verdict.NoFreeCopy(_) | Open.Verdict.NoIdentifier =>
      Open.Actor.Owner

  def step(item: Open.Item): Option[Step] =
    if who(item) != Open.Actor.Owner then None
    else
      item match
        case Open.Item.Decision(_, _)                   => Some(Step.Decide)
        case Open.Item.Acquisition(_, _, v, _, _, _, _) => verdictStep(v)
        case Open.Item.Task(_, _, _, _, _)              => Some(Step.DoTask)
        case Open.Item.PausedRun(_, _, _, _, _)         => Some(Step.ResumeRun)

  def verdictStep(verdict: Open.Verdict): Option[Step] = verdict match
    case Open.Verdict.Unchecked(_) | Open.Verdict.Converting(_) | Open.Verdict.Retrying(_, _, _) => None
    case Open.Verdict.Stuck(_, _, _)    => Some(Step.LookAtStuckProvider)
    case Open.Verdict.ManualDownload(_) => Some(Step.DownloadInBrowser)
    case Open.Verdict.Borrow            => Some(Step.Borrow)
    case Open.Verdict.NoFreeCopy(_)     => Some(Step.BuyOrBorrow)
    case Open.Verdict.NoIdentifier      => Some(Step.AddIdentifier)

  def next(item: Open.Item): Option[Worklist.At] = item match
    case Open.Item.Acquisition(_, _, v, _, _, _, _) =>
      v match
        case Open.Verdict.Unchecked(due)       => Some(due)
        case Open.Verdict.Retrying(_, next, _) => Some(next)
        case Open.Verdict.NoFreeCopy(recheck)  => Some(recheck)
        case Open.Verdict.Converting(_) | Open.Verdict.Stuck(_, _, _) | Open.Verdict.ManualDownload(_) |
            Open.Verdict.Borrow | Open.Verdict.NoIdentifier =>
          None
    case Open.Item.PausedRun(_, _, _, resumes, _)                 => resumes
    case Open.Item.Decision(_, _) | Open.Item.Task(_, _, _, _, _) => None

  def when(next: Option[Worklist.At], now: Worklist.At): When = next.map(Stamp.instant) match
    case None                                                               => When.Now
    case Some(at) if !at.isAfter(Stamp.instant(now))                        => When.Now
    case Some(at) if at.isBefore(Stamp.instant(now).plus(Period.ofDays(1))) => When.Today
    case Some(_)                                                            => When.Later

  def owned(state: Open.State): Vector[(Step, Vector[Open.Item])] =
    Step.values.toVector.flatMap(each =>
      Option(state.items.filter(step(_).contains(each))).filter(_.nonEmpty).map(each -> _)
    )

  def handled(state: Open.State): Vector[(When, Vector[Open.Item])] =
    val mine = state.items.filter(who(_) == Open.Actor.Agents)
    When.values.toVector.flatMap(each =>
      Option(mine.filter(item => when(next(item), state.at) == each)).filter(_.nonEmpty).map(each -> _)
    )

  def acquired(state: Open.State): Vector[Open.Item.Acquisition] =
    state.items.flatMap {
      case found @ Open.Item.Acquisition(_, _, _, _, _, _, _) => Vector(found)
      case Open.Item.Decision(_, _) | Open.Item.Task(_, _, _, _, _) | Open.Item.PausedRun(_, _, _, _, _) => Vector.empty
    }

  def totals(state: Open.State): String =
    s"${written(state.totals.owner)} wait for you · ${written(state.totals.agents)} the agents will handle"

  def key(item: Open.Item): String = item match
    case Open.Item.Decision(approval, _)             => s"decision-${written(approval.id)}"
    case Open.Item.Acquisition(id, _, _, _, _, _, _) => s"acquisition-${written(id)}"
    case Open.Item.Task(id, _, _, _, _)              => s"task-${written(id)}"
    case Open.Item.PausedRun(run, _, _, _, _)        => s"run-${written(run)}"

  def unattributed(item: Open.Item): Boolean = item match
    case Open.Item.Acquisition(_, _, _, _, _, creator, _) =>
      creator.exists(made => written(made.kind) == "unattributed")
    case Open.Item.Task(_, _, _, creator, _) => creator.exists(made => written(made.kind) == "unattributed")
    case Open.Item.Decision(_, _) | Open.Item.PausedRun(_, _, _, _, _) => false

  def line(item: Open.Item): String = item match
    case Open.Item.Decision(approval, _) => s"decision #${written(approval.id)}: ${question(approval)}"
    case Open.Item.Acquisition(id, text, verdict, last, tries, _, _) =>
      s"acquisition #${written(id)}: ${firstLine(text)} — ${verdictWording(verdict)}" +
        last.fold("")(at => s" · last check ${shown(at)}") + s" · ${triesWording(written(tries).toIntOption)}"
    case Open.Item.Task(id, text, _, _, _)                     => s"task #${written(id)}: ${firstLine(text)}"
    case Open.Item.PausedRun(run, pipeline, cause, resumes, _) =>
      s"run ${written(run)} (${written(pipeline)}) paused${cause.fold("")(problem => s": ${sentence(problem)}")}" +
        resumes.fold("")(at => s"; resumes ${shown(at)}")

  def narrowed(state: Open.State, typed: String): Open.State =
    val wanted = typed.trim.toLowerCase(Locale.ROOT)
    if wanted.isEmpty then state
    else
      Open.State(
        state.totals,
        state.items.filter(item => line(item).toLowerCase(Locale.ROOT).contains(wanted)),
        state.at
      )

  def handedTo(actor: Open.Actor): QueueItem.Actor =
    if actor == Open.Actor.Owner then QueueItem.Actor("agents") else QueueItem.Actor("person")

  def firstLine(text: Worklist.Text): String = written(text).linesIterator.take(1).mkString

  def shown(at: Worklist.At): String = written(at).take(16).replace('T', ' ')

  def sentence(problem: Problem): String = written(problem.text)

  private def triesWording(count: Option[Int]): String = count match
    case Some(1) => "1 try"
    case Some(n) => s"$n tries"
    case None    => "tries unknown"

  private def lastSaid(last: Vector[Problem]): String = last.headOption.fold("")(problem => s": ${sentence(problem)}")

  def verdictLabel(verdict: Open.Verdict): String = verdict match
    case Open.Verdict.Unchecked(_)      => "not checked yet"
    case Open.Verdict.Converting(_)     => "converting"
    case Open.Verdict.Retrying(_, _, _) => "retrying"
    case Open.Verdict.Stuck(_, _, _)    => "stuck provider"
    case Open.Verdict.ManualDownload(_) => "download in the browser"
    case Open.Verdict.Borrow            => "borrow"
    case Open.Verdict.NoFreeCopy(_)     => "buy or borrow"
    case Open.Verdict.NoIdentifier      => "no identifier"

  def verdictWording(verdict: Open.Verdict): String = verdict match
    case Open.Verdict.Unchecked(due)     => s"Not checked under the current providers yet; due ${shown(due)}"
    case Open.Verdict.Converting(source) =>
      s"A copy was found${source.fold("")(found => s" (${written(found)})")}; it is being converted"
    case Open.Verdict.Retrying(failures, next, last) =>
      s"No answer from a provider (${triesWording(written(failures).toIntOption)}); tried again ${shown(next)}${lastSaid(last)}"
    case Open.Verdict.Stuck(failures, since, last) =>
      s"No answer from a provider since ${shown(since)} (${triesWording(written(failures).toIntOption)})${lastSaid(last)}"
    case Open.Verdict.ManualDownload(_) =>
      "Open access exists, but a script may not download it: download it in the browser"
    case Open.Verdict.Borrow              => "Only a lending copy was found: borrow it"
    case Open.Verdict.NoFreeCopy(recheck) =>
      s"No free legal copy found: buy or borrow (checked again ${shown(recheck)})"
    case Open.Verdict.NoIdentifier => "No DOI or arXiv id: add one so the providers can be asked"

  def question(approval: Open.Approval): String =
    val subject = approval.subject.fold(written(approval.citekey))(written(_))
    val sentence = written(approval.kind) match
      case "status-change" =>
        s"status of ${written(approval.citekey)}: ${approval.current.fold("?")(written(_))} → ${approval.status.fold("?")(written(_))}"
      case "edge" =>
        s"${written(approval.citekey)} ${approval.edgeKind.fold("?")(kind => written(kind).replace('_', ' '))} ${approval.target.fold("?")(written(_))}"
      case "goal-plan" =>
        val plan = approval.plan
        val subGoals = counted(plan.fold(0)(_.subGoals.size), one = "sub-goal", many = "sub-goals")
        val queries = counted(plan.fold(0)(_.queries.size), one = "query", many = "queries")
        val works = counted(plan.fold(0)(_.works.size), one = "work", many = "works")
        s"plan for goal $subject: $subGoals, $queries, $works"
      case "article-publish" => s"publish the article $subject"
      case "article-filter"  => s"record the coverage filter of $subject"
      case "article-plan"    =>
        val articles = counted(approval.articles.fold(0)(_.articles.size), one = "new article", many = "new articles")
        s"compile $articles for goal $subject"
      case "hint-effect" => s"manager $subject: an action"
      case other         => s"$other on $subject"
    s"${sentence.take(1).toUpperCase(Locale.ROOT)}${sentence.drop(1)}?"

  def reason(approval: Open.Approval): Option[String] =
    Option(written(approval.evidence))
      .filter(_.nonEmpty)
      .filterNot(text => approval.plan.exists(plan => written(plan.rationale) == text))
      .map(text => s"Reason given: ${text.take(240)}")

  def evidence(approval: Open.Approval): Vector[Evidence] =
    def source(label: String, key: String): Evidence =
      Evidence.Page(label = label, address = s"/source/${encodeURIComponent(key)}")
    val citekey = written(approval.citekey)
    val own = written(approval.kind) match
      case "status-change" => Vector(source(label = "See the evidence", key = citekey))
      case "edge"          =>
        source(label = "See the evidence", key = citekey) +:
          approval.target.toVector.map(target => source(label = "Compare the two", key = written(target)))
      case "article-publish" | "article-filter" =>
        approval.subject.toVector.map(slug =>
          Evidence.Page(label = "Read it first", address = s"/article/${encodeURIComponent(written(slug))}")
        )
      case "goal-plan" | "article-plan" =>
        approval.subject.toVector.flatMap(slug =>
          goalOf(written(slug)).map(goal => Evidence.Inside("Read the plan first", Route.GoalPage(goal)))
        )
      case "hint-effect" =>
        approval.subject.toVector.flatMap(id =>
          managerOf(written(id)).map(manager => Evidence.Inside("See the manager", Route.ManagerPage(manager)))
        )
      case _ => Vector.empty
    if own.nonEmpty then own
    else Vector(Evidence.Inside("Read the whole proposal", Route.Research(ResearchSection.Decisions)))

  def counted(count: Int, one: String, many: String): String = if count == 1 then s"1 $one" else s"$count $many"

  def runOf(job: Worklist.Job): Option[RunInfo.Id] = summon[DomValue[RunInfo.Id]].read(written(job)).toOption

  private def goalOf(text: String): Option[Goal.Slug] = summon[DomValue[Goal.Slug]].read(text).toOption

  private def managerOf(text: String): Option[ManagerInfo.Id] = summon[DomValue[ManagerInfo.Id]].read(text).toOption

  def attemptLine(attempt: Open.Attempt): String =
    s"${shown(attempt.at)} · ${triggerWording(attempt.trigger)} · ${outcomeWording(attempt.outcome)}"

  def triggerWording(trigger: Open.Trigger): String = trigger match
    case Open.Trigger.PersonIngest   => "a person's ingest"
    case Open.Trigger.WatcherBacklog => "the watchers' backlog"
    case Open.Trigger.Recheck        => "the legal re-check"
    case Open.Trigger.OldCheck       => "an older check"
    case Open.Trigger.Unreadable     => "an unreadable record"

  def outcomeWording(outcome: Open.Outcome): String = outcome match
    case Open.Outcome.Closed(citekey)       => s"closed as ${written(citekey)}"
    case Open.Outcome.Fetched(source)       => s"fetched from ${written(source)}"
    case Open.Outcome.NoCopy                => "no copy"
    case Open.Outcome.Failed(why)           => s"failed: ${sentence(why.head)}"
    case Open.Outcome.OldCheck(_, checks)   => s"an older check (${triesWording(written(checks).toIntOption)})"
    case Open.Outcome.Unreadable(_, _, why) => s"unreadable: ${sentence(why.head)}"

  def oaLine(oa: Open.Oa): String =
    Vector(
      oa.status.map(status => s"open access: ${written(status)}"),
      oa.licence.map(licence => s"licence ${written(licence)}"),
      oa.url.map(written(_))
    ).flatten.mkString(" · ")

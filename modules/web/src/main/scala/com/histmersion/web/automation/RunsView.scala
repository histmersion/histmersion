package com.histmersion
package web.automation

import api.automation.agents.{RunInfo, RunOperations}
import api.automation.goals.Goal
import api.automation.models.ProbeInfo
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.activity.Activity
import web.explore.results.{Paged, Pages, Sidebar}
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.{HashState, Router}
import web.shell.Route
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.*

final class RunsView(
    hash: HashState[UiState],
    router: Router[Route],
    open: WindowKey -> Unit,
    transport: Fetcher,
    settings: UiConfig,
    ticks: EventStream[Unit]
):
  import RunsView.given

  def element(scope: RunsView.Scope, held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(RunOperations, RunOperations.ListRuns, transport)
      val pages = Pages[RunInfo.ListQuery, RunInfo.Listed, RunInfo, RunInfo.Id, RunInfo.Id](
        request,
        listed => (listed.runs, listed.page.next)
      )
      val turn = Var(Pages.Turn.First)
      val selection = hash.current.map(_.runs).distinct
      def first(chosen: RunSelection): Unit =
        turn.set(Pages.Turn.First)
        pages.ask(RunsView.query(scope, chosen, settings, before = None))
      div(
        Classes.of(Class.ActivityPane),
        scope match
          case RunsView.Scope.Every                                                  => filters(pages.state)
          case RunsView.Scope.Running | RunsView.Scope.Agents | RunsView.Scope.Yours =>
            p(Classes.of(Class.Muted), RunsView.scopeNote(scope))
        ,
        pages.binders,
        selection --> first,
        ticks --> (_ => if turn.now() == Pages.Turn.First then first(hash.now().runs)),
        p(
          Classes.bound(pages.state.map(Sidebar.statusClasses)),
          role := "status",
          child.text <-- pages.state.map(Sidebar.line[RunInfo.Listed](RunsView.countLine))
        ),
        child <-- pages.rows
          .map(_.rows.isEmpty)
          .combineWith(pages.state.map(_.shown.isDefined))
          .distinct
          .map((empty, answered) =>
            if empty && answered then p(Classes.of(Class.Status), "No agent runs here.") else emptyNode
          ),
        ul(
          Classes.of(Class.ActivityList),
          children <-- pages.rows
            .map(_.rows)
            .split(_.id)((_, run, updates) => row(run, updates, held, () => first(hash.now().runs)))
        ),
        button(
          typ := "button",
          Classes.of(Class.Btn),
          "Show older",
          disabled <-- pages.rows
            .combineWith(pages.state)
            .map((page, state) => page.next.isEmpty || Activity.loading(state)),
          onClick --> { _ =>
            turn.set(Pages.Turn.More)
            pages.more(cursor => RunsView.query(scope, hash.now().runs, settings, before = Some(cursor)))
          }
        )
      )
    }

  private def filters(state: Signal[Loaded[RunInfo.Listed]]): HtmlElement =
    div(
      Classes.of(Class.Toolbar),
      div(
        Classes.of(Class.BtnGroup),
        role := "group",
        aria.label := "Run state",
        RunsView.filterStates.map { status =>
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnToggle),
            Classes.when(hash.current.map(_.runs.status == status), Class.IsCurrent),
            aria.pressed <-- hash.current.map(_.runs.status == status).map(_.toString),
            child.text <-- state.map(
              _.shown.fold(RunsView.filterLabel(status))(listed => RunsView.countedLabel(status, listed.page.states))
            ),
            onClick --> (_ =>
              hash.update(current => current.selectingRuns(RunSelection(status, current.runs.pipeline)))
            )
          )
        }
      ),
      select(
        Classes.of(Class.Field),
        aria.label := "Pipeline",
        children <-- state
          .map(_.shown.toVector.flatMap(RunsView.pipelines))
          .combineWith(hash.current.map(_.runs.pipeline))
          .map((offered, chosen) => RunsView.pipelineChoices(offered, chosen))
          .distinct
          .map(_.map { pipeline =>
            option(
              value := pipeline.fold("")(RunsView.written(_)),
              selected := pipeline == hash.now().runs.pipeline,
              pipeline.fold("Every pipeline")(RunsView.written(_))
            )
          }),
        onChange.mapToValue --> (text =>
          hash.update(current =>
            current.selectingRuns(RunSelection(current.runs.status, RunSelection.entry[RunInfo.Pipeline](text)))
          )
        )
      )
    )

  private def row(
      run: RunInfo,
      updates: Signal[RunInfo],
      held: Entitlements,
      changed: () => Unit
  ): HtmlElement =
    li(
      Classes.of(Class.ActivityRow),
      span(
        Classes.of(Class.JobState),
        Classes.bound(updates.map(shown => Seq(RunsView.stateClass(shown.status)))),
        child.text <-- updates.map(shown => RunsView.statusLabel(shown.status))
      ),
      div(
        p(
          a(
            Route.followed(Route.RunPage(run.id), router.go),
            child.text <-- updates.map(RunsView.headline)
          ),
          child <-- updates.map(_.context.goal).distinct.map {
            case Some(goal) =>
              span(
                " for goal ",
                a(Route.followed(Route.GoalPage(RunsView.goalOf(goal)), router.go), RunsView.written(goal))
              )
            case None => emptyNode
          }
        ),
        p(Classes.of(Class.Muted), child.text <-- updates.map(RunsView.factsLine)),
        div(
          Classes.of(Class.Toolbar),
          button(
            typ := "button",
            Classes.of(Class.Btn),
            "Open window",
            onClick --> (_ => open(WindowKey.Run(run.id)))
          ),
          child <-- updates
            .map(_.status)
            .distinct
            .map(status => RunControls(transport, held).element(run.id, status, changed))
        )
      )
    )

object RunsView:
  given Paged.Keyed[RunInfo, RunInfo.Id] = _.id

  enum Scope derives CanEqual:
    case Every, Running, Agents, Yours

  enum Action(val label: String) derives CanEqual:
    case Pause extends Action("Pause")
    case Resume extends Action("Resume")
    case Cancel extends Action("Cancel")

  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  private def queued: RunInfo.Status = RunInfo.Status("queued")
  private def running: RunInfo.Status = RunInfo.Status("running")
  private def paused: RunInfo.Status = RunInfo.Status("paused")
  private def waiting: RunInfo.Status = RunInfo.Status("waiting")
  private def done: RunInfo.Status = RunInfo.Status("done")
  private def failed: RunInfo.Status = RunInfo.Status("failed")
  private def cancelled: RunInfo.Status = RunInfo.Status("cancelled")

  def states: Vector[RunInfo.Status] = Vector(queued, running, waiting, paused, done, failed, cancelled)

  def filterStates: Vector[Option[RunInfo.Status]] = None +: states.map(Some(_))

  def live(status: RunInfo.Status): Boolean = status == queued || status == running

  def actions(status: RunInfo.Status): Vector[Action] =
    if status == running then Vector(Action.Pause, Action.Cancel)
    else if status == paused then Vector(Action.Resume, Action.Cancel)
    else if status == queued || status == waiting then Vector(Action.Cancel)
    else Vector.empty

  def statusLabel(status: RunInfo.Status): String =
    if status == queued then "Waiting its turn"
    else if status == running then "Running"
    else if status == waiting then "Waits for you"
    else if status == paused then "Paused"
    else if status == done then "Done"
    else if status == failed then "Problem"
    else if status == cancelled then "Cancelled"
    else written(status)

  def stateClass(status: RunInfo.Status): Class =
    if status == running then Class.StateInReview
    else if status == done then Class.StateDone
    else if status == failed then Class.StateMajorsOpen
    else if status == paused || status == waiting then Class.StateStopped
    else Class.StateQueued

  def filterLabel(status: Option[RunInfo.Status]): String = status.fold("All")(statusLabel)

  def countedLabel(status: Option[RunInfo.Status], counts: Vector[RunInfo.StateCount]): String =
    status match
      case None        => "All"
      case Some(state) =>
        counts
          .find(_.status == state)
          .fold(statusLabel(state))(found => s"${statusLabel(state)} ${written(found.count)}")

  def scopeNote(scope: Scope): String = scope match
    case Scope.Running => "Agent runs that are queued, running or waiting for you, newest first."
    case Scope.Agents  => "What the agents did, newest first."
    case Scope.Yours   => "The agent runs you started, newest first."
    case Scope.Every   => ""

  def query(
      scope: Scope,
      selection: RunSelection,
      settings: UiConfig,
      before: Option[RunInfo.Id]
  ): RunInfo.ListQuery =
    val statuses = scope match
      case Scope.Running              => Some(Vector(queued, running, waiting))
      case Scope.Every                => selection.status.map(Vector(_))
      case Scope.Agents | Scope.Yours => None
    RunInfo.ListQuery(
      status = statuses,
      pipeline = scope match
        case Scope.Every                                => selection.pipeline.map(Vector(_))
        case Scope.Running | Scope.Agents | Scope.Yours => None
      ,
      manager = None,
      goal = None,
      model = None,
      provider = None,
      origin = scope match
        case Scope.Yours                                => Some(Vector(RunInfo.Origin("person")))
        case Scope.Every | Scope.Running | Scope.Agents => None
      ,
      since = None,
      until = None,
      subject = None,
      limit = Some(RunInfo.Count.lift.rewrapped(settings.pageSize)),
      before = before,
      upTo = None
    )

  def pipelines(listed: RunInfo.Listed): Vector[RunInfo.Pipeline] =
    listed.page.facets
      .filter(_.dimension == RunInfo.Dimension.Pipeline)
      .flatMap(_.values.map(found => RunInfo.Pipeline.lift.rewrapped(found.value)))
      .distinct

  def pipelineChoices(
      offered: Vector[RunInfo.Pipeline],
      chosen: Option[RunInfo.Pipeline]
  ): Vector[Option[RunInfo.Pipeline]] =
    None +: (offered ++ chosen.toVector).distinct.sortBy(written(_)).map(Some(_))

  def countLine(listed: RunInfo.Listed): String =
    val total = written(listed.page.total)
    if listed.runs.isEmpty then "" else s"$total agent runs"

  def headline(run: RunInfo): String =
    s"${written(run.pipeline)} · ${written(run.target)}"

  def factsLine(run: RunInfo): String =
    Vector(
      Some(s"started ${written(run.createdAt)}"),
      run.context.model.map(model => s"model ${written(model)}"),
      run.context.manager.map(manager => s"for manager ${written(manager)}"),
      Some(s"${tokens(run.usage)} tokens"),
      Some(s"${written(run.costUsd)} USD"),
      run.observed.progress.map(written(_))
    ).flatten.mkString(" · ")

  def tokens(usage: ProbeInfo.Usage): String =
    s"${written(usage.input)} in, ${written(usage.output)} out"

  def goalOf(goal: RunInfo.Goal): Goal.Slug = Goal.Slug.lift.rewrapped(goal)

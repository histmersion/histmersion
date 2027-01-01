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
          case RunsView.Scope.Every => filters(pages.state, () => first(hash.now().runs))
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

  private def filters(state: Signal[Loaded[RunInfo.Listed]], refresh: () => Unit): HtmlElement =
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
            title := RunsView.stateMeaning(status),
            child.text <-- state.map(
              _.shown.fold(RunsView.filterLabel(status))(listed => RunsView.countedLabel(status, listed.page.states))
            ),
            onClick --> (_ => hash.update(current => current.selectingRuns(current.runs.withStatus(status))))
          )
        }
      ),
      RunsView.Picker.values.toVector.map(picker => picked(picker, state)),
      div(
        Classes.of(Class.BtnGroup),
        typed(
          caption = "goal",
          kind = "search",
          _.goal,
          (current, text) => current.withGoal(RunSelection.entry(text.trim))
        ),
        typed(
          caption = "target: a citekey or slug",
          kind = "search",
          _.subject,
          (current, text) => current.withSubject(RunSelection.entry(text.trim))
        ),
        typed(
          caption = "started on or after",
          kind = "date",
          _.since,
          (current, text) => current.withSince(RunSelection.entry(text))
        ),
        typed(
          caption = "started on or before",
          kind = "date",
          _.until,
          (current, text) => current.withUntil(RunSelection.entry(text))
        )
      ),
      button(typ := "button", Classes.of(Class.Btn), "Refresh", onClick --> (_ => refresh())),
      button(
        typ := "button",
        Classes.of(Class.Btn),
        "Clear",
        disabled <-- hash.current.map(!_.runs.filtered),
        onClick --> (_ =>
          hash.update(current => current.selectingRuns(RunSelection.none.withStatus(current.runs.status)))
        )
      )
    )

  private def typed[A](
      caption: String,
      kind: String,
      shown: RunSelection -> Option[A],
      change: (RunSelection, String) -> RunSelection
  )(using dom: DomValue[A]): HtmlElement =
    input(
      typ := kind,
      Classes.of(Class.Field),
      aria.label := caption,
      title := caption,
      placeholder := caption,
      value <-- hash.current.map(current => shown(current.runs).fold("")(dom.write)).distinct,
      onChange.mapToValue --> (text => hash.update(current => current.selectingRuns(change(current.runs, text))))
    )

  private def picked(picker: RunsView.Picker, state: Signal[Loaded[RunInfo.Listed]]): HtmlElement =
    select(
      Classes.of(Class.Field),
      aria.label := picker.label,
      title := picker.about,
      children <-- state
        .map(_.shown.toVector.flatMap(listed => RunsView.offered(listed, picker.dimension)))
        .combineWith(hash.current.map(current => picker.chosen(current.runs)))
        .map((offered, chosen) => RunsView.choices(offered, chosen))
        .distinct
        .map(_.map { (choice, count) =>
          option(
            value := choice.fold("")(identity),
            selected := choice == picker.chosen(hash.now().runs),
            choice.fold(picker.every)(found =>
              s"${RunsView.facetLabel(picker.dimension, found)}${count.fold("")(n => s" (${RunsView.written(n)})")}"
            )
          )
        }),
      onChange.mapToValue --> (text => hash.update(current => current.selectingRuns(picker.choose(current.runs, text))))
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
    val chosen = scope match
      case Scope.Every                                => selection
      case Scope.Running | Scope.Agents | Scope.Yours => RunSelection.none
    RunInfo.ListQuery(
      status = statuses,
      pipeline = chosen.pipeline.map(Vector(_)),
      manager = chosen.manager.map(Vector(_)),
      goal = chosen.goal,
      model = chosen.model.map(Vector(_)),
      provider = chosen.provider.map(Vector(_)),
      origin = scope match
        case Scope.Yours                                => Some(Vector(RunInfo.Origin("person")))
        case Scope.Every | Scope.Running | Scope.Agents => chosen.origin.map(Vector(_))
      ,
      since = chosen.since,
      until = chosen.until,
      subject = chosen.subject,
      limit = Some(RunInfo.Count.lift.rewrapped(settings.pageSize)),
      before = before,
      upTo = None
    )

  enum Picker(
      val dimension: RunInfo.Dimension,
      val label: String,
      val every: String,
      val about: String
  ) derives CanEqual:
    case Pipeline
        extends Picker(
          RunInfo.Dimension.Pipeline,
          "Pipeline",
          "Every pipeline",
          "Show only runs of this pipeline: what kind of work the run does."
        )
    case Origin
        extends Picker(RunInfo.Dimension.Origin, "Started", "Started any way", "Show only runs started this way.")
    case Manager
        extends Picker(
          RunInfo.Dimension.Manager,
          "Manager",
          "Every manager",
          "Show only the runs one process manager dispatched."
        )
    case Provider
        extends Picker(
          RunInfo.Dimension.Provider,
          "Provider",
          "Every provider",
          "Show only runs that used a model of this provider: started with it, or reported by a step."
        )
    case Model
        extends Picker(
          RunInfo.Dimension.Model,
          "Model",
          "Every model",
          "Show only runs that used this model (provider:model): started with it, or reported by a step."
        )

    def chosen(selection: RunSelection): Option[String] = this match
      case Picker.Pipeline => selection.pipeline.map(written(_))
      case Picker.Origin   => selection.origin.map(written(_))
      case Picker.Manager  => selection.manager.map(written(_))
      case Picker.Provider => selection.provider.map(written(_))
      case Picker.Model    => selection.model.map(written(_))

    def choose(selection: RunSelection, text: String): RunSelection = this match
      case Picker.Pipeline => selection.withPipeline(RunSelection.entry[RunInfo.Pipeline](text))
      case Picker.Origin   => selection.withOrigin(RunSelection.entry[RunInfo.Origin](text))
      case Picker.Manager  => selection.withManager(RunSelection.entry[RunInfo.Manager](text))
      case Picker.Provider => selection.withProvider(RunSelection.entry[RunInfo.Provider](text))
      case Picker.Model    => selection.withModel(RunSelection.entry[RunInfo.Model](text))

  def offered(listed: RunInfo.Listed, dimension: RunInfo.Dimension): Vector[(String, RunInfo.Count)] =
    listed.page.facets
      .filter(_.dimension == dimension)
      .flatMap(_.values.map(found => written(found.value) -> found.count))
      .distinctBy(_._1)

  def choices(
      offered: Vector[(String, RunInfo.Count)],
      chosen: Option[String]
  ): Vector[(Option[String], Option[RunInfo.Count])] =
    val kept = chosen.filterNot(value => offered.exists(_._1 == value)).map(value => value -> None).toVector
    val listed = (offered.map((value, count) => value -> Some(count)) ++ kept).sortBy(_._1)
    (None, None) +: listed.map((value, count) => (Some(value), count))

  def facetLabel(dimension: RunInfo.Dimension, value: String): String = dimension match
    case RunInfo.Dimension.Origin =>
      value match
        case "person"    => "by a person"
        case "manager"   => "by a manager"
        case "ingest"    => "by an ingest (before the enrich manager)"
        case "run"       => "by another run"
        case "scheduler" => "by a goal's schedule"
        case other       => other
    case RunInfo.Dimension.Pipeline | RunInfo.Dimension.Manager | RunInfo.Dimension.Provider |
        RunInfo.Dimension.Model =>
      value

  def stateMeaning(status: Option[RunInfo.Status]): String = status match
    case None                            => "Every run, whatever its state."
    case Some(found) if found == queued  => "Waiting for a free place among the runs at once; it starts by itself."
    case Some(found) if found == running => "Its steps are being worked on now; the run's window shows each one."
    case Some(found) if found == paused  =>
      "Stopped for now, resumable: a budget or allowance reached, a server restart, or a pause. An allowance pause " +
        "resumes by itself."
    case Some(found) if found == waiting =>
      "Waits for a person to decide its approval; it holds no worker and is queued again once decided."
    case Some(found) if found == done      => "Finished every step."
    case Some(found) if found == failed    => "Ended with the error shown on its row."
    case Some(found) if found == cancelled =>
      "Stopped for good by a person, or because its manager was stopped; it does not resume."
    case Some(_) => ""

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

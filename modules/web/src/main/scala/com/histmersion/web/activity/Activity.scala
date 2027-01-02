package com.histmersion
package web.activity

import api.automation.activity.{ActivityOperations, ActivityPage}
import api.automation.agents.RunInfo
import api.jobs.JobInfo
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.log.{LogEvent, LogOperations, LogPage}
import api.settings.instance.{InstanceOperations, UiConfig}
import kernel.boundary.dom.DomValue
import web.explore.{Delay, Explore}
import web.explore.results.{Paged, Pages, Sidebar}
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.{Addressed, HashState, Router}
import web.shell.Route
import web.windows.UiState

import com.raquo.laminar.api.L.*
import hearth.kindlings.optics.syntax.*

import java.time.Clock

import scala.scalajs.js.URIUtils.encodeURIComponent

final class Activity(
    hash: HashState[UiState],
    router: Router[Route],
    transport: Fetcher,
    clock: Clock,
    ticks: UiConfig => EventStream[Unit] = Activity.ticks,
    worklog: Option[(Entitlements, EventStream[Unit]) -> HtmlElement] = None,
    agentWork: Option[(Activity.Tab, Entitlements) -> HtmlElement] = None,
    jobPolls: UiConfig => EventStream[Unit] = Activity.jobPolls,
    runControls: Option[(RunInfo.Id, RunInfo.Status, Entitlements, () => Unit) -> Node] = None,
    jobControls: Option[(JobInfo.Id, JobInfo.Status, Entitlements, () => Unit) -> Node] = None
):
  private def feed(allowed: Allowed[Permission.ResearchRead], held: Entitlements): Feed =
    Feed(
      router,
      transport,
      allowed,
      runControls.map(made => (id, status, changed) => made(id, status, held, changed)),
      jobControls.map(made => (id, status, changed) => made(id, status, held, changed))
    )

  private val config: Request[Unit, UiConfig] =
    Request.bootstrap(InstanceOperations, InstanceOperations.Config, transport)

  def element(tab: Activity.Tab, held: Entitlements): HtmlElement =
    val counts = Var(Option.empty[ActivityPage.Counts])
    def counting(allowed: Allowed[Permission.ResearchRead]): Modifier[HtmlElement] =
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(ActivityOperations, ActivityOperations.Page, transport)
      Seq(
        request.state.map(_.shown.map(_.counts)).changes.collect { case Some(found) => found } --> (found =>
          counts.set(Some(found))
        ),
        onMountCallback(_ =>
          request.run(Feed.asked(show = None, goal = None, limit = Some(ActivityPage.Limit(1)), before = None))
        )
      )
    sectionTag(
      Classes.of(Class.ResearchPane, Class.ActivityPane),
      h1(Classes.of(Class.PageTitle), "Activity"),
      navTag(
        aria.label := "Show activity",
        div(
          Classes.of(Class.ActivityChips),
          Activity.Tab.chips.map { each =>
            a(
              Classes.of(Class.Fchip),
              if each == tab then Classes.of(Class.IsOn) else emptyMod,
              aria.current := (if each == tab then "page" else "false"),
              href := Addressed.pathname(summon[Addressed[Route]].path(Route.Activity(each))),
              each.label,
              child.text <-- counts.signal.map(_.fold("")(found => Activity.counted(each, found))),
              onClick.preventDefault --> (_ => router.go(Route.Activity(each)))
            )
          }
        )
      ),
      held.allowed[Permission.ResearchRead].fold(emptyMod)(allowed => counting(allowed)),
      child <-- config.state.map(Explore.ready).distinct.map {
        case None           => p(Classes.of(Class.Status), child.text <-- config.state.map(Explore.settingsLine))
        case Some(settings) =>
          tab match
            case Activity.Tab.Everything =>
              held
                .allowed[Permission.ResearchRead]
                .fold(Sidebar.refused)(allowed => feed(allowed, held).full(None, ticks(settings)))
            case Activity.Tab.Problems | Activity.Tab.Log =>
              held.allowed[Permission.SettingsRead].fold(Sidebar.refused)(allowed => journal(tab, settings, allowed))
            case Activity.Tab.Worklog =>
              worklog match
                case Some(view) => view(held, ticks(settings))
                case None       =>
                  held
                    .allowed[Permission.ResearchRead]
                    .fold(Sidebar.refused)(allowed =>
                      Worklog(transport, allowed, held.allowed[Permission.ResearchWrite], ticks(settings)).element
                    )
            case Activity.Tab.Jobs =>
              held
                .allowed[Permission.ResearchRead]
                .fold(Sidebar.refused)(allowed =>
                  feed(allowed, held).full(None, ticks(settings), Some(Activity.jobsShown))
                )
            case Activity.Tab.JobList =>
              JobList(hash, router, transport, clock, jobPolls(settings)).element(held)
            case Activity.Tab.Running | Activity.Tab.Agents | Activity.Tab.Yours | Activity.Tab.Runs =>
              agentWork.fold(p(Classes.of(Class.Status), "Agent activity is not available yet."))(view =>
                view(tab, held)
              )
      },
      p(
        Classes.of(Class.Muted, Class.ActivityDetails),
        "In detail: ",
        Activity.Tab.detailed.zipWithIndex.flatMap((each, index) =>
          Option.when(index > 0)(span(" · ")).toVector :+
            a(
              href := Addressed.pathname(summon[Addressed[Route]].path(Route.Activity(each))),
              each.label,
              onClick.preventDefault --> (_ => router.go(Route.Activity(each)))
            )
        )
      ),
      onMountCallback(_ => config.run(()))
    )

  private def journal(tab: Activity.Tab, settings: UiConfig, allowed: Allowed[Permission.SettingsRead]): HtmlElement =
    given Allowed[Permission.SettingsRead] = allowed
    given Paged.Keyed[LogEvent, LogEvent.Id]:
      def key(row: LogEvent): LogEvent.Id = row.id
    val request = Request.of(LogOperations, LogOperations.Events, transport)
    val pages =
      Pages[LogPage.Asked, LogPage, LogEvent, LogPage.Cursor, LogEvent.Id](request, page => (page.events, page.next))
    val selection = hash.current.map(_.log).distinct
    val turn = Var(Pages.Turn.First)
    def first(shown: LogSelection): Unit =
      turn.set(Pages.Turn.First)
      pages.ask(shown.asked(tab, settings, before = None))
    div(
      Classes.of(Class.ActivityPane),
      p(Classes.of(Class.Status), "Structured server activity: requests, tool calls, problems and writes."),
      filters(() => first(LogSelection.none)),
      pages.binders,
      selection --> first,
      ticks(settings) --> (_ => if turn.now() == Pages.Turn.First then first(hash.now().log)),
      p(
        Classes.bound(pages.state.map(Sidebar.statusClasses)),
        child.text <-- pages.state.map(Sidebar.line[LogPage](_ => ""))
      ),
      child <-- pages.state.map(_.shown.map(_.origin)).distinct.map {
        case Some(LogPage.Origin.File) =>
          p(Classes.of(Class.Status, Class.StatusWaiting), "Read from the log file: the database could not answer.")
        case _ => emptyNode
      },
      child <-- pages.rows
        .map(_.rows.isEmpty)
        .distinct
        .map(empty => if empty then p(Classes.of(Class.Status), "Nothing here yet.") else emptyNode),
      ul(Classes.of(Class.ActivityList), children <-- pages.rows.map(_.rows).split(_.id)((_, event, _) => row(event))),
      button(
        Classes.of(Class.Btn),
        "Show older",
        disabled <-- pages.rows
          .combineWith(pages.state)
          .map((page, state) => page.next.isEmpty || Activity.loading(state)),
        onClick --> { _ =>
          turn.set(Pages.Turn.More)
          pages.more(cursor => hash.now().log.asked(tab, settings, before = Some(cursor)))
        }
      )
    )

  private def filters(reset: () => Unit): HtmlElement =
    div(
      Classes.of(Class.Toolbar),
      input(
        Classes.of(Class.Field),
        placeholder := "Trace",
        aria.label := "Trace",
        value <-- hash.current.map(_.log.trace.fold("")(Activity.written(_))),
        onChange.mapToValue --> (text =>
          hash.update(_.modify(_.log.trace).setTo(LogSelection.entry[LogEvent.Trace](text)))
        )
      ),
      input(
        Classes.of(Class.Field),
        placeholder := "Job",
        aria.label := "Job",
        value <-- hash.current.map(_.log.job.fold("")(Activity.written(_))),
        onChange.mapToValue --> (text => hash.update(_.modify(_.log.job).setTo(LogSelection.entry[LogEvent.Key](text))))
      ),
      input(
        Classes.of(Class.Field),
        placeholder := "Source",
        aria.label := "Source",
        value <-- hash.current.map(_.log.source.fold("")(Activity.written(_))),
        onChange.mapToValue --> (text =>
          hash.update(_.modify(_.log.source).setTo(LogSelection.entry[LogEvent.Key](text)))
        )
      ),
      input(
        Classes.of(Class.Field),
        placeholder := "Problem",
        aria.label := "Problem",
        value <-- hash.current.map(_.log.problem.fold("")(Activity.written(_))),
        onChange.mapToValue --> (text =>
          hash.update(_.modify(_.log.problem).setTo(LogSelection.entry[LogEvent.ProblemId](text)))
        )
      ),
      button(
        Classes.of(Class.Btn),
        "Clear",
        onClick --> { _ =>
          if hash.now().log == LogSelection.none then reset()
          else hash.update(_.logging(LogSelection.none))
        }
      )
    )

  private def row(event: LogEvent): HtmlElement =
    li(
      Classes.of(Class.ActivityRow),
      timeTag(Activity.written(event.at)),
      div(
        p(Activity.description(event.what)),
        div(
          Classes.of(Class.Toolbar),
          button(
            Classes.of(Class.Btn),
            "Trace",
            onClick --> (_ => hash.update(_.logging(LogSelection.none.modify(_.trace).setTo(Some(event.trace)))))
          ),
          event.subjects.map {
            case LogEvent.Subject.Job(key) =>
              a(
                Activity
                  .job(key)
                  .fold[Modifier[HtmlElement]](href := s"/job/${Activity.segment(key)}")(id =>
                    Route.followed(Route.JobPage(id), router.go)
                  ),
                "Job ",
                Activity.written(key)
              )
            case LogEvent.Subject.Source(key)  => a(href := s"/source/${Activity.segment(key)}", Activity.written(key))
            case LogEvent.Subject.Problem(key) =>
              button(
                Classes.of(Class.Btn),
                "Problem ",
                Activity.written(key),
                onClick --> (_ => context(key))
              )
            case LogEvent.Subject.AgentRun(key) =>
              Activity
                .run(key)
                .fold[HtmlElement](span("Run ", Activity.written(key)))(id =>
                  a(Route.followed(Route.RunPage(id), router.go), "Run ", Activity.written(key))
                )
            case LogEvent.Subject.Request(key) => span("Request ", Activity.written(key))
          },
          event.what match
            case LogEvent.What.ProblemRaised(Some(id), _) =>
              button(Classes.of(Class.Btn), "Problem context", onClick --> (_ => context(id)))
            case LogEvent.What.ProblemRaised(None, _) | LogEvent.What.RequestAnswered(_, _, _, _, _, _) |
                LogEvent.What.RequestAbandoned(_, _, _) | LogEvent.What.RequestsCounted(_, _, _) |
                LogEvent.What.ProviderCalled(_, _, _, _) | LogEvent.What.Written(_, _, _, _) |
                LogEvent.What.Lost(_, _) | LogEvent.What.ToolCalled(_) | LogEvent.What.WritesCounted(_, _, _) =>
              emptyNode
        )
      )
    )

  private def context(id: LogEvent.ProblemId): Unit =
    hash.update(_.logging(LogSelection.none.modify(_.problem).setTo(Some(id))))
    router.go(Route.Activity(Activity.Tab.Log))

object Activity:
  enum Tab(val slug: String, val label: String) derives CanEqual:
    case Everything extends Tab("", "Everything")
    case Running extends Tab("running", "Running now")
    case Agents extends Tab("agents", "Agent work")
    case Jobs extends Tab("jobs", "Background jobs")
    case Yours extends Tab("yours", "Your actions")
    case Problems extends Tab("problems", "Problems")
    case Runs extends Tab("runs", "Every agent run")
    case JobList extends Tab("all-jobs", "Every background job")
    case Worklog extends Tab("worklog", "The worklog, by day")
    case Log extends Tab("log", "Server log")

  object Tab:
    def named(slug: String): Option[Tab] = values.find(_.slug == slug)

    def chips: Vector[Tab] = Vector(Everything, Running, Agents, Jobs, Yours, Problems)

    def detailed: Vector[Tab] = values.toVector.filterNot(chips.contains)

  def counted(tab: Tab, counts: ActivityPage.Counts): String = tab match
    case Tab.Running  => s" · ${written(counts.running)}"
    case Tab.Problems =>
      if counts.problemsWeek == ActivityPage.Count(0) then "" else s" · ${written(counts.problemsWeek)} this week"
    case Tab.Everything | Tab.Agents | Tab.Jobs | Tab.Yours | Tab.Runs | Tab.JobList | Tab.Worklog | Tab.Log => ""

  def ticks(config: UiConfig): EventStream[Unit] =
    Delay.ticking(Delay.polling(config.countersPollSeconds)).drop(1).mapTo(())

  def jobPolls(config: UiConfig): EventStream[Unit] =
    Delay.ticking(Delay.configured(config.jobPollMs)).drop(1).mapTo(())

  def jobsShown: ActivityPage.Show = ActivityPage.Show("jobs")

  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  private def segment[T](value: T)(using DomValue[T]): String =
    encodeURIComponent(written(value))

  def job(key: LogEvent.Key): Option[JobInfo.Id] = summon[DomValue[JobInfo.Id]].read(written(key)).toOption

  def run(key: LogEvent.Key): Option[RunInfo.Id] = summon[DomValue[RunInfo.Id]].read(written(key)).toOption

  def loading[A](state: Loaded[A]): Boolean = state match
    case Loaded.Loading(_)                                                                         => true
    case Loaded.Idle | Loaded.Ready(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => false

  def description(what: LogEvent.What): String = what match
    case LogEvent.What.RequestAnswered(operation, method, status, ms, _, search) =>
      s"${written(method)} ${written(operation)} → ${written(status)} in ${written(
          ms
        )} ms${search.fold("")(text => s" · ${written(text)}")}"
    case LogEvent.What.RequestAbandoned(operation, method, ms) =>
      s"${written(method)} ${written(operation)}: the client went away after ${written(ms)} ms"
    case LogEvent.What.RequestsCounted(operation, count, failed) =>
      s"${written(operation)}: ${written(count)} requests, ${written(failed)} failed"
    case LogEvent.What.ProviderCalled(upstream, host, status, ms) =>
      s"${written(upstream)} (${written(host)}) → ${status.fold("unreachable")(written(_))} in ${written(ms)} ms"
    case LogEvent.What.Written(table, change, rows, keys) =>
      s"${changed(change)} ${written(table)}${rows.fold("")(count => s" · ${written(count)} rows")} ${keys.map(written(_)).mkString(", ")}"
    case LogEvent.What.ProblemRaised(_, problem)                  => s"Problem: ${written(problem)}"
    case LogEvent.What.Lost(count, LogEvent.Loss.QueueFull)       => s"${written(count)} log events: the queue was full"
    case LogEvent.What.Lost(count, LogEvent.Loss.DatabaseBacklog) =>
      s"${written(count)} log events kept in the file: the database was unreachable"
    case LogEvent.What.ToolCalled(tool)                    => s"MCP tool ${written(tool)}"
    case LogEvent.What.WritesCounted(table, change, count) =>
      s"${written(count)} ${changed(change)} statements on ${written(table)}"

  private def changed(change: LogEvent.Change): String = change match
    case LogEvent.Change.Insert   => "insert"
    case LogEvent.Change.Update   => "update"
    case LogEvent.Change.Delete   => "delete"
    case LogEvent.Change.Truncate => "truncate"

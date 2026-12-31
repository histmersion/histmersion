package com.histmersion
package web.activity

import api.automation.activity.{ActivityOperations, ActivityPage}
import api.automation.activity.ActivityPage.Entry
import api.automation.agents.RunInfo
import api.automation.goals.Goal
import api.jobs.JobInfo
import api.kernel.operation.Permission
import api.kernel.style.Class
import kernel.boundary.dom.DomValue
import web.explore.results.{Paged, Pages, Sidebar}
import web.kernel.entitlement.Allowed
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.Router
import web.shell.Route

import com.raquo.laminar.api.L.*

import scala.scalajs.js.URIUtils.encodeURIComponent

final class Feed(
    router: Router[Route],
    transport: Fetcher,
    allowed: Allowed[Permission.ResearchRead],
    controls: Option[(RunInfo.Id, RunInfo.Status, () => Unit) -> Node] = None,
    jobControls: Option[(JobInfo.Id, JobInfo.Status, () => Unit) -> Node] = None
):
  private given Allowed[Permission.ResearchRead] = allowed
  private given Paged.Keyed[Entry, Entry.Key]:
    def key(row: Entry): Entry.Key = row.key

  def full(
      goal: Option[ActivityPage.Goal],
      ticks: EventStream[Unit],
      show: Option[ActivityPage.Show] = None
  ): HtmlElement =
    val request = Request.of(ActivityOperations, ActivityOperations.Page, transport)
    val pages = Pages[ActivityPage.Asked, ActivityPage, Entry, ActivityPage.Cursor, Entry.Key](
      request,
      page => (page.entries, page.next)
    )
    val turn = Var(Pages.Turn.First)
    def first(): Unit =
      turn.set(Pages.Turn.First)
      pages.ask(Feed.asked(show, goal, limit = None, before = None))
    div(
      Classes.of(Class.ActivityPane),
      pages.binders,
      ticks --> (_ => if turn.now() == Pages.Turn.First then first()),
      p(
        Classes.bound(pages.state.map(Sidebar.statusClasses)),
        child.text <-- pages.state.map(Sidebar.line[ActivityPage](Feed.counted))
      ),
      child <-- pages.rows
        .map(_.rows.isEmpty)
        .distinct
        .map(empty => if empty then p(Classes.of(Class.Status), "Nothing here yet.") else emptyNode),
      ul(
        Classes.of(Class.ActivityList),
        children <-- pages.rows
          .map(_.rows)
          .split(entry => (entry.key, entry.state, entry.error))((_, entry, _) => row(entry, () => first()))
      ),
      button(
        Classes.of(Class.Btn),
        "Show older",
        disabled <-- pages.rows
          .combineWith(pages.state)
          .map((page, state) => page.next.isEmpty || Activity.loading(state)),
        onClick --> { _ =>
          turn.set(Pages.Turn.More)
          pages.more(cursor => Feed.asked(show, goal, limit = None, before = Some(cursor)))
        }
      ),
      onMountCallback(_ => first())
    )

  def recent(goal: Option[ActivityPage.Goal], limit: ActivityPage.Limit): HtmlElement =
    val request = Request.of(ActivityOperations, ActivityOperations.Page, transport)
    def reload(): Unit = request.run(Feed.asked(show = None, goal, limit = Some(limit), before = None))
    div(
      child <-- request.state.map {
        case Loaded.Ready(page) =>
          if page.entries.isEmpty then p(Classes.of(Class.CardRow, Class.Muted), "Nothing yet.")
          else ul(Classes.of(Class.ActivityList), page.entries.map(row(_, () => reload())))
        case loaded @ (Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_)) =>
          p(Classes.of(Sidebar.statusClasses(loaded)*), Feed.waiting(loaded))
      },
      onMountCallback(_ => reload())
    )

  private def row(entry: Entry, changed: () => Unit): HtmlElement =
    li(
      Classes.of(Class.ActivityRow),
      if Feed.troubled(entry) then Classes.of(Class.IsProblem) else emptyMod,
      span(Classes.of(Class.ActivityWhen), Feed.when(entry)),
      div(
        Classes.of(Class.ActivityMain),
        div(Classes.of(Class.ActivityWhat), Feed.headline(entry)),
        entry.error.map(error => div(Classes.of(Class.ActivityError), Feed.written(error).take(300))),
        div(Classes.of(Class.ActivityRefs, Class.Muted), Feed.kind(entry), refs(entry))
      ),
      Feed
        .controlled(entry)
        .fold(emptyNode)((id, status) =>
          controls.fold(emptyNode)(made => div(Classes.of(Class.ActivityActions), made(id, status, changed)))
        ),
      Feed
        .controlledJob(entry)
        .fold(emptyNode)((id, status) =>
          jobControls.fold(emptyNode)(made => div(Classes.of(Class.ActivityActions), made(id, status, changed)))
        )
    )

  private def refs(entry: Entry): Seq[Modifier[HtmlElement]] =
    Seq(
      entry.goal.map(goal =>
        span(
          " for goal ",
          a(Route.followed(Route.GoalPage(Goal.Slug.lift.carried(goal)), router.go), Feed.written(goal))
        )
      ),
      entry.job.flatMap(job =>
        entry.kind match
          case Entry.Kind.Run =>
            Feed.run(job).map(id => span(" · ", a(Route.followed(Route.RunPage(id), router.go), "see what it did")))
          case Entry.Kind.Job =>
            Some(span(" · ", a(Route.followed(Route.JobPage(JobInfo.Id.lift.carried(job)), router.go), "the job")))
          case Entry.Kind.Log | Entry.Kind.Decision =>
            val label = if entry.by.forall(_ == Entry.Writer("agent")) then "agent work " else "job "
            Some(
              span(
                " · by ",
                Feed
                  .run(job)
                  .fold[HtmlElement](span(label, Feed.written(job).take(8)))(id =>
                    a(Route.followed(Route.RunPage(id), router.go), label, Feed.written(job).take(8))
                  )
              )
            )
      ),
      entry.citekey
        .filter(_ => entry.kind != Entry.Kind.Decision)
        .map(citekey => span(" · ", a(href := s"/source/${Feed.segment(citekey)}", Feed.written(citekey)))),
      entry.article.map(slug => span(" · ", a(href := s"/article/${Feed.segment(slug)}", Feed.written(slug)))),
      entry.approval.map(id => span(" · decision #", Feed.written(id)))
    ).flatten

object Feed:
  def asked(
      show: Option[ActivityPage.Show],
      goal: Option[ActivityPage.Goal],
      limit: Option[ActivityPage.Limit],
      before: Option[ActivityPage.Cursor]
  ): ActivityPage.Asked =
    ActivityPage.Asked(show = show, since = None, goal = goal, limit = limit, before = before)

  private def going: Vector[(Entry.State, String)] = Vector(
    Entry.State("running") -> "Running",
    Entry.State("queued") -> "Waiting its turn",
    Entry.State("waiting") -> "Waits for you"
  )

  private def stopped: Vector[(Entry.State, String)] = Vector(
    Entry.State("paused") -> "Paused",
    Entry.State("failed") -> "Problem",
    Entry.State("cancelled") -> "Cancelled"
  )

  def when(entry: Entry): String =
    val minute = written(entry.endedAt.getOrElse(entry.at)).take(16).replace('T', ' ')
    entry.kind match
      case Entry.Kind.Run | Entry.Kind.Job =>
        val state = entry.state
        going
          .find((known, _) => state.contains(known))
          .map(_._2)
          .getOrElse(stopped.find((known, _) => state.contains(known)).fold("Done")(_._2) + s" · $minute")
      case Entry.Kind.Decision => s"You decided · $minute"
      case Entry.Kind.Log      => s"Note · $minute"

  def troubled(entry: Entry): Boolean = entry.state.contains(Entry.State("failed"))

  private def steerable: Set[Entry.State] =
    Set(Entry.State("running"), Entry.State("queued"), Entry.State("paused"), Entry.State("waiting"))

  def controlledJob(entry: Entry): Option[(JobInfo.Id, JobInfo.Status)] =
    if entry.kind != Entry.Kind.Job then None
    else
      for
        state <- entry.state.filter(steerable)
        job <- entry.job
        id <- summon[DomValue[JobInfo.Id]].read(written(job)).toOption
        status <- summon[DomValue[JobInfo.Status]].read(written(state)).toOption
      yield (id, status)

  def controlled(entry: Entry): Option[(RunInfo.Id, RunInfo.Status)] =
    if entry.kind != Entry.Kind.Run then None
    else
      for
        state <- entry.state.filter(steerable)
        job <- entry.job
        id <- run(job)
        status <- summon[DomValue[RunInfo.Status]].read(written(state)).toOption
      yield (id, status)

  def kind(entry: Entry): String = entry.kind match
    case Entry.Kind.Run      => "Agent work"
    case Entry.Kind.Job      => "Background job"
    case Entry.Kind.Log      => "Note"
    case Entry.Kind.Decision => "You decided"

  def headline(entry: Entry): String =
    val what = entry.what.fold("")(written(_))
    val subject = entry.citekey.map(written(_)).orElse(entry.target.map(written(_))).fold("")(value => s" — $value")
    val line = entry.kind match
      case Entry.Kind.Run | Entry.Kind.Job => what + subject
      case Entry.Kind.Log                  => entry.text.fold("")(written(_))
      case Entry.Kind.Decision             =>
        what + entry.state.fold("")(state => s" (${written(state)})") + entry.text.fold("")(text =>
          s" — ${written(text)}"
        )
    line.replace('\n', ' ').take(240)

  def counted(page: ActivityPage): String =
    s"${written(page.counts.running)} running now · ${written(page.counts.problemsWeek)} problems in the last 7 days"

  def waiting[A](loaded: Loaded[A]): String = loaded match
    case Loaded.Loading(_) | Loaded.Idle                           => "Loading…"
    case Loaded.Ready(_)                                           => ""
    case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => "The activity could not be read."

  def run(job: Entry.Job): Option[RunInfo.Id] = summon[DomValue[RunInfo.Id]].read(written(job)).toOption

  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  private def segment[T](value: T)(using DomValue[T]): String = encodeURIComponent(written(value))

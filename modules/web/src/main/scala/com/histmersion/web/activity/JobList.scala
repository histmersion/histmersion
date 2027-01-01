package com.histmersion
package web.activity

import api.jobs.{JobInfo, JobPage, JobsOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import kernel.boundary.dom.DomValue
import web.explore.results.{Paged, Pages, Sidebar}
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.{HashState, Router}
import web.shell.Route
import web.time.Ago
import web.windows.UiState

import com.raquo.laminar.api.L.*

import java.time.{Clock, Instant}
import java.util.Locale

import scala.scalajs.js.URIUtils.encodeURIComponent
import scala.util.Try

final class JobList(
    hash: HashState[UiState],
    router: Router[Route],
    transport: Fetcher,
    clock: Clock,
    ticks: EventStream[Unit]
):
  import JobList.given

  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.SettingsRead] = allowed
      val request = Request.of(JobsOperations, JobsOperations.Page, transport)
      val pages =
        Pages[JobPage.Asked, JobPage, JobInfo, JobPage.Cursor, JobInfo.Id](request, page => (page.jobs, page.next))
      val turn = Var(Pages.Turn.First)
      val selection = hash.current.map(_.jobs).distinct
      def first(chosen: JobSelection): Unit =
        turn.set(Pages.Turn.First)
        pages.ask(JobList.asked(chosen, before = None))
      div(
        Classes.of(Class.ActivityPane),
        filters(pages.state, () => first(hash.now().jobs)),
        pages.binders,
        selection --> first,
        ticks.withCurrentValueOf(pages.rows) --> (shown =>
          if turn.now() == Pages.Turn.First && shown.rows.exists(job => JobList.live(job.status)) then
            first(hash.now().jobs)
        ),
        p(
          Classes.bound(pages.state.map(Sidebar.statusClasses)),
          role := "status",
          child.text <-- pages.state.map(Sidebar.line[JobPage](_ => ""))
        ),
        child <-- pages.rows
          .map(_.rows.isEmpty)
          .combineWith(pages.state.map(_.shown.isDefined), selection)
          .distinct
          .map((empty, answered, chosen) =>
            if empty && answered then p(Classes.of(Class.Status), JobList.emptyLine(chosen)) else emptyNode
          ),
        ul(Classes.of(Class.JobList), children <-- pages.rows.map(_.rows).split(_.id)((_, _, updates) => row(updates))),
        button(
          typ := "button",
          Classes.of(Class.Btn),
          "Show older",
          disabled <-- pages.rows
            .combineWith(pages.state)
            .map((page, state) => page.next.isEmpty || Activity.loading(state)),
          onClick --> { _ =>
            turn.set(Pages.Turn.More)
            pages.more(cursor => JobList.asked(hash.now().jobs, before = Some(cursor)))
          }
        )
      )
    }

  private def filters(state: Signal[Loaded[JobPage]], refresh: () => Unit): HtmlElement =
    div(
      Classes.of(Class.Toolbar),
      div(
        Classes.of(Class.BtnGroup),
        role := "group",
        aria.label := "Job state",
        (None +: JobList.states.map(Some(_))).map { status =>
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnToggle),
            Classes.when(hash.current.map(_.jobs.status == status), Class.IsCurrent),
            aria.pressed <-- hash.current.map(_.jobs.status == status).map(_.toString),
            title := JobList.stateMeaning(status),
            JobList.filterLabel(status),
            onClick --> (_ => hash.update(current => current.selectingJobs(JobSelection(status, current.jobs.kind))))
          )
        }
      ),
      select(
        Classes.of(Class.Field),
        aria.label := "Job kind",
        children <-- state
          .map(_.shown.toVector.flatMap(_.kinds))
          .combineWith(hash.current.map(_.jobs.kind))
          .map((offered, chosen) => JobList.kindChoices(offered, chosen))
          .distinct
          .map(_.map { (kind, label) =>
            option(
              value := kind.fold("")(JobList.written(_)),
              selected := kind == hash.now().jobs.kind,
              label
            )
          }),
        onChange.mapToValue --> (text =>
          hash.update(current =>
            current.selectingJobs(JobSelection(current.jobs.status, JobSelection.entry[JobInfo.Kind](text)))
          )
        )
      ),
      button(typ := "button", Classes.of(Class.Btn), "Refresh", onClick --> (_ => refresh()))
    )

  def card(job: JobInfo): HtmlElement = ul(Classes.of(Class.JobList), row(Val(job)))

  private def row(updates: Signal[JobInfo]): HtmlElement =
    li(
      Classes.of(Class.ActivityRow),
      span(
        Classes.of(Class.JobState),
        Classes.bound(updates.map(shown => Seq(JobList.stateClass(shown.status)))),
        child.text <-- updates.map(shown => JobList.statusLabel(shown.status))
      ),
      div(
        child <-- updates.map(subject),
        child.maybe <-- updates.map(
          _.progress.map(progress => p(Classes.of(Class.JobProgress), JobList.written(progress)))
        ),
        children <-- updates.map(
          _.problems.toVector
            .flatMap(_.toVector)
            .map(problem => p(Classes.of(Class.JobError), JobList.written(problem.text)))
        ),
        p(
          Classes.of(Class.Muted),
          child <-- updates
            .map(_.id)
            .distinct
            .map(id => a(Route.followed(Route.JobPage(id), router.go), s"job ${JobList.written(id).take(8)}")),
          child.text <-- updates.map(job => JobList.timesLine(job, clock.instant()))
        )
      )
    )

  private def subject(job: JobInfo): HtmlElement =
    p(
      job.citekey match
        case Some(citekey) if JobList.stored(job) =>
          a(href := s"/source/${encodeURIComponent(JobList.written(citekey))}", JobList.written(citekey))
        case Some(citekey) => code(title := "not stored yet", JobList.written(citekey))
        case None          => JobInfo.Subject.of(job).fold(emptyNode)(found => span(JobList.written(found))),
      span(Classes.of(Class.Muted), s" · ${JobList.kindLabel(job.kind)}"),
      job.acquireItem.map(item =>
        span(
          Classes.of(Class.Muted),
          title := JobList.itemNote(job, item),
          s" · for acquisition item ${JobList.written(item)}"
        )
      )
    )

object JobList:
  given Paged.Keyed[JobInfo, JobInfo.Id] = _.id

  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def states: Vector[JobInfo.Status] = Vector(
    JobInfo.Status.Queued,
    JobInfo.Status.Running,
    JobInfo.Status.Paused,
    JobInfo.Status.Done,
    JobInfo.Status.Failed,
    JobInfo.Status.Cancelled
  )

  def asked(selection: JobSelection, before: Option[JobPage.Cursor]): JobPage.Asked =
    JobPage.Asked(
      kind = selection.kind,
      status = selection.status,
      limit = Some(JobPage.Limit(100)),
      before = before,
      since = None,
      until = None,
      subject = None
    )

  def live(status: JobInfo.Status): Boolean =
    status == JobInfo.Status.Queued || status == JobInfo.Status.Running

  def statusLabel(status: JobInfo.Status): String =
    val text = written(status)
    text.take(1).toUpperCase(Locale.ROOT) + text.drop(1)

  def filterLabel(status: Option[JobInfo.Status]): String = status.fold("All")(statusLabel)

  def stateMeaning(status: Option[JobInfo.Status]): String = status match
    case None                                           => "Every job, whatever its state."
    case Some(found) if found == JobInfo.Status.Queued  => "Waiting for a free worker; it starts by itself."
    case Some(found) if found == JobInfo.Status.Running =>
      "A worker is doing it now; its progress line says how far it got."
    case Some(found) if found == JobInfo.Status.Done   => "Finished without an error; an ingest's source is stored now."
    case Some(found) if found == JobInfo.Status.Failed =>
      "Ended with the error shown on its row, was cancelled before it started, or was interrupted by a server restart."
    case Some(found) if found == JobInfo.Status.Paused =>
      "A person paused it after one of its parts; resumed, it goes on with the parts it had not done."
    case Some(_) => "A person cancelled it; it stopped after the part it was on."

  def stateClass(status: JobInfo.Status): Class =
    if status == JobInfo.Status.Running then Class.StateInReview
    else if status == JobInfo.Status.Done then Class.StateDone
    else if status == JobInfo.Status.Failed then Class.StateMajorsOpen
    else if status == JobInfo.Status.Paused then Class.StateStopped
    else Class.StateQueued

  def kindLabel(kind: JobInfo.Kind): String =
    val words = written(kind).replace('-', ' ').replace('_', ' ').trim
    words.take(1).toUpperCase(Locale.ROOT) + words.drop(1)

  def kindChoices(
      offered: Vector[JobPage.KindCount],
      chosen: Option[JobInfo.Kind]
  ): Vector[(Option[JobInfo.Kind], String)] =
    val counted = offered.map(found => (Some(found.kind), s"${kindLabel(found.kind)} (${written(found.count)})"))
    val kept = chosen.filterNot(kind => offered.exists(_.kind == kind)).map(kind => (Some(kind), kindLabel(kind)))
    ((None, "Every kind") +: counted) ++ kept.toVector

  def stored(job: JobInfo): Boolean = job.status == JobInfo.Status.Done || job.kind == JobInfo.Kind("reocr")

  def itemNote(job: JobInfo, item: JobInfo.AcquireItem): String =
    if job.status == JobInfo.Status.Done then s"acquisition item ${written(item)} was ticked off by this job"
    else s"acquisition item ${written(item)} is ticked off when this job succeeds"

  def emptyLine(selection: JobSelection): String =
    if selection.kind.isDefined then "No jobs match the filter."
    else selection.status.fold("No background jobs yet.")(status => s"No ${written(status)} jobs.")

  def timesLine(job: JobInfo, now: Instant): String =
    val started = ago(written(job.createdAt), now).fold("")(phrase => s" · started $phrase")
    val updated =
      if written(job.updatedAt) == written(job.createdAt) then ""
      else ago(written(job.updatedAt), now).fold("")(phrase => s" · updated $phrase")
    started + updated

  private def ago(stamp: String, now: Instant): Option[String] =
    Try(Instant.parse(stamp)).toOption.map(past => Ago.between(past = past, now = now).phrase)

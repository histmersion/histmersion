package com.histmersion
package web.settings

import api.jobs.{JobInfo, JobsOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.instance.UiConfig
import web.explore.Delay
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*

final class Downloads(transport: Fetcher):
  private val jobs: Var[Vector[JobInfo.Id]] = Var(Vector.empty)

  def started(job: JobInfo): Unit = jobs.update(current => (current :+ job.id).distinct)

  def element(held: Entitlements, config: UiConfig): HtmlElement =
    held.allowed[Permission.InstanceRead].fold[HtmlElement](span()) { allowed =>
      given Allowed[Permission.InstanceRead] = allowed
      Panels.card(
        "Downloads",
        child.text <-- jobs.signal.map(current => if current.isEmpty then "No downloads started in this page." else ""),
        children <-- jobs.signal.split(identity)((id, _, _) => row(id, held, config))
      )
    }

  private def row(id: JobInfo.Id, held: Entitlements, config: UiConfig)(using
      Allowed[Permission.InstanceRead]
  ): HtmlElement =
    val read = Request.of(JobsOperations, JobsOperations.Show, transport)
    val current = Var(Option.empty[JobInfo])
    div(
      Classes.of(Class.SettingRow),
      read.state --> {
        case Loaded.Ready(job) => current.set(Some(job))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      strong(Sidebar.written(id)),
      Panels.status(read.state)(_ => ""),
      p(Classes.of(Class.Status), child.text <-- current.signal.map(_.fold("")(Downloads.line))),
      child.text <-- current.signal.map(
        _.fold("")(_.problems.fold("")(_.toVector.map(problem => Sidebar.written(problem.text)).mkString("; ")))
      ),
      held.allowed[Permission.SettingsWrite].fold(emptyNode) { allowed =>
        given Allowed[Permission.SettingsWrite] = allowed
        val pause = Request.of(JobsOperations, JobsOperations.Pause, transport)
        val resume = Request.of(JobsOperations, JobsOperations.Resume, transport)
        val cancel = Request.of(JobsOperations, JobsOperations.Cancel, transport)
        div(
          child <-- current.signal.map(_.filter(Downloads.active)).map {
            case None      => emptyNode
            case Some(job) =>
              div(
                Classes.of(Class.Toolbar),
                if job.status == JobInfo.Status.Paused then Panels.action("Resume", resume, () => id)(Downloads.line)
                else Panels.action("Pause", pause, () => id)(Downloads.line),
                Panels.action("Cancel", cancel, () => id)(Downloads.line)
              )
          },
          pause.state --> (loaded => loaded.shown.foreach(job => current.set(Some(job)))),
          resume.state --> (loaded => loaded.shown.foreach(job => current.set(Some(job)))),
          cancel.state --> (loaded => loaded.shown.foreach(job => current.set(Some(job))))
        )
      },
      Delay.ticking(Delay.configured(config.jobPollMs)) --> (_ =>
        if current.now().forall(Downloads.active) then read.run(id)
      ),
      onMountCallback(_ => read.run(id))
    )

object Downloads:
  def active(job: JobInfo): Boolean =
    job.status == JobInfo.Status.Queued || job.status == JobInfo.Status.Running || job.status == JobInfo.Status.Paused

  def line(job: JobInfo): String = s"${Sidebar.written(job.kind)} · ${Sidebar.written(
      job.status
    )}${job.progress.fold("")(progress => s" · ${Sidebar.written(progress)}")}"

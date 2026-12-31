package com.histmersion
package web.items

import api.catalogue.events.{Event, EventsOperations}
import api.catalogue.pictures.CardPicture
import api.catalogue.places.{Place, PlacesOperations}
import api.jobs.{JobInfo, JobsOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.kernel.time.Year
import api.settings.instance.{InstanceOperations, UiConfig}
import kernel.boundary.dom.DomValue
import web.activity.{Activity, JobList}
import web.activity.Activity.Tab as ActivityTab
import web.explore.{Delay, Explore}
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.Addressed
import web.shell.Route

import com.raquo.laminar.api.L.*

import scala.scalajs.js.URIUtils.encodeURIComponent

final class ItemPage(held: Entitlements, transport: Fetcher, ticks: UiConfig => EventStream[Unit] = ItemPage.ticks):
  def place(id: Place.Id): HtmlElement = held.allowed[Permission.CatalogueRead].fold(Sidebar.refused) { allowed =>
    given Allowed[Permission.CatalogueRead] = allowed
    val request = Request.of(PlacesOperations, PlacesOperations.Show, transport)
    div(
      Classes.of(Class.ItemPage),
      ItemPage.link(Route.Explore, "Back to the map"),
      p(
        Classes.bound(request.state.map(Sidebar.statusClasses)),
        child.text <-- request.state.map(Sidebar.line[Place.Detail](_ => ""))
      ),
      child <-- request.state.map(_.shown).map(_.fold[HtmlElement](div())(ItemPage.placeCard)),
      onMountCallback(_ => request.run((id, None, Some(true))))
    )
  }

  def event(id: Event.Id): HtmlElement = held.allowed[Permission.CatalogueRead].fold(Sidebar.refused) { allowed =>
    given Allowed[Permission.CatalogueRead] = allowed
    val request = Request.of(EventsOperations, EventsOperations.Show, transport)
    div(
      Classes.of(Class.ItemPage),
      ItemPage.link(Route.Explore, "Back to the map"),
      p(
        Classes.bound(request.state.map(Sidebar.statusClasses)),
        child.text <-- request.state.map(Sidebar.line[Event.Entry](_ => ""))
      ),
      child <-- request.state.map(_.shown).map(_.fold[HtmlElement](div())(ItemPage.eventCard)),
      onMountCallback(_ => request.run(id))
    )
  }

  def job(id: JobInfo.Id, listed: Node = emptyNode, card: Option[JobInfo -> HtmlElement] = None): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.SettingsRead] = allowed
      val request = Request.of(JobsOperations, JobsOperations.Show, transport)
      val config = Request.bootstrap(InstanceOperations, InstanceOperations.Config, transport)
      div(
        Classes.of(Class.ItemPage),
        ItemPage.link(Route.Activity(ActivityTab.JobList), "All background jobs"),
        p(
          Classes.bound(request.state.map(Sidebar.statusClasses)),
          child.text <-- request.state.map(Sidebar.line[JobInfo](_ => ""))
        ),
        child <-- request.state
          .map(_.shown)
          .map(_.fold[HtmlElement](div()) { job =>
            card.fold(facts(job))(shown => div(h1(JobList.kindLabel(job.kind)), shown(job)))
          }),
        controls(request.state.map(_.shown.map(_.status)).distinct, id, () => request.run(id)),
        listed,
        p(Classes.of(Class.Status), child.text <-- config.state.map(Explore.settingsLine)),
        child <-- config.state
          .map(Explore.ready)
          .distinct
          .combineWith(request.state.map(_.shown.forall(job => ItemPage.live(job.status))).distinct)
          .map {
            case (Some(settings), true) => div(ticks(settings) --> (_ => request.run(id)))
            case (None, _) | (_, false) => emptyNode
          },
        onMountCallback { _ => request.run(id); config.run(()) }
      )
    }

  private def facts(job: JobInfo): HtmlElement =
    div(
      h1(JobList.kindLabel(job.kind)),
      dl(
        Classes.of(Class.Facts),
        dt("Job"),
        dd(ItemPage.written(job.id)),
        dt("State"),
        dd(ItemPage.written(job.status)),
        dt("Created"),
        dd(ItemPage.written(job.createdAt)),
        dt("Updated"),
        dd(ItemPage.written(job.updatedAt))
      ),
      JobInfo.Subject.of(job).map(subject => p(ItemPage.written(subject))),
      job.citekey.map(key => a(href := s"/source/${ItemPage.segment(key)}", ItemPage.written(key))),
      job.progress.map(progress => p(ItemPage.written(progress))),
      job.problems.map(problems =>
        ul(Classes.of(Class.StatusFailed), problems.toVector.map(problem => li(ItemPage.written(problem.text))))
      )
    )

  def controlsFor(id: JobInfo.Id, status: JobInfo.Status, changed: () => Unit): HtmlElement =
    controls(Val(Some(status)), id, changed)

  private def controls(status: Signal[Option[JobInfo.Status]], id: JobInfo.Id, changed: () => Unit): HtmlElement =
    held.allowed[Permission.SettingsWrite].fold(div()) { allowed =>
      given Allowed[Permission.SettingsWrite] = allowed
      val pause = Request.of(JobsOperations, JobsOperations.Pause, transport)
      val resume = Request.of(JobsOperations, JobsOperations.Resume, transport)
      val cancel = Request.of(JobsOperations, JobsOperations.Cancel, transport)
      val busy = pause.state
        .combineWith(resume.state, cancel.state)
        .map((pausing, resuming, cancelling) =>
          Activity.loading(pausing) || Activity.loading(resuming) || Activity.loading(cancelling)
        )
      div(
        Classes.of(Class.Toolbar),
        div(
          Classes.of(Class.BtnGroup),
          children <-- status.map(_.fold(Vector.empty[ItemPage.Action])(ItemPage.actions)).split(identity) {
            (action, _, _) =>
              val request = action match
                case ItemPage.Action.Pause  => pause
                case ItemPage.Action.Resume => resume
                case ItemPage.Action.Cancel => cancel
              button(Classes.of(Class.Btn), action.label, disabled <-- busy, onClick --> (_ => request.run(id)))
          }
        ),
        Vector(pause, resume, cancel).map { request =>
          p(
            Classes.of(Class.Status),
            child.text <-- request.state.map(Sidebar.line[JobInfo](_ => "")),
            request.state --> {
              case Loaded.Ready(_) => changed()
              case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
            }
          )
        }
      )
    }

object ItemPage:
  def ticks(config: UiConfig): EventStream[Unit] = Delay.ticking(Delay.configured(config.jobPollMs)).drop(1).mapTo(())

  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  private def segment[T](value: T)(using DomValue[T]): String =
    encodeURIComponent(written(value))

  enum Action(val label: String) derives CanEqual:
    case Pause extends Action("Pause")
    case Resume extends Action("Resume")
    case Cancel extends Action("Cancel")

  def actions(status: JobInfo.Status): Vector[Action] =
    if status == JobInfo.Status.Running then Vector(Action.Pause, Action.Cancel)
    else if status == JobInfo.Status.Paused then Vector(Action.Resume, Action.Cancel)
    else if status == JobInfo.Status.Queued then Vector(Action.Cancel)
    else Vector.empty

  def live(status: JobInfo.Status): Boolean = actions(status).nonEmpty

  private def link(route: Route, label: String): HtmlElement =
    a(Classes.of(Class.Btn), href := Addressed.pathname(summon[Addressed[Route]].path(route)), label)

  def placeCard(detail: Place.Detail): HtmlElement =
    val place = detail.place
    articleTag(
      h1(written(place.label)),
      p(
        Classes.of(Class.Status),
        written(place.kind),
        " · ",
        written(Place.openPeriodText(start = place.periodStart, end = place.periodEnd))
      ),
      code(written(place.id)),
      if detail.contested == Place.Contested(literal = true) || place.contested == Place.Contested(literal = true) then
        p(Classes.of(Class.Status, Class.StatusWaiting), "Contested extent")
      else emptyNode,
      detail.descriptions.map(description => p(written(description.text))),
      p("Also known as: ", written(place.names)),
      detail.siteType.map(siteType => p("Site type: ", written(siteType))),
      detail.counts.map(counts =>
        p(
          s"${written(counts.sources)} sources · ${written(counts.findings)} findings · ${written(counts.articles)} articles · ${written(counts.events)} events"
        )
      ),
      detail.media.headOption.map(picture),
      if detail.parents.isEmpty then emptyNode
      else
        sectionTag(h2("Part of"), detail.parents.map(parent => link(Route.PlacePage(parent.id), written(parent.label))))
      ,
      if detail.children.isEmpty then emptyNode
      else
        sectionTag(h2("Contains"), detail.children.map(child => link(Route.PlacePage(child.id), written(child.label))))
      ,
      if detail.types.isEmpty then emptyNode
      else sectionTag(h2("Types"), ul(detail.types.map(each => li(written(each.typeLabel))))),
      if detail.links.isEmpty then emptyNode
      else
        sectionTag(
          h2("External identifiers"),
          ul(detail.links.map(each => li(written(each.scheme), ": ", written(each.externalId))))
        )
      ,
      place.source.map(source => p("Source: ", written(source)))
    )

  def eventCard(detail: Event.Entry): HtmlElement =
    val event = detail.event
    articleTag(
      h1(written(event.label)),
      p(Classes.of(Class.Status), written(event.kind), " · ", written(event.historicity), " · ", written(event.scale)),
      p(Year.span(start = event.timeSpan.notBefore, end = event.timeSpan.notAfter)),
      code(written(event.id)),
      event.description.map(description => p(written(description))),
      p(Classes.of(Class.Status), "Dating precision: ", written(event.precision)),
      detail.media.headOption.map(picture),
      event.placeId.map(id => link(Route.PlacePage(id), "Place")),
      detail.parent.map(parent => div("Part of ", link(Route.EventPage(parent.id), written(parent.label)))),
      if detail.children.isEmpty then emptyNode
      else
        sectionTag(
          h2("Sub-events"),
          detail.children.map(child => link(Route.EventPage(child.id), written(child.label)))
        )
      ,
      if detail.sources.isEmpty then emptyNode
      else
        sectionTag(
          h2("Attested by"),
          ul(
            detail.sources.map(source =>
              li(
                a(
                  href := s"/source/${segment(source.citekey)}",
                  source.title.fold(written(source.citekey))(written(_))
                ),
                source.quote.map(quote => p(written(quote)))
              )
            )
          )
        )
      ,
      if detail.articles.isEmpty then emptyNode
      else
        sectionTag(
          h2("Articles citing those sources"),
          ul(
            detail.articles.map(article =>
              li(
                a(href := s"/article/${segment(article.slug)}", written(article.title))
              )
            )
          )
        )
      ,
      if detail.findings.isEmpty then emptyNode
      else
        sectionTag(
          h2("Findings near it"),
          ul(
            detail.findings.map(finding =>
              li(
                a(href := s"/source/${segment(finding.citekey)}", written(finding.claim)),
                s" · ${written(finding.km)} km · ${written(finding.yearGap)} years apart"
              )
            )
          )
        )
      ,
      if detail.candidates.isEmpty then emptyNode
      else
        sectionTag(
          h2("Possibly discussed in"),
          p(Classes.of(Class.Status), "Unconfirmed"),
          ul(
            detail.candidates.map(candidate =>
              li(
                a(
                  href := s"/source/${segment(candidate.citekey)}",
                  candidate.title.fold(written(candidate.citekey))(written(_))
                ),
                candidate.reasons.map(written(_)).mkString(" · ")
              )
            )
          )
        )
      ,
      if detail.catalogue.isEmpty then emptyNode
      else
        sectionTag(
          h2("Catalogue"),
          ul(
            detail.catalogue.map(record =>
              li(
                written(record.title),
                " · ",
                written(record.providerId),
                " · ",
                written(record.licence),
                " · ",
                written(record.citation),
                record.url.map(url => a(href := written(url), "Catalogue record"))
              )
            )
          )
        )
      ,
      if detail.leads.isEmpty then emptyNode
      else
        sectionTag(
          h2("Leads"),
          ul(
            detail.leads.map(lead =>
              li(
                written(lead.text),
                lead.actions.map(action => p(written(action.label), " ", code(written(action.command))))
              )
            )
          )
        )
    )

  private def picture(media: CardPicture): HtmlElement =
    figure(
      Classes.of(Class.ItemPicture),
      img(src := written(media.url), alt := written(media.credit)),
      figCaption(
        media.sourceUrl.fold[Modifier[HtmlElement]](written(media.credit))(url =>
          a(href := written(url), written(media.credit))
        ),
        media.license.map(license =>
          span(
            " · ",
            media.licenseUrl.fold[Modifier[HtmlElement]](written(license))(url =>
              a(href := written(url), written(license))
            )
          )
        )
      )
    )

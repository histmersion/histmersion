package com.histmersion
package web.shell

import api.automation.agents.RunInfo
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.catalogue.events.Event
import api.catalogue.places.Place
import api.jobs.JobInfo
import kernel.boundary.dom.DomValue
import web.activity.Activity.Tab as ActivityTab
import web.kernel.route.Addressed

import com.raquo.laminar.api.L.*
import org.scalajs.dom.MouseEvent

import scala.scalajs.js.JavaScriptException
import scala.scalajs.js.URIUtils.{decodeURIComponent, encodeURIComponent}

enum Route derives CanEqual:
  case Explore
  case Library(section: LibrarySection)
  case Research(section: ResearchSection)
  case GoalPage(slug: Goal.Slug)
  case Activity(shown: ActivityTab)
  case PlacePage(id: Place.Id)
  case EventPage(id: Event.Id)
  case JobPage(id: JobInfo.Id)
  case RunPage(id: RunInfo.Id)
  case ManagerPage(id: ManagerInfo.Id)
  case Settings(section: SettingsSection)
  case Setup

  def tab: Option[Route.Tab] = this match
    case GoalPage(_)                 => Some(Route.Tab.Research)
    case Explore                     => Some(Route.Tab.Explore)
    case Library(_)                  => Some(Route.Tab.Library)
    case Research(_)                 => Some(Route.Tab.Research)
    case Activity(_) | JobPage(_)    => Some(Route.Tab.Research)
    case RunPage(_) | ManagerPage(_) => Some(Route.Tab.Research)
    case PlacePage(_) | EventPage(_) => Some(Route.Tab.Explore)
    case Settings(_)                 => Some(Route.Tab.Settings)
    case Setup                       => None

  def label: String = this match
    case Explore           => "Explore"
    case Library(section)  => section.label
    case Research(section) => section.label
    case GoalPage(_)       => "Goal"
    case Activity(_)       => "Activity"
    case PlacePage(_)      => "Place"
    case EventPage(_)      => "Event"
    case JobPage(_)        => "Job"
    case RunPage(_)        => "Agent run"
    case ManagerPage(_)    => "Agent manager"
    case Settings(section) => section.label
    case Setup             => "Setup"

object Route:
  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  def address(route: Route): String = Addressed.pathname(summon[Addressed[Route]].path(route))

  def plain(event: MouseEvent): Boolean =
    event.button == 0 && !(event.metaKey || event.ctrlKey || event.shiftKey || event.altKey)

  def followed(route: Route, go: Route => Unit): Modifier[HtmlElement] = Seq(
    href := address(route),
    onClick.filter(plain).preventDefault --> (_ => go(route))
  )

  enum Tab(val label: String, val entry: Route) derives CanEqual:
    case Explore extends Tab("Explore", Route.Explore)
    case Library extends Tab("Library", Route.Library(LibrarySection.Sources))
    case Research extends Tab("Research", Route.Research(ResearchSection.Overview))
    case Settings extends Tab("Settings", Route.Settings(SettingsSection.General))

    def sections: Vector[Route] = this match
      case Tab.Explore  => Vector.empty
      case Tab.Library  => LibrarySection.values.toVector.map(Route.Library(_))
      case Tab.Research =>
        ResearchSection.values.toVector.map {
          case ResearchSection.Activity => Route.Activity(ActivityTab.Everything)
          case section @ (ResearchSection.Overview | ResearchSection.State | ResearchSection.Decisions |
              ResearchSection.Goals | ResearchSection.Backlog | ResearchSection.Acquire | ResearchSection.Models) =>
            Route.Research(section)
        }
      case Tab.Settings => SettingsSection.values.toVector.map(Route.Settings(_))

  given addressed: Addressed[Route]:
    def home: Route = Route.Explore

    def path(route: Route): Vector[String] = route match
      case GoalPage(slug)                     => Vector("research", "goals", encodeURIComponent(written(slug)))
      case Explore                            => Vector("explore")
      case Library(section)                   => Vector("library", section.slug)
      case Research(ResearchSection.Overview) => Vector("research")
      case Research(section)                  => Vector("research", section.slug)
      case Activity(ActivityTab.Everything)   => Vector("research", "activity")
      case Activity(tab)                      => Vector("research", "activity", tab.slug)
      case PlacePage(id)                      => Vector("place", encodeURIComponent(written(id)))
      case EventPage(id)                      => Vector("event", encodeURIComponent(written(id)))
      case JobPage(id)                        => Vector("job", encodeURIComponent(written(id)))
      case RunPage(id)                        => Vector("run", encodeURIComponent(written(id)))
      case ManagerPage(id)                    => Vector("manager", encodeURIComponent(written(id)))
      case Settings(section)                  => Vector("settings", section.slug)
      case Setup                              => Vector("setup")

    def route(path: Vector[String]): Option[Route] = path match
      case Vector()                             => Some(Explore)
      case Vector("explore")                    => Some(Explore)
      case Vector("setup")                      => Some(Setup)
      case Vector("library")                    => Some(Library(LibrarySection.Sources))
      case Vector("research")                   => Some(Research(ResearchSection.Overview))
      case Vector("settings")                   => Some(Settings(SettingsSection.General))
      case Vector("library", slug)              => LibrarySection.values.find(_.slug == slug).map(Library(_))
      case Vector("research", "goals", slug)    => decoded[Goal.Slug](slug).map(GoalPage(_))
      case Vector("research", "activity")       => Some(Activity(ActivityTab.Everything))
      case Vector("research", "activity", slug) => ActivityTab.named(slug).map(Activity(_))
      case Vector("place", id)                  => decoded[Place.Id](id).map(PlacePage(_))
      case Vector("event", id)                  => decoded[Event.Id](id).map(EventPage(_))
      case Vector("job", id)                    => decoded[JobInfo.Id](id).map(JobPage(_))
      case Vector("run", id)                    => decoded[RunInfo.Id](id).map(RunPage(_))
      case Vector("manager", id)                => decoded[ManagerInfo.Id](id).map(ManagerPage(_))
      case Vector("research", slug)             => ResearchSection.values.find(_.slug == slug).map(Research(_))
      case Vector("settings", slug)             => SettingsSection.values.find(_.slug == slug).map(Settings(_))
      case _                                    => None

    private def decoded[T](segment: String)(using dom: DomValue[T]): Option[T] =
      try Option.when(segment.nonEmpty)(decodeURIComponent(segment)).flatMap(value => dom.read(value).toOption)
      catch case _: JavaScriptException => None

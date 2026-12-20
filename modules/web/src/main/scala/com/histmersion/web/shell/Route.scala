package com.histmersion
package web.shell

import api.automation.goals.Goal
import kernel.boundary.dom.DomValue
import web.kernel.route.Addressed

import scala.scalajs.js.URIUtils.{decodeURIComponent, encodeURIComponent}
import scala.util.Try

enum Route derives CanEqual:
  case Explore
  case Library(section: LibrarySection)
  case Research(section: ResearchSection)
  case GoalPage(slug: Goal.Slug)
  case Worklog
  case Settings(section: SettingsSection)
  case Setup

  def tab: Option[Route.Tab] = this match
    case Explore               => Some(Route.Tab.Explore)
    case Library(_)            => Some(Route.Tab.Library)
    case Research(_)           => Some(Route.Tab.Research)
    case GoalPage(_) | Worklog => Some(Route.Tab.Research)
    case Settings(_)           => Some(Route.Tab.Settings)
    case Setup                 => None

  def label: String = this match
    case Explore           => "Explore"
    case Library(section)  => section.label
    case Research(section) => section.label
    case GoalPage(_)       => "Goal"
    case Worklog           => "Worklog"
    case Settings(section) => section.label
    case Setup             => "Setup"

object Route:
  enum Tab(val label: String, val entry: Route) derives CanEqual:
    case Explore extends Tab("Explore", Route.Explore)
    case Library extends Tab("Library", Route.Library(LibrarySection.Sources))
    case Research extends Tab("Research", Route.Research(ResearchSection.Overview))
    case Settings extends Tab("Settings", Route.Settings(SettingsSection.General))

    def sections: Vector[Route] = this match
      case Tab.Explore  => Vector.empty
      case Tab.Library  => LibrarySection.values.toVector.map(Route.Library(_))
      case Tab.Research => ResearchSection.values.toVector.map(Route.Research(_))
      case Tab.Settings => SettingsSection.values.toVector.map(Route.Settings(_))

  given addressed: Addressed[Route]:
    def home: Route = Route.Explore

    def path(route: Route): Vector[String] = route match
      case Explore           => Vector("explore")
      case Library(section)  => Vector("library", section.slug)
      case Research(section) => Vector("research", section.slug)
      case GoalPage(slug)    => Vector("research", "goals", encodeURIComponent(summon[DomValue[Goal.Slug]].write(slug)))
      case Worklog           => Vector("research", "activity", "worklog")
      case Settings(section) => Vector("settings", section.slug)
      case Setup             => Vector("setup")

    def route(path: Vector[String]): Option[Route] = path match
      case Vector()                          => Some(Explore)
      case Vector("explore")                 => Some(Explore)
      case Vector("setup")                   => Some(Setup)
      case Vector("library")                 => Some(Library(LibrarySection.Sources))
      case Vector("research")                => Some(Research(ResearchSection.Overview))
      case Vector("settings")                => Some(Settings(SettingsSection.General))
      case Vector("library", slug)           => LibrarySection.values.find(_.slug == slug).map(Library(_))
      case Vector("research", slug)          => ResearchSection.values.find(_.slug == slug).map(Research(_))
      case Vector("research", "goals", slug) =>
        Try(decodeURIComponent(slug)).toOption
          .filter(_.nonEmpty)
          .flatMap(summon[DomValue[Goal.Slug]].read(_).toOption)
          .map(GoalPage(_))
      case Vector("research", "activity", "worklog") => Some(Worklog)
      case Vector("settings", slug)                  => SettingsSection.values.find(_.slug == slug).map(Settings(_))
      case _                                         => None

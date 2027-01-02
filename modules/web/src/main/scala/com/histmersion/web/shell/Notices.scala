package com.histmersion
package web.shell

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.personal.{PersonalOperations, Seen}
import kernel.boundary.dom.DomValue
import web.activity.Activity.Tab as ActivityTab
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}
import web.windows.WindowKey

import com.raquo.laminar.api.L.*
import hearth.kindlings.optics.syntax.*

import scala.math.Ordering.Implicits.infixOrderingOps

final class Notices(transport: Fetcher, watched: Signal[Notices.Watched]):
  private val boards: Var[Map[Seen.Board, Seen.Counter]] = Var(Map.empty)

  def tracking(held: Entitlements, ticks: EventStream[Unit]): Node =
    held.allowed[Permission.PersonalRead].fold(emptyNode) { allowed =>
      given Allowed[Permission.PersonalRead] = allowed
      val counters = Request.of(PersonalOperations, PersonalOperations.Counters, transport)
      span(
        Classes.of(Class.SrOnly),
        counters.state.map(_.shown).changes.collect { case Some(found) => found } --> (found =>
          boards.set(Notices.indexed(found))
        ),
        held.allowed[Permission.PersonalWrite].fold(emptyMod)(marking),
        ticks --> (_ => counters.run(())),
        onMountCallback(_ => counters.run(()))
      )
    }

  def anyFresh: Signal[Boolean] = boards.signal.map(_.values.exists(Notices.fresh)).distinct

  def badge(route: Route): Modifier[HtmlElement] =
    Notices.shownOn(route).fold(emptyMod) { board =>
      val counter = boards.signal.map(_.get(board)).distinct
      Seq(
        Classes.when(counter.map(_.exists(Notices.fresh)), Class.HasNews),
        child.maybe <-- counter
          .map(_.flatMap(_.count).flatMap(Notices.badge))
          .distinct
          .map(_.map { text =>
            if board == Notices.approvals then
              span(Classes.of(Class.SideCount, Class.SideCountAttn), aria.hidden := true, text)
            else span(Classes.of(Class.SideCount), aria.hidden := true, text)
          }),
        child.maybe <-- counter
          .map(Notices.spoken)
          .distinct
          .map(said => Option.when(said.nonEmpty)(span(Classes.of(Class.SrOnly), s", $said")))
      )
    }

  private def marking(allowed: Allowed[Permission.PersonalWrite]): Modifier[HtmlElement] =
    given Allowed[Permission.PersonalWrite] = allowed
    val mark = Request.of(PersonalOperations, PersonalOperations.MarkSeen, transport)
    Seq(
      watched.combineWith(boards.signal).map(Notices.toMark.tupled).changes --> (due =>
        due.foreach { (board, at) =>
          boards.update(held => held.get(board).fold(held)(counter => held.updated(board, Notices.seenAt(counter, at))))
          mark.run((board, Seen.Mark(Some(at))))
        }
      ),
      mark.state.map(_.shown).changes.collect { case Some(found) => found } --> (found =>
        boards.set(Notices.indexed(found))
      )
    )

object Notices:
  final case class Watched(open: Vector[WindowKey], route: Route) derives CanEqual

  def goals: Seen.Board = Seen.Board("goals")
  def tasks: Seen.Board = Seen.Board("tasks")
  def approvals: Seen.Board = Seen.Board("approvals")
  def acquire: Seen.Board = Seen.Board("acquire")
  def log: Seen.Board = Seen.Board("log")

  def most: Seen.Count = Seen.Count(99)

  def boardOf(key: WindowKey): Option[Seen.Board] = key match
    case WindowKey.Goals     => Some(goals)
    case WindowKey.Tasks     => Some(tasks)
    case WindowKey.Approvals => Some(approvals)
    case WindowKey.Acquire   => Some(acquire)
    case WindowKey.Log       => Some(log)
    case WindowKey.Source(_) | WindowKey.Article(_) | WindowKey.Graph(_) | WindowKey.EditSource(_) | WindowKey.Jobs |
        WindowKey.Upload | WindowKey.UploadFor(_) | WindowKey.ApiKey | WindowKey.About | WindowKey.Runs |
        WindowKey.Models | WindowKey.GoalBoard | WindowKey.GoalPage(_) | WindowKey.Merge | WindowKey.Managers |
        WindowKey.Run(_) | WindowKey.Manager(_) =>
      None

  def boardOf(route: Route): Option[Seen.Board] = route match
    case Route.Research(ResearchSection.Goals)     => Some(goals)
    case Route.Research(ResearchSection.Decisions) => Some(approvals)
    case Route.Research(ResearchSection.Backlog)   => Some(tasks)
    case Route.Research(ResearchSection.Acquire)   => Some(acquire)
    case Route.Activity(ActivityTab.Worklog)       => Some(log)
    case Route.Research(
          ResearchSection.Overview | ResearchSection.State | ResearchSection.Activity | ResearchSection.Models
        ) | Route.Activity(_) | Route.Explore | Route.Library(_) | Route.Settings(_) | Route.Setup | Route.GoalPage(_) |
        Route.PlacePage(_) | Route.EventPage(_) | Route.JobPage(_) | Route.RunPage(_) | Route.ManagerPage(_) =>
      None

  def shownOn(link: Route): Option[Seen.Board] = link match
    case Route.Activity(ActivityTab.Everything) => Some(log)
    case Route.Research(
          ResearchSection.Goals | ResearchSection.Decisions | ResearchSection.Backlog | ResearchSection.Acquire
        ) =>
      boardOf(link)
    case Route.Research(
          ResearchSection.Overview | ResearchSection.State | ResearchSection.Activity | ResearchSection.Models
        ) | Route.Activity(_) | Route.Explore | Route.Library(_) | Route.Settings(_) | Route.Setup | Route.GoalPage(_) |
        Route.PlacePage(_) | Route.EventPage(_) | Route.JobPage(_) | Route.RunPage(_) | Route.ManagerPage(_) =>
      None

  def indexed(counters: Seen.Counters): Map[Seen.Board, Seen.Counter] =
    counters.boards.map(counter => counter.key -> counter).toMap

  def fresh(counter: Seen.Counter): Boolean = counter.fresh == Seen.Fresh(literal = true)

  def toMark(watched: Watched, counters: Map[Seen.Board, Seen.Counter]): Vector[(Seen.Board, Seen.At)] =
    (watched.open.flatMap(boardOf) ++ boardOf(watched.route).toVector).distinct.flatMap(board =>
      counters.get(board).filter(fresh).flatMap(_.latest).map(board -> _)
    )

  def seenAt(counter: Seen.Counter, at: Seen.At): Seen.Counter =
    val seen = counter.seen.filter(_ > at).getOrElse(at)
    counter
      .modify(_.seen)
      .setTo(Some(seen))
      .modify(_.fresh)
      .setTo(
        if counter.latest.exists(_ > seen) then Seen.Fresh(literal = true) else Seen.Fresh(literal = false)
      )

  def badge(count: Seen.Count): Option[String] =
    if count <= Seen.Count(0) then None
    else if count > most then Some(s"${written(most)}+")
    else Some(written(count))

  def spoken(counter: Option[Seen.Counter]): String =
    val open = counter.flatMap(_.count).flatMap(badge).map(shown => s"$shown open")
    val news = Option.when(counter.exists(fresh))("something new")
    (open.toList ++ news).mkString(", ")

  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

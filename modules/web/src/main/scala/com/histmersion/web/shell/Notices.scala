package com.histmersion
package web.shell

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.personal.{PersonalOperations, Seen}
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.explore.Delay
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*

final class Notices(transport: Fetcher):
  private val boards: Var[Map[Seen.Board, Seen.Counter]] = Var(Map.empty)

  def counter(board: Seen.Board): Signal[Option[Seen.Counter]] = boards.signal.map(_.get(board)).distinct

  def element(held: Entitlements, settings: UiConfig, current: Signal[Route]): HtmlElement =
    held.allowed[Permission.PersonalRead].fold(span()) { readable =>
      given Allowed[Permission.PersonalRead] = readable
      val counters = Request.of(PersonalOperations, PersonalOperations.Counters, transport)
      span(
        counters.state --> Notices.kept(boards),
        held.allowed[Permission.PersonalWrite].fold(emptyMod) { writable =>
          given Allowed[Permission.PersonalWrite] = writable
          val mark = Request.of(PersonalOperations, PersonalOperations.MarkSeen, transport)
          Seq(
            mark.state --> Notices.kept(boards),
            current.combineWith(boards.signal).map(Notices.toMark).distinct --> (_.foreach(mark.run))
          )
        },
        Delay.ticking(Delay.polling(settings.countersPollSeconds)) --> (_ => counters.run(())),
        onMountCallback(_ => counters.run(()))
      )
    }

  def news(board: Seen.Board): Modifier[HtmlElement] =
    Seq(
      Classes.when(counter(board).map(_.exists(Notices.fresh)), Class.HasNews),
      child <-- counter(board).map(_.flatMap(found => Notices.badge(found.count))).map {
        case None        => emptyNode
        case Some(count) => span(Classes.of(Class.SideCount), aria.hidden := true, count)
      },
      child <-- counter(board)
        .map(Notices.spoken)
        .map(said => if said.isEmpty then emptyNode else span(Classes.of(Class.SrOnly), s", $said"))
    )

object Notices:
  def board(route: Route): Option[Seen.Board] = route match
    case Route.Research(ResearchSection.Backlog) => Some(Seen.Board("tasks"))
    case Route.Research(ResearchSection.Acquire) => Some(Seen.Board("acquire"))
    case Route.Explore | Route.Library(_) | Route.Research(_) | Route.GoalPage(_) | Route.Activity(_) |
        Route.PlacePage(_) | Route.EventPage(_) | Route.JobPage(_) | Route.RunPage(_) | Route.ManagerPage(_) |
        Route.Settings(_) | Route.Setup =>
      None

  def fresh(counter: Seen.Counter): Boolean = counter.fresh == Seen.Fresh(literal = true)

  def badge(count: Option[Seen.Count]): Option[String] =
    count.map(written(_)).flatMap(_.toIntOption).filter(_ > 0).map(n => if n > 99 then "99+" else n.toString)

  def spoken(counter: Option[Seen.Counter]): String =
    (counter.flatMap(found => badge(found.count)).map(n => s"$n open").toVector ++
      Option.when(counter.exists(fresh))("something new").toVector).mkString(", ")

  def toMark(shown: Route, boards: Map[Seen.Board, Seen.Counter]): Option[(Seen.Board, Seen.Mark)] =
    board(shown)
      .flatMap(key => boards.get(key))
      .filter(fresh)
      .flatMap(found => found.latest.map(at => (found.key, Seen.Mark(Some(at)))))

  def kept(boards: Var[Map[Seen.Board, Seen.Counter]]): Loaded[Seen.Counters] => Unit = {
    case Loaded.Ready(found) => boards.set(found.boards.map(counter => counter.key -> counter).toMap)
    case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
  }

  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

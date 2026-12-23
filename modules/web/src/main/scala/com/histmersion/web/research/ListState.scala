package com.histmersion
package web.research

import api.automation.goals.Goal
import api.automation.worklists.QueueItem
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.kernel.route.Hashed

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final case class ListState(
    done: Set[ListState.Kind],
    goal: Option[Goal.Slug],
    target: Option[QueueItem.Id],
    query: Option[ListState.Query]
) derives CanEqual:
  def including(kind: ListState.Kind, show: Boolean): ListState =
    this.modify(_.done).setTo(if show then done + kind else done - kind)

  def pointing(item: QueueItem.Id): ListState = this.modify(_.target).setTo(Some(item)).modify(_.query).setTo(None)

  def searching(query: Option[ListState.Query]): ListState =
    this.modify(_.query).setTo(query).modify(_.target).setTo(None)

  def serving(goal: Option[Goal.Slug]): ListState = this.modify(_.goal).setTo(goal).modify(_.target).setTo(None)

  def linked(goal: Option[Goal.Slug], item: Option[QueueItem.Id]): ListState =
    this.modify(_.goal).setTo(goal).modify(_.target).setTo(item).modify(_.query).setTo(None)

object ListState:
  enum Kind(val wire: String, val label: String) derives CanEqual:
    case Tasks extends Kind("tasks", "Backlog")
    case Acquire extends Kind("acquire", "To acquire")
    case Log extends Kind("log", "Worklog")

  object Kind:
    def read(wire: String): Option[Kind] = values.find(_.wire == wire)

  type Query = Query.T
  object Query extends Newtype[String, Pure]:
    def read(text: String): Option[Query] = Option.when(text.trim.nonEmpty)(carry(text.trim))

  def none: ListState = ListState(Set.empty, None, None, None)

  private def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  private def read[A](text: String)(using dom: DomValue[A]): Option[A] =
    Option.when(text.nonEmpty)(text).flatMap(dom.read(_).toOption)

  given hashed: Hashed[ListState]:
    def entries(state: ListState): Vector[Hashed.Entry] =
      Kind.values.toVector
        .filter(state.done.contains)
        .map(kind => Hashed.Entry(key = s"${kind.wire}Done", text = "1")) ++
        state.goal.map(goal => Hashed.Entry(key = "listGoal", text = written(goal))) ++
        state.target.map(item => Hashed.Entry(key = "listItem", text = written(item))) ++
        state.query.map(query => Hashed.Entry(key = "listQ", text = written(query)))

    def state(entries: Vector[Hashed.Entry]): ListState =
      ListState(
        done = Kind.values.filter(kind => entries.contains(Hashed.Entry(key = s"${kind.wire}Done", text = "1"))).toSet,
        goal = entries.filter(_.key == "listGoal").flatMap(entry => read[Goal.Slug](entry.text)).lastOption,
        target = entries.filter(_.key == "listItem").flatMap(entry => read[QueueItem.Id](entry.text)).lastOption,
        query = entries.filter(_.key == "listQ").flatMap(entry => Query.read(entry.text)).lastOption
      )

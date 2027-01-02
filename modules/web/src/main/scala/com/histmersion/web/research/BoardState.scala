package com.histmersion
package web.research

import api.automation.goals.Goal
import kernel.boundary.dom.DomValue
import web.kernel.route.Hashed

import hearth.kindlings.optics.syntax.*

final case class BoardState(folded: Vector[BoardState.Lane], opened: Vector[Goal.Slug]) derives CanEqual:
  def folding(lane: BoardState.Lane): BoardState =
    this.modify(_.folded).using(shown => if shown.contains(lane) then shown.filterNot(_ == lane) else shown :+ lane)

  def opening(card: Goal.Slug): BoardState =
    this.modify(_.opened).using(shown => if shown.contains(card) then shown.filterNot(_ == card) else shown :+ card)

  def isFolded(lane: BoardState.Lane): Boolean = folded.contains(lane)

  def isOpened(card: Goal.Slug): Boolean = opened.contains(card)

object BoardState:
  enum Lane derives CanEqual:
    case Of(root: Goal.Slug)
    case Others

  object Lane:
    def of(lane: Goal.Board.Lane): Lane = lane.root.fold(Others)(Of(_))

  def none: BoardState = BoardState(Vector.empty, Vector.empty)

  private def others: String = "*"

  given hashed: Hashed[BoardState]:
    private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

    private def read(text: String): Option[Goal.Slug] =
      Option.when(text.nonEmpty)(text).flatMap(found => summon[DomValue[Goal.Slug]].read(found).toOption)

    def entries(state: BoardState): Vector[Hashed.Entry] =
      state.folded.map {
        case Lane.Of(root) => Hashed.Entry(key = "boardFold", text = written(root))
        case Lane.Others   => Hashed.Entry(key = "boardFold", text = others)
      } ++ state.opened.map(card => Hashed.Entry(key = "boardOpen", text = written(card)))

    def state(entries: Vector[Hashed.Entry]): BoardState =
      BoardState(
        folded = entries
          .filter(_.key == "boardFold")
          .flatMap(entry => if entry.text == others then Some(Lane.Others) else read(entry.text).map(Lane.Of(_)))
          .distinct,
        opened = entries.filter(_.key == "boardOpen").flatMap(entry => read(entry.text)).distinct
      )

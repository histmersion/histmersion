package com.histmersion
package web.research

import api.automation.goals.Goal
import api.personal.{ReadMark, Target}
import api.samples.automation.AutomationSamples
import kernel.boundary.dom.DomValue
import web.kernel.route.Hashed
import web.windows.UiState

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class BoardViewSuite extends FunSuite:
  private def made[T](text: String)(using dom: DomValue[T]): T =
    dom.read(text).fold(refusal => throw IllegalArgumentException(refusal.toString), identity)

  private val board = AutomationSamples.board
  private val lane = board.lanes(0)
  private def card(slug: String): Goal.Board.Card =
    lane.cards.find(_.goal.slug == made[Goal.Slug](slug)).get

  private def slugs(cards: Vector[Goal.Board.Card]): Vector[String] =
    cards.map(card => BoardView.written(card.goal.slug))

  test("a lane shows its sub-goals to the depth the board gives, and a folded lane only its root"):
    assertEquals(
      slugs(BoardView.visible(lane, board.depthShown, BoardState.none)),
      Vector("bronze-age", "bronze-age-trade", "tin-routes")
    )
    assertEquals(
      slugs(BoardView.visible(lane, Goal.Board.Depth(1), BoardState.none)),
      Vector("bronze-age", "bronze-age-trade")
    )
    assertEquals(
      slugs(
        BoardView
          .visible(lane, board.depthShown, BoardState.none.folding(BoardState.Lane.Of(made[Goal.Slug]("bronze-age"))))
      ),
      Vector("bronze-age")
    )

  test("a card at the shown depth counts its folded sub-goals, and opening it shows them"):
    val shallow = Goal.Board.Depth(1)
    assertEquals(BoardView.hidden(lane, card("bronze-age-trade"), shallow), 1)
    assertEquals(BoardView.hidden(lane, card("bronze-age"), shallow), 0)
    val opened = BoardState.none.opening(made[Goal.Slug]("bronze-age-trade"))
    assertEquals(
      slugs(BoardView.visible(lane, shallow, opened)),
      Vector("bronze-age", "bronze-age-trade", "tin-routes")
    )

  test("the fold and the opened cards survive the hash, the shared lane included"):
    val state = BoardState.none
      .folding(BoardState.Lane.Others)
      .folding(BoardState.Lane.Of(made[Goal.Slug]("bronze-age")))
      .opening(made[Goal.Slug]("tin-routes"))
    val shown = UiState.none.boarding(_ => state)
    val hashed = summon[Hashed[UiState]]
    assertEquals(hashed.state(Hashed.entries("#" + Hashed.fragment(hashed.entries(shown)))).board, state)
    assertEquals(state.folding(BoardState.Lane.Others).isFolded(BoardState.Lane.Others), false)

  test("new articles are those linked since the person last opened the goal, over its sub-goals"):
    val article = AutomationSamples.boardArticle
    assertEquals(BoardView.fresh(lane, card("bronze-age"), Map.empty), Vector(article))
    assertEquals(BoardView.fresh(lane, card("tin-routes"), Map.empty), Vector.empty)
    val after = Map(made[Goal.Slug]("bronze-age-trade") -> made[ReadMark.At]("2026-12-19T10:00:00Z"))
    assertEquals(BoardView.fresh(lane, card("bronze-age"), after), Vector.empty)
    val before = Map(made[Goal.Slug]("bronze-age-trade") -> made[ReadMark.At]("2026-12-18T10:00:00Z"))
    assertEquals(BoardView.fresh(lane, card("bronze-age"), before), Vector(article))

  test("only a goal's opened marks are read"):
    val mark = ReadMark(
      kind = Target.Kind.Goal,
      id = Target.Key("bronze-age"),
      title = Target.Title("The Bronze Age"),
      read = ReadMark.Read(literal = false),
      readAt = None,
      openedAt = Some(made[ReadMark.At]("2026-12-19T10:00:00Z"))
    )
    assertEquals(
      BoardView.opened(Vector(mark, mark.modify(_.kind).setTo(Target.Kind.Article))),
      Map(made[Goal.Slug]("bronze-age") -> made[ReadMark.At]("2026-12-19T10:00:00Z"))
    )

  test("moving to done with open sub-goals, or out of done, asks first; other moves do not"):
    val done = Goal.Status("done")
    assert(
      BoardView.question(BoardView.Move(card("bronze-age"), done, lane)).exists(_.contains("2 of its sub-goals are"))
    )
    assertEquals(BoardView.question(BoardView.Move(card("tin-routes"), done, lane)), None)
    assertEquals(BoardView.question(BoardView.Move(card("tin-routes"), Goal.Status("reviewed"), lane)), None)
    val finished = lane.cards.map(found => found.modify(_.goal.status).setTo(done))
    val closed = lane.modify(_.cards).setTo(finished)
    assert(
      BoardView
        .question(BoardView.Move(closed.cards(0), Goal.Status("seeding"), closed))
        .exists(_.contains("out of done"))
    )
    assertEquals(BoardView.question(BoardView.Move(closed.cards(0), done, closed)), None)

  test("a move patches only the status"):
    val patch = BoardView.patch(Goal.Status("compiled"))
    assertEquals(patch.status, Some(Goal.Status("compiled")))
    assertEquals((patch.title, patch.parentSlug, patch.notes), (None, None, None))

  test("a card's words: progress with its sub-goals, the spread, the marks and the runs"):
    assertEquals(BoardView.progressLine(card("bronze-age")), "1 of 2 articles reviewed · with sub-goals 3/6")
    assertEquals(BoardView.progressLine(card("tin-routes")), "2 of 3 articles reviewed")
    assertEquals(BoardView.progressLine(board.lanes(1).cards(0)), "no linked articles yet")
    assertEquals(BoardView.written(BoardView.Percent.of(card("bronze-age").rollup)), "50")
    assertEquals(BoardView.spreadLine(card("bronze-age")), Some("Sub-goals: 1 planned · 1 compiled"))
    assertEquals(BoardView.spreadLine(card("tin-routes")), None)
    assertEquals(BoardView.marksLine(card("bronze-age")), Some("pinned · active now · 3 sources"))
    assertEquals(BoardView.workingTitle(card("bronze-age")), "1 agent run working on this goal now")
    assertEquals(BoardView.laneTitle(lane), "The Bronze Age")
    assertEquals(BoardView.laneTitle(board.lanes(1)), "Other goals")
    assertEquals(BoardView.laneLine(lane), "2 sub-goals")

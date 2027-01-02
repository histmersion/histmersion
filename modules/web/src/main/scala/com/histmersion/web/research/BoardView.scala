package com.histmersion
package web.research

import api.automation.agents.RunInfo
import api.automation.goals.{Goal, GoalOperations}
import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.personal.{PersonalOperations, ReadMark, Target}
import api.research.articles.Slug
import kernel.Newtype
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.automation.RunSelection
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.HashState
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.{button as buttonTag, *}
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Instant

import scala.annotation.tailrec

final class BoardView(hash: HashState[UiState], open: WindowKey -> Unit, transport: Fetcher):
  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(Research.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(GoalOperations, GoalOperations.Board, transport)
      val seen = Var(Map.empty[Goal.Slug, ReadMark.At])
      val pending = Var(Option.empty[BoardView.Move])
      val moving = new EventBus[BoardView.Move]
      def load(): Unit = request.run(())
      val writer = held.allowed[Permission.ResearchWrite].map { write =>
        given Allowed[Permission.ResearchWrite] = write
        Request.of(GoalOperations, GoalOperations.PatchGoal, transport)
      }
      def ask(move: BoardView.Move): Unit =
        if BoardView.question(move).isDefined then pending.set(Some(move)) else moving.emit(move)
      val board = request.state.map(_.shown).distinct
      sectionTag(
        Classes.of(Class.ResearchPane, Class.GoalBoard),
        div(
          Classes.of(Class.ItemHead),
          h1(Classes.of(Class.PageTitle), "Goal board"),
          div(Classes.of(Class.Toolbar), Research.button("Refresh", () => load()))
        ),
        p(
          Classes.of(Class.Muted),
          child.text <-- board.map(_.fold("")(found => BoardView.legend(found)))
        ),
        Research.status(request, (_: Goal.Board) => ""),
        held.allowed[Permission.PersonalRead].fold(emptyNode)(reading => marks(seen, reading)),
        writer.fold(emptyNode)(patch =>
          div(
            moving.events --> (move => patch.run(move.card.goal.slug -> BoardView.patch(move.to))),
            Research.after(patch, (_: Goal) => load()),
            Research.status(patch, (goal: Goal) => s"Moved ${Research.written(goal.title)}.")
          )
        ),
        child <-- pending.signal.map(
          _.flatMap(move => BoardView.question(move).map(asked => confirming(move, asked, pending, moving)))
            .fold(emptyNode)(identity)
        ),
        div(
          Classes.of(Class.GoalBoardColumns),
          role := "row",
          Goal.Status.known
            .map(column => div(Classes.of(Class.GoalBoardColumn), role := "columnheader", Research.badge(column)))
        ),
        child <-- board.map {
          case Some(found) if found.lanes.isEmpty => p(Classes.of(Class.Muted), "No research goals yet.")
          case Some(_) | None                     => emptyNode
        },
        children <-- board
          .map(
            _.fold(Vector.empty[(BoardState.Lane, Goal.Board.Lane, Goal.Board)])(found =>
              found.lanes.map(lane => (BoardState.Lane.of(lane), lane, found))
            )
          )
          .split(_._1)((key, _, shown) =>
            lane(key, shown.map(_._2), shown.map(_._3), seen.signal, writer.isDefined, ask)
          ),
        onMountCallback(_ => load())
      )
    }

  private def marks(seen: Var[Map[Goal.Slug, ReadMark.At]], allowed: Allowed[Permission.PersonalRead]): HtmlElement =
    given Allowed[Permission.PersonalRead] = allowed
    val reading = Request.of(PersonalOperations, PersonalOperations.Reading, transport)
    div(
      Classes.of(Class.IsHidden),
      reading.state --> {
        case Loaded.Ready(found) => seen.set(BoardView.opened(found))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      onMountCallback(_ => reading.run((Some(Target.Kind.Goal), Some(ReadMark.Show.Opened), None)))
    )

  private def confirming(
      move: BoardView.Move,
      question: String,
      pending: Var[Option[BoardView.Move]],
      moving: EventBus[BoardView.Move]
  ): HtmlElement =
    div(
      Classes.of(Class.Confirm, Class.GoalBoardConfirm),
      role := "alertdialog",
      aria.label := question,
      span(question),
      buttonTag(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnPrimary),
        s"Move to ${Research.written(move.to)}",
        onClick --> { _ =>
          pending.set(None)
          moving.emit(move)
        }
      ),
      buttonTag(
        typ := "button",
        Classes.of(Class.Btn),
        "Keep it",
        onMountFocus,
        onClick --> (_ => pending.set(None))
      )
    )

  private def lane(
      key: BoardState.Lane,
      shown: Signal[Goal.Board.Lane],
      board: Signal[Goal.Board],
      seen: Signal[Map[Goal.Slug, ReadMark.At]],
      writable: Boolean,
      ask: BoardView.Move => Unit
  ): HtmlElement =
    val state = hash.current.map(_.board).distinct
    div(
      Classes.of(Class.GoalBoardLane),
      role := "rowgroup",
      child <-- shown.combineWith(state).map((lane, folds) => laneHead(key, lane, folds)),
      div(
        Classes.of(Class.GoalBoardColumns),
        role := "row",
        children <-- shown.combineWith(board, state, seen).map { (lane, found, folds, marks) =>
          val visible = BoardView.visible(lane, found.depthShown, folds)
          Goal.Status.known.map(column =>
            cell(column, lane, visible.filter(_.goal.status == column), found, folds, marks, writable, ask)
          )
        }
      )
    )

  private def laneHead(key: BoardState.Lane, lane: Goal.Board.Lane, folds: BoardState): HtmlElement =
    val folded = folds.isFolded(key)
    div(
      Classes.of(Class.GoalBoardLaneHead),
      buttonTag(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnGhost, Class.BtnSm),
        aria.expanded := !folded,
        if folded then "▸" else "▾",
        aria.label := (if folded then "Show the lane" else "Fold the lane"),
        onClick --> (_ => hash.update(_.boarding(_.folding(key))))
      ),
      strong(BoardView.laneTitle(lane)),
      span(Classes.of(Class.Muted), BoardView.laneLine(lane))
    )

  private def cell(
      column: Goal.Status,
      lane: Goal.Board.Lane,
      cards: Vector[Goal.Board.Card],
      board: Goal.Board,
      folds: BoardState,
      marks: Map[Goal.Slug, ReadMark.At],
      writable: Boolean,
      ask: BoardView.Move => Unit
  ): HtmlElement =
    div(
      Classes.of(Class.GoalBoardCell),
      role := "cell",
      aria.label := Research.written(column),
      dropping(column, lane, writable, ask),
      cards.map(card => cardElement(card, lane, board, folds, marks, writable, ask))
    )

  private def dropping(
      column: Goal.Status,
      lane: Goal.Board.Lane,
      writable: Boolean,
      ask: BoardView.Move => Unit
  ): Modifier[HtmlElement] =
    if !writable then emptyMod
    else
      Seq(
        onDragOver --> (_.preventDefault()),
        onDrop --> { event =>
          event.preventDefault()
          Option(event.dataTransfer)
            .map(_.getData("text/plain"))
            .flatMap(text => summon[DomValue[Goal.Slug]].read(text).toOption)
            .flatMap(slug => lane.cards.find(_.goal.slug == slug))
            .filter(_.goal.status != column)
            .foreach(card => ask(BoardView.Move(card, column, lane)))
        }
      )

  private def dragging(slug: Goal.Slug, writable: Boolean): Modifier[HtmlElement] =
    if !writable then emptyMod
    else
      Seq(
        draggable := true,
        onDragStart --> (event => Option(event.dataTransfer).foreach(_.setData("text/plain", Research.written(slug))))
      )

  private def cardElement(
      card: Goal.Board.Card,
      lane: Goal.Board.Lane,
      board: Goal.Board,
      folds: BoardState,
      marks: Map[Goal.Slug, ReadMark.At],
      writable: Boolean,
      ask: BoardView.Move => Unit
  ): HtmlElement =
    val slug = card.goal.slug
    val fresh = BoardView.fresh(lane, card, marks)
    val hidden = BoardView.hidden(lane, card, board.depthShown)
    val listing = Var(false)
    div(
      Classes.of(Class.GoalCard),
      role := "article",
      aria.label := Research.written(card.goal.title),
      onMountCallback(ctx => ctx.thisNode.ref.writeProperty(s"--${Token.GoalDepth.name}", card.depth)),
      dragging(slug, writable),
      div(
        Classes.of(Class.GoalCardHead),
        a(
          Classes.of(Class.GoalCardTitle),
          href := "#",
          Research.written(card.goal.title),
          onClick --> { event =>
            event.preventDefault()
            open(WindowKey.GoalPage(slug))
          }
        ),
        icons(card, fresh, listing)
      ),
      progress(card),
      BoardView.spreadLine(card).fold(emptyNode)(line => div(Classes.of(Class.Muted, Class.GoalCardSpread), line)),
      BoardView.marksLine(card).fold(emptyNode)(line => div(Classes.of(Class.Muted, Class.GoalCardMarks), line)),
      child <-- listing.signal.map(on => if on then articles(fresh) else emptyNode),
      if hidden > 0 then
        buttonTag(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnGhost, Class.BtnSm),
          aria.expanded := folds.isOpened(slug),
          if folds.isOpened(slug) then "Fold its sub-goals"
          else s"+$hidden deeper sub-goal${if hidden == 1 then "" else "s"}",
          onClick --> (_ => hash.update(_.boarding(_.opening(slug))))
        )
      else emptyNode,
      if writable then mover(card, lane, ask) else emptyNode
    )

  private def icons(card: Goal.Board.Card, fresh: Vector[Goal.Board.Article], listing: Var[Boolean]): HtmlElement =
    val working = BoardView.Number.of(card.working.within)
    span(
      Classes.of(Class.GoalCardIcons),
      if working > 0 then
        buttonTag(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnBare),
          title := BoardView.workingTitle(card),
          aria.label := BoardView.workingTitle(card),
          span(Classes.of(Class.GoalCardIcon, Class.IsWorking), s"⚙ $working"),
          onClick --> { _ =>
            hash.update(
              _.selectingRuns(
                RunSelection.none
                  .withStatus(Some(RunInfo.Status("running")))
                  .withGoal(Some(RunInfo.Goal.lift.rewrapped(card.goal.slug)))
              )
            )
            open(WindowKey.Runs)
          }
        )
      else emptyNode,
      if fresh.nonEmpty then
        buttonTag(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnBare),
          title := BoardView.freshTitle(fresh),
          aria.label := BoardView.freshTitle(fresh),
          aria.expanded <-- listing.signal,
          span(Classes.of(Class.GoalCardIcon, Class.IsNew), s"✦ ${fresh.size}"),
          onClick --> (_ => listing.update(!_))
        )
      else emptyNode
    )

  private def articles(fresh: Vector[Goal.Board.Article]): HtmlElement =
    ul(
      Classes.of(Class.GoalCardArticles),
      fresh.map(article =>
        li(
          a(
            href := "#",
            article.title.fold(Research.written(article.slug))(Research.written(_)),
            onClick --> { event =>
              event.preventDefault()
              open(WindowKey.Article(Slug.lift.rewrapped(article.slug)))
            }
          )
        )
      )
    )

  private def progress(card: Goal.Board.Card): HtmlElement =
    div(
      Classes.of(Class.GoalCardProgress),
      div(
        Classes.of(Class.Meter),
        role := "progressbar",
        aria.label := BoardView.progressLabel(card),
        onMountCallback(ctx =>
          ctx.thisNode.ref.writeProperty(s"--${Token.MeterFill.name}", BoardView.Percent.of(card.rollup))
        ),
        i()
      ),
      span(Classes.of(Class.Muted), BoardView.progressLine(card))
    )

  private def mover(card: Goal.Board.Card, lane: Goal.Board.Lane, ask: BoardView.Move => Unit): HtmlElement =
    select(
      Classes.of(Class.Field, Class.GoalCardMove),
      aria.label := s"Move ${Research.written(card.goal.title)} to another status",
      option(value := "", "Move to…", selected := true),
      Goal.Status.known
        .filter(_ != card.goal.status)
        .map(status => option(value := Research.written(status), Research.written(status))),
      onChange.mapToValue --> { text =>
        summon[DomValue[Goal.Status]]
          .read(text)
          .toOption
          .filter(Goal.Status.known.contains)
          .foreach(status => ask(BoardView.Move(card, status, lane)))
      }
    )

object BoardView:
  final case class Move(card: Goal.Board.Card, to: Goal.Status, lane: Goal.Board.Lane)

  object Number extends Newtype[Int, Pure]:
    def of[T, C](value: T)(using source: Newtype.Lift[T, Int, C]): Int = unwrap(lift.carried(value))

  type Percent = Percent.T
  object Percent extends Newtype[Int, Pure]:
    def of(progress: Goal.Board.Progress): Percent =
      val total = Number.of(progress.total)
      carry(if total <= 0 then 0 else (Number.of(progress.done) * 100 / total).max(0).min(100))

  private object Moment extends Newtype[Instant, Pure]:
    def after[A, B, C, D](one: A, other: B)(using
        first: Newtype.Lift[A, Instant, C],
        second: Newtype.Lift[B, Instant, D]
    ): Boolean = unwrap(lift.carried(one)).isAfter(unwrap(lift.carried(other)))

  private object Truth extends Newtype[Boolean, Pure]:
    def of[T, C](value: T)(using source: Newtype.Lift[T, Boolean, C]): Boolean = unwrap(lift.carried(value))

  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def done: Goal.Status = Goal.Status("done")

  def patch(to: Goal.Status): Goal.Patch =
    Goal.Patch(
      title = None,
      status = Some(to),
      notes = None,
      tags = None,
      regions = None,
      periodStart = None,
      periodEnd = None,
      parentSlug = None,
      budgetUsd = None
    )

  def descendants(lane: Goal.Board.Lane, card: Goal.Board.Card): Vector[Goal.Board.Card] =
    val at = lane.cards.indexWhere(_.goal.slug == card.goal.slug)
    if at < 0 then Vector.empty
    else lane.cards.drop(at + 1).takeWhile(next => Number.of(next.depth) > Number.of(card.depth))

  def visible(lane: Goal.Board.Lane, depthShown: Goal.Board.Depth, folds: BoardState): Vector[Goal.Board.Card] =
    if folds.isFolded(BoardState.Lane.of(lane)) then lane.cards.filter(card => lane.root.contains(card.goal.slug))
    else
      val limit = Number.of(depthShown)
      @tailrec
      def loop(
          rest: List[Goal.Board.Card],
          closedAt: Option[Int],
          shown: Vector[Goal.Board.Card]
      ): Vector[Goal.Board.Card] =
        rest match
          case Nil          => shown
          case card :: more =>
            val depth = Number.of(card.depth)
            if closedAt.exists(depth > _) then loop(more, closedAt, shown)
            else
              val closing = Option.when(depth >= limit && !folds.isOpened(card.goal.slug))(depth)
              loop(more, closing, shown :+ card)
      loop(lane.cards.toList, None, Vector.empty)

  def hidden(lane: Goal.Board.Lane, card: Goal.Board.Card, depthShown: Goal.Board.Depth): Int =
    if Number.of(card.depth) == Number.of(depthShown) then descendants(lane, card).size else 0

  def opened(marks: Vector[ReadMark]): Map[Goal.Slug, ReadMark.At] =
    marks
      .filter(_.kind == Target.Kind.Goal)
      .flatMap(mark => mark.openedAt.map(at => Goal.Slug.lift.rewrapped(mark.id) -> at))
      .toMap

  def fresh(
      lane: Goal.Board.Lane,
      card: Goal.Board.Card,
      marks: Map[Goal.Slug, ReadMark.At]
  ): Vector[Goal.Board.Article] =
    (card +: descendants(lane, card))
      .flatMap(found =>
        found.recent.own
          .filter(article => marks.get(found.goal.slug).forall(seen => Moment.after(article.linkedAt, seen)))
      )
      .distinctBy(_.slug)

  def question(move: Move): Option[String] =
    val open = descendants(move.lane, move.card).count(_.goal.status != done)
    if move.to == done && open > 0 then
      Some(
        s"Move ${written(move.card.goal.title)} to done? $open of its sub-goals ${if open == 1 then "is" else "are"} " +
          "not done yet."
      )
    else if move.card.goal.status == done && move.to != done then
      Some(s"Take ${written(move.card.goal.title)} out of done? The agents may start working on it again.")
    else None

  def legend(board: Goal.Board): String =
    s"Progress counts a goal's articles that passed review, with its sub-goals. ⚙ marks agent runs working " +
      s"now; ✦ marks articles linked since you last opened the goal, at most since ${written(board.since).take(10)}."

  def laneTitle(lane: Goal.Board.Lane): String =
    lane.root
      .flatMap(root => lane.cards.find(_.goal.slug == root))
      .fold("Other goals")(card => written(card.goal.title))

  def laneLine(lane: Goal.Board.Lane): String =
    val goals = lane.cards.size
    lane.root match
      case Some(_) =>
        val below = goals - 1
        s"$below sub-goal${if below == 1 then "" else "s"}"
      case None => s"$goals goal${if goals == 1 then "" else "s"} without sub-goals"

  def progressLine(card: Goal.Board.Card): String =
    def words(progress: Goal.Board.Progress): String =
      if Number.of(progress.total) <= 0 then "no linked articles yet"
      else s"${written(progress.done)} of ${written(progress.total)} articles reviewed"
    if card.rollup == card.own then words(card.own)
    else s"${words(card.own)} · with sub-goals ${written(card.rollup.done)}/${written(card.rollup.total)}"

  def progressLabel(card: Goal.Board.Card): String =
    s"${written(card.goal.title)}: ${written(Percent.of(card.rollup))}% of its articles reviewed"

  def spreadLine(card: Goal.Board.Card): Option[String] =
    val counted = card.spread.filter(spread => Number.of(spread.count) > 0)
    Option.when(counted.nonEmpty)(
      "Sub-goals: " + counted.map(spread => s"${written(spread.count)} ${written(spread.status)}").mkString(" · ")
    )

  def marksLine(card: Goal.Board.Card): Option[String] =
    val marks = Vector(
      Option.when(Truth.of(card.focus.pinned))("pinned"),
      Option.when(Truth.of(card.focus.active))("active now"),
      Option.when(Number.of(card.sources) > 0)(s"${written(card.sources)} sources")
    ).flatten
    Option.when(marks.nonEmpty)(marks.mkString(" · "))

  def workingTitle(card: Goal.Board.Card): String =
    val within = Number.of(card.working.within)
    val own = Number.of(card.working.own)
    val runs = s"$within agent run${if within == 1 then "" else "s"}"
    if own == within then s"$runs working on this goal now"
    else s"$runs working on this goal and its sub-goals now"

  def freshTitle(fresh: Vector[Goal.Board.Article]): String =
    s"${fresh.size} article${if fresh.size == 1 then "" else "s"} linked since you last opened the goal"

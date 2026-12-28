package com.histmersion
package web.research

import api.automation.goals.Goal
import api.automation.worklists.{QueueImported, QueueItem, QueueOperations}
import api.jobs.JobInfo
import api.kernel.creator.Creation
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.library.Citekey
import api.library.acquisition.{AcquisitionOperations, Worklist}
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.explore.Delay
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.{Classes, Confirmation}
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.HashState
import web.shell.Route
import web.windows.UiState

import com.raquo.laminar.api.L.{input as inputTag, *}
import hearth.kindlings.optics.syntax.*

import java.util.Locale

import scala.scalajs.js.URIUtils.encodeURIComponent
import scala.util.matching.Regex

final class Lists(
    hash: HashState[UiState],
    links: Research,
    transport: Fetcher,
    settings: UiConfig,
    held: Entitlements,
    ticks: EventStream[Unit] = EventStream.empty
):
  private val state: Signal[ListState] = hash.current.map(_.lists).distinct

  def element(kind: ListState.Kind): HtmlElement = kind match
    case ListState.Kind.Acquire => held.allowed[Permission.LibraryRead].fold(Research.refused)(acquire)
    case ListState.Kind.Tasks | ListState.Kind.Log =>
      held.allowed[Permission.ResearchRead].fold(Research.refused)(allowed => queue(kind, allowed))

  private def queue(kind: ListState.Kind, allowed: Allowed[Permission.ResearchRead]): HtmlElement =
    given Allowed[Permission.ResearchRead] = allowed
    listing(
      kind,
      Request.of(QueueOperations, QueueOperations.ListQueue, transport),
      Request.of(QueueOperations, QueueOperations.ListQueue, transport),
      (shown, before) =>
        (
          Lists.name(kind),
          Some(QueueItem.All.lift.rewrapped(Lists.all(kind, shown))),
          shown.goal.map(QueueItem.Goal.lift.rewrapped(_)),
          None,
          None,
          before
        ),
      _.older,
      answer =>
        answer.items.map(item =>
          Lists.Row(
            item,
            answer.goals.find(_.item == item.id).fold(Vector.empty[QueueItem.GoalRef])(_.goals),
            answer.checks.find(_.item == item.id),
            Lists.Group.Following
          )
        ),
      refresh => held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => addQueue(kind, write, refresh))
    )

  private def acquire(allowed: Allowed[Permission.LibraryRead]): HtmlElement =
    given Allowed[Permission.LibraryRead] = allowed
    listing(
      ListState.Kind.Acquire,
      Request.of(AcquisitionOperations, AcquisitionOperations.List, transport),
      Request.of(AcquisitionOperations, AcquisitionOperations.List, transport),
      (shown, _) => Some(Worklist.All.lift.rewrapped(Lists.all(ListState.Kind.Acquire, shown))),
      _ => None,
      answer =>
        answer.items.map { item =>
          val goals = answer.goals.find(_.item == item.id).fold(Vector.empty[Worklist.GoalName])(_.goals)
          Lists.Row(
            Lists.queued(item),
            goals.map(goal =>
              QueueItem.GoalRef(QueueItem.Goal.lift.rewrapped(goal.slug), QueueItem.Title.lift.rewrapped(goal.title))
            ),
            answer.checks
              .find(_.item == item.id)
              .map(check =>
                QueueItem.Check(
                  QueueItem.Id.lift.rewrapped(check.item),
                  QueueItem.At.lift.rewrapped(check.checkedAt),
                  QueueItem.Status.lift.rewrapped(check.outcome),
                  QueueItem.Reason.lift.rewrapped(check.reason),
                  QueueItem.Tries.lift.rewrapped(check.checks)
                )
              ),
            Lists.Group.Following
          )
        },
      refresh => held.allowed[Permission.LibraryWrite].fold(emptyNode)(write => addAcquire(write, refresh))
    )

  private def listing[I, O](
      kind: ListState.Kind,
      request: Request[I, O],
      earlier: Request[I, O],
      input: (ListState, Option[QueueItem.Id]) => I,
      olderOf: O => Option[QueueItem.Id],
      rows: O => Vector[Lists.Row],
      adding: (() => Unit) => Modifier[HtmlElement]
  ): HtmlElement =
    val size = ListPage.Size.configured(settings.pageSize)
    val allRows = Var(Vector.empty[Lists.Row])
    val visible = Var(ListPage.first(Vector.empty[Lists.Row], size))
    val older: Var[Option[QueueItem.Id]] = Var(None)
    val replacing: Var[Lists.Refresh] = Var(Lists.Refresh.Replace)
    def reset(rows: Vector[Lists.Row], shown: ListState): Unit =
      val filtered = Lists.filtered(Lists.ordered(kind, rows), shown)
      val page = ListPage.first(filtered, size)
      visible.set(shown.target.fold(page)(id => page.revealing(_.item.id == id, size)))
    def refill(kept: Vector[Lists.Row], shownBefore: Int): Unit =
      allRows.set(kept)
      val filtered = Lists.filtered(Lists.ordered(kind, kept), hash.now().lists)
      visible.set(ListPage.first(filtered, ListPage.Size.keeping(shownBefore, size)))
    def load(): Unit =
      replacing.set(Lists.Refresh.Replace)
      request.run(input(hash.now().lists, None))
    def poll(): Unit =
      replacing.set(Lists.Refresh.Merge)
      request.run(input(hash.now().lists, None))
    val query = TypedText[ListState.Query](
      shown = state.map(_.query),
      read = ListState.Query.read,
      write = Research.written(_),
      commit = typedQuery => hash.update(_.listing(_.searching(typedQuery))),
      delay = None
    )
    val goal = TypedText[Goal.Slug](
      shown = state.map(_.goal),
      read = text => summon[DomValue[Goal.Slug]].read(text.trim).toOption.flatMap(Research.present(_)),
      write = Research.written(_),
      commit = typedGoal => hash.update(_.listing(_.serving(typedGoal))),
      delay = Some(Delay.configured(settings.debounce.searchMs))
    )
    sectionTag(
      Classes.of(Class.ResearchPane, Class.QueuePane),
      kind match
        case ListState.Kind.Log                            => h2(Classes.of(Class.PanelTitle), kind.label)
        case ListState.Kind.Tasks | ListState.Kind.Acquire => h1(Classes.of(Class.PageTitle), kind.label)
      ,
      div(
        Classes.of(Class.Toolbar),
        Research.button("Refresh", () => load()),
        if kind == ListState.Kind.Log then emptyNode
        else
          label(
            inputTag(
              typ := "checkbox",
              Classes.of(Class.Field),
              controlled(
                checked <-- state.map(shown => shown.done.contains(kind)),
                onInput.mapToChecked --> (show => hash.update(_.listing(_.including(kind, show))))
              )
            ),
            " Show done"
          )
        ,
        query.field(label = "Filter list", hint = "Filter list"),
        goal.field(label = "Filter by goal", hint = "Goal slug")
      ),
      adding(() => load()),
      Research.status(request, (_: O) => ""),
      request.state --> {
        case Loaded.Ready(answer) =>
          replacing.now() match
            case Lists.Refresh.Replace =>
              val fresh = rows(answer)
              older.set(olderOf(answer))
              allRows.set(fresh)
              reset(fresh, hash.now().lists)
            case Lists.Refresh.Merge =>
              refill(Lists.merged(newer = rows(answer), shown = allRows.now()), visible.now().shown.size)
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      earlier.state --> {
        case Loaded.Ready(answer) =>
          val fetched = rows(answer)
          older.set(olderOf(answer))
          refill(Lists.merged(newer = allRows.now(), shown = fetched), visible.now().shown.size + fetched.size)
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      state.map(shown => (shown.done, shown.goal, shown.target)).distinct --> (_ => load()),
      state.map(_.query).distinct.changes --> (_ => reset(allRows.now(), hash.now().lists)),
      ticks --> (_ => poll()),
      p(
        Classes.of(Class.Muted),
        child.text <-- visible.signal.map(page =>
          if page.shown.isEmpty then "Nothing in this list."
          else s"${page.shown.size} shown · ${page.remaining.size} more"
        )
      ),
      div(
        role := "list",
        children <-- visible.signal.map(_.shown).split(_.item.id) { (_, _, updated) =>
          div(child <-- updated.map(row => itemRow(kind, row, () => load())))
        }
      ),
      child <-- visible.signal.map(page =>
        if page.remaining.isEmpty then emptyNode else Research.button("More", () => visible.update(_.more(size)))
      ),
      child <-- older.signal.combineWith(visible.signal.map(_.remaining.isEmpty)).map { (cursor, allShown) =>
        cursor
          .filter(_ => allShown)
          .fold(emptyNode)(before =>
            button(
              typ := "button",
              Classes.of(Class.Btn),
              "Show older",
              disabled <-- earlier.state.map(Sidebar.busy),
              onClick --> (_ => earlier.run(input(hash.now().lists, Some(before))))
            )
          )
      },
      Research.status(earlier, (_: O) => "")
    )

  private def itemRow(kind: ListState.Kind, row: Lists.Row, refresh: () => Unit): HtmlElement =
    val item = row.item
    articleTag(
      Classes.of(Class.QueueRow),
      role := "listitem",
      tabIndex := -1,
      idAttr := s"queue-item-${Research.written(item.id)}",
      Classes.when(state.map(_.target.contains(item.id)), Class.QueueTarget),
      if Research.written(item.status) == "done" then Classes.of(Class.QueueDone) else emptyMod,
      if row.group == Lists.Group.First then
        h3(
          Classes.of(Class.QueueGroup),
          item.topic.fold(if kind == ListState.Kind.Log then "Undated" else "Uncategorised")(Research.written(_))
        )
      else emptyNode,
      div(Classes.of(Class.QueueText), Lists.text(item.text, links, settings.doiResolver)),
      item.reason.map(reason => p(Classes.of(Class.Muted), Research.written(reason))),
      row.check.map(check =>
        p(Classes.of(Class.Muted), Research.written(check.reason), " · ", Research.written(check.checks), " checks")
      ),
      div(
        Classes.of(Class.ResearchLinks),
        row.goals.map(goal => links.goalLink(Goal.Slug.lift.rewrapped(goal.slug), Research.written(goal.title)))
      ),
      item.createdBy.map(job => Lists.jobLink(links, job, "Written by job ")),
      item.closedBy.map(job => Lists.jobLink(links, job, "Completed by job ")),
      item.creator.map(creator => p(Classes.of(Class.Muted), creator.line(item.createdAt.map(Research.written(_))))),
      item.doneAt.map(at => p(Classes.of(Class.Muted), "Done ", Research.written(at))),
      links.listLink(kind, Some(item.id), s"#${Research.written(item.id)}"),
      if kind == ListState.Kind.Log then emptyNode
      else
        held
          .allowed[Permission.ResearchWrite]
          .fold(emptyNode)(write => actions(item, write, refresh))
      ,
      onMountCallback(ctx => if hash.now().lists.target.contains(item.id) then ctx.thisNode.ref.focus())
    )

  private def actions(item: QueueItem, allowed: Allowed[Permission.ResearchWrite], refresh: () => Unit): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val patch = Request.of(QueueOperations, QueueOperations.PatchItem, transport)
    val delete = Request.of(QueueOperations, QueueOperations.DeleteItem, transport)
    val text = Var(item.text)
    val topic = Var(item.topic.getOrElse(QueueItem.Topic("")))
    val reason = Var(item.reason.getOrElse(QueueItem.Reason("")))
    val goal = Var(item.goal.getOrElse(QueueItem.Goal("")))
    val done = Research.written(item.status) == "done"
    div(
      div(
        Classes.of(Class.Toolbar),
        Research.button(
          if done then "Reopen" else "Mark done",
          () =>
            patch.run(
              (
                item.id,
                QueueItem.Patch(
                  Some(if done then QueueItem.Status("open") else QueueItem.Status("done")),
                  None,
                  None,
                  None,
                  None,
                  None,
                  None
                )
              )
            )
        )
      ),
      detailsTag(
        summaryTag("Edit item"),
        Classes.of(Class.ResearchForm),
        Research.field(text, "Item text"),
        Research.field(topic, "Item topic"),
        Research.field(reason, "Item reason"),
        Research.field(goal, "Item goal"),
        Research.button(
          "Save item",
          () =>
            patch.run(
              (
                item.id,
                QueueItem
                  .Patch(None, Some(text.now()), Some(topic.now()), Some(reason.now()), Some(goal.now()), None, None)
              )
            )
        ),
        Confirmation(
          action = "Delete item",
          question = "Delete this item? It cannot be brought back here.",
          act = () => delete.run(item.id)
        ).element
      ),
      Research.status(patch, (_: QueueItem) => "Item saved."),
      Research.after(patch, (_: QueueItem) => refresh()),
      Research.status(delete, (_: QueueItem) => "Item deleted."),
      Research.after(delete, (_: QueueItem) => refresh())
    )

  private def addQueue(
      kind: ListState.Kind,
      allowed: Allowed[Permission.ResearchWrite],
      refresh: () => Unit
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(QueueOperations, QueueOperations.AddItem, transport)
    addForm(
      (text, topic, reason, goal) =>
        request.run(
          (
            Lists.name(kind),
            QueueItem.Add(
              text,
              topic,
              None,
              reason,
              None,
              goal,
              None,
              None,
              Some(Creation.Via.Web)
            )
          )
        ),
      Research.status(request, (_: QueueItem) => "Item added."),
      Research.after(request, (_: QueueItem) => refresh())
    )

  private def addAcquire(allowed: Allowed[Permission.LibraryWrite], refresh: () => Unit): HtmlElement =
    given Allowed[Permission.LibraryWrite] = allowed
    val request = Request.of(AcquisitionOperations, AcquisitionOperations.Add, transport)
    addForm(
      (text, topic, reason, goal) =>
        request.run(
          Worklist.New(
            Worklist.Text.lift.rewrapped(text),
            topic.map(Worklist.Topic.lift.rewrapped(_)),
            None,
            reason.map(Worklist.Reason.lift.rewrapped(_)),
            None,
            goal.map(Worklist.Goal.lift.rewrapped(_)),
            None
          )
        ),
      Research.status(request, (_: Worklist) => "Item added."),
      Research.after(request, (_: Worklist) => refresh())
    )

  private def addForm(
      save: (QueueItem.Text, Option[QueueItem.Topic], Option[QueueItem.Reason], Option[QueueItem.Goal]) => Unit,
      status: HtmlElement,
      after: Modifier[HtmlElement]
  ): HtmlElement =
    val text = Var(QueueItem.Text(""))
    val topic = Var(QueueItem.Topic(""))
    val reason = Var(QueueItem.Reason(""))
    val goal = Var(hash.now().lists.goal.map(QueueItem.Goal.lift.rewrapped(_)).getOrElse(QueueItem.Goal("")))
    detailsTag(
      summaryTag("Add item"),
      Classes.of(Class.ResearchForm),
      Research.field(text, "New item text"),
      Research.field(topic, "New item topic"),
      Research.field(reason, "New item reason"),
      Research.field(goal, "New item goal"),
      Research.button(
        "Add item",
        () =>
          save(text.now(), Research.present(topic.now()), Research.present(reason.now()), Research.present(goal.now()))
      ),
      status,
      after
    )

object Lists:
  enum Group derives CanEqual:
    case First, Following

  enum Refresh derives CanEqual:
    case Replace, Merge

  def merged(newer: Vector[Row], shown: Vector[Row]): Vector[Row] = (newer ++ shown).distinctBy(_.item.id)

  def jobLink(links: Research, job: QueueItem.Job, caption: String): HtmlElement =
    val text = Research.written(job)
    summon[DomValue[JobInfo.Id]]
      .read(text)
      .toOption
      .fold(a(href := s"/job/${encodeURIComponent(text)}", caption, text))(id =>
        links.routeLink(Route.JobPage(id), caption + text)
      )

  final case class Row(item: QueueItem, goals: Vector[QueueItem.GoalRef], check: Option[QueueItem.Check], group: Group)
      derives CanEqual

  def name(kind: ListState.Kind): QueueImported.List = kind match
    case ListState.Kind.Tasks   => QueueImported.List("tasks")
    case ListState.Kind.Acquire => QueueImported.List("acquire")
    case ListState.Kind.Log     => QueueImported.List("log")

  def all(kind: ListState.Kind, state: ListState): QueueItem.All =
    if kind == ListState.Kind.Log || state.done.contains(kind) || state.target.nonEmpty then
      QueueItem.All(literal = true)
    else QueueItem.All(literal = false)

  def ordered(kind: ListState.Kind, rows: Vector[Row]): Vector[Row] =
    val groups = rows
      .filterNot(row => Research.written(row.item.status) == "note")
      .sortBy(_.item.id)
      .distinctBy(_.item.id)
      .groupBy(_.item.topic)
      .toVector
    val sorted = kind match
      case ListState.Kind.Tasks | ListState.Kind.Acquire => groups.sortBy((_, rows) => rows.headOption.map(_.item.id))
      case ListState.Kind.Log                            =>
        groups.sortBy { (topic, rows) =>
          val date = topic
            .map(topic => Research.written(topic).trim)
            .filter(_.matches("\\d{4}-\\d{2}-\\d{2}.*"))
            .flatMap("\\d{4}-\\d{2}-\\d{2}".r.findFirstIn)
            .orElse(rows.flatMap(_.item.createdAt).maxOption.map(at => Research.written(at).takeWhile(_ != 'T')))
          (date, rows.headOption.map(_.item.id))
        }(using
          Ordering.Tuple2(using
            Ordering.Option(using Ordering.String).reverse,
            Ordering.Option(using summon[Ordering[QueueItem.Id]])
          )
        )
    sorted.flatMap((_, rows) =>
      rows.zipWithIndex.map((row, index) =>
        row.modify(_.group).setTo(if index == 0 then Group.First else Group.Following)
      )
    )

  def filtered(rows: Vector[Row], state: ListState): Vector[Row] =
    val kept = rows.filter { row =>
      state.target.contains(row.item.id) || (state.goal.forall(goal =>
        row.item.goal.exists(Research.written(_) == Research.written(goal)) ||
          row.goals.exists(link => Research.written(link.slug) == Research.written(goal))
      ) &&
        state.query.forall(query =>
          Vector(
            Research.written(row.item.text),
            row.item.topic.fold("")(Research.written(_)),
            row.item.reason.fold("")(Research.written(_))
          ).mkString(" ")
            .toLowerCase(Locale.ROOT)
            .contains(Research.written(query).toLowerCase(Locale.ROOT))
        ))
    }
    @scala.annotation.tailrec
    def headed(pending: List[Row], seen: Set[Option[QueueItem.Topic]], shown: List[Row]): Vector[Row] = pending match
      case row :: rest =>
        val group = if seen.contains(row.item.topic) then Group.Following else Group.First
        headed(pending = rest, seen + row.item.topic, shown = row.modify(_.group).setTo(group) :: shown)
      case Nil => shown.reverse.toVector
    headed(pending = kept.toList, Set.empty, shown = Nil)

  def queued(item: Worklist): QueueItem = QueueItem(
    QueueItem.Id.lift.rewrapped(item.id),
    QueueImported.List.lift.rewrapped(item.list),
    QueueItem.Text.lift.rewrapped(item.text),
    item.topic.map(QueueItem.Topic.lift.rewrapped(_)),
    QueueItem.Status.lift.rewrapped(item.status),
    item.reason.map(QueueItem.Reason.lift.rewrapped(_)),
    createdAt = item.createdAt.map(QueueItem.At.lift.rewrapped(_)),
    doneAt = item.doneAt.map(QueueItem.At.lift.rewrapped(_)),
    item.goal.map(QueueItem.Goal.lift.rewrapped(_)),
    createdBy = item.createdBy.map(QueueItem.Job.lift.rewrapped(_)),
    closedBy = item.closedBy.map(QueueItem.Job.lift.rewrapped(_)),
    None,
    item.actor.map(QueueItem.Actor.lift.rewrapped(_))
  )

  def text(text: QueueItem.Text, links: Research, resolver: UiConfig.DoiResolver): Vector[Modifier[HtmlElement]] =
    val raw = Research.written(text)
    val tokens =
      "\\[\\[([^\\]]+)\\]\\]|(https?://[^\\s<>]+)|\\b(10\\.\\d{4,9}/[^\\s,;)]+)|\\*\\*(.+?)\\*\\*|\\*([^*]+)\\*".r
    @scala.annotation.tailrec
    def split(
        pending: List[Regex.Match],
        end: Int,
        parts: List[(String, Regex.Match)]
    ): (Int, List[(String, Regex.Match)]) = pending match
      case found :: rest => split(rest, found.end, (raw.substring(end, found.start), found) :: parts)
      case Nil           => (end, parts.reverse)
    val (end, parts) = split(tokens.findAllMatchIn(raw).toList, 0, Nil)
    parts.flatMap { (prefix, found) =>
      val rendered: Modifier[HtmlElement] =
        Option(found.group(1))
          .map(key => links.source(summon[DomValue[Citekey]].read(key).toOption.get, key))
          .orElse(Option(found.group(2)).map(url => a(href := url, rel := "noopener", url)))
          .orElse(Option(found.group(3)).map(doi => a(href := s"${Research.written(resolver)}$doi", doi)))
          .orElse(Option(found.group(4)).map(text => b(text)))
          .orElse(Option(found.group(5)).map(text => em(text)))
          .getOrElse(span(raw.substring(found.start, found.end)))
      Vector[Modifier[HtmlElement]](prefix, rendered)
    }.toVector :+ raw.substring(end)

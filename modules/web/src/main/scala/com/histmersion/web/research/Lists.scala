package com.histmersion
package web.research

import api.automation.goals.Goal
import api.automation.worklists.{QueueImported, QueueItem, QueueOperations}
import api.jobs.JobInfo
import api.kernel.creator.Creation
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.library.Citekey
import api.library.acquisition.{AcquisitionOperations, Rechecked, RecheckOperations, Worklist}
import api.library.search.{Search, SearchOperations}
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.activity.Activity
import web.explore.Filter
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.{Classes, Confirmation}
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.HashState
import web.library.ItemReference
import web.shell.Route
import web.widgets.Icon
import web.windows.{UiState, WindowKey}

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

  private val adding: Var[Boolean] = Var(false)

  private val topics: Var[Vector[QueueItem.Topic]] = Var(Vector.empty)

  private val rechecked: Var[Option[Loaded[Rechecked]]] = Var(None)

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
      (shown, _) => (Some(Worklist.All.lift.rewrapped(Lists.all(ListState.Kind.Acquire, shown))), None, None),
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
      addition: (() => Unit) => Modifier[HtmlElement]
  ): HtmlElement =
    val size = ListPage.Size.configured(settings.pageSize)
    val allRows = Var(Vector.empty[Lists.Row])
    val visible = Var(ListPage.first(Vector.empty[Lists.Row], size))
    val older: Var[Option[QueueItem.Id]] = Var(None)
    val replacing: Var[Lists.Refresh] = Var(Lists.Refresh.Replace)
    val addingOpen = adding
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
    sectionTag(
      Classes.of(Class.ResearchPane, Class.QueuePane),
      kind match
        case ListState.Kind.Log                            => h2(Classes.of(Class.PanelTitle), kind.label)
        case ListState.Kind.Tasks | ListState.Kind.Acquire => h1(Classes.of(Class.PageTitle), kind.label)
      ,
      div(
        Classes.of(Class.Toolbar, Class.QueueBar),
        if kind == ListState.Kind.Log then emptyNode
        else
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnToggle),
            Classes.when(state.map(_.done.contains(kind)), Class.IsCurrent),
            aria.pressed <-- state.map(_.done.contains(kind).toString),
            title := "show done",
            Lists.icon(kind).element,
            span("show done"),
            onClick --> (_ => hash.update(shown => shown.listing(_.including(kind, !shown.lists.done.contains(kind)))))
          )
        ,
        if writable(kind) then
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnToggle),
            Classes.when(addingOpen.signal, Class.IsCurrent),
            aria.pressed <-- addingOpen.signal.map(_.toString),
            title := Lists.addWord(kind),
            Icon.Edit.element,
            span(Lists.addWord(kind)),
            onClick --> (_ => addingOpen.update(!_))
          )
        else emptyNode,
        if kind == ListState.Kind.Acquire then
          held
            .allowed[Permission.LibraryWrite]
            .fold(emptyNode)(write =>
              div(
                Classes.when(state.map(_.goal.isDefined), Class.IsHidden),
                recheckButton(write, None, () => load())
              )
            )
        else emptyNode,
        span(Classes.of(Class.Muted), child.text <-- allRows.signal.map(found => Lists.summary(kind, found)))
      ),
      child <-- state
        .map(_.goal)
        .distinct
        .map(
          _.fold(emptyNode)(goal =>
            p(
              Classes.of(Class.Muted),
              "Only the items of the goal ",
              links.goalLink(goal, Research.humanize(Research.written(goal))),
              " · ",
              a(
                href := "#",
                "show every item",
                onClick.preventDefault --> (_ => hash.update(_.listing(_.serving(None))))
              )
            )
          )
        ),
      child <-- addingOpen.signal.map(open => if open then div(addition(() => load())) else emptyNode),
      allRows.signal.map(Lists.topicsOf) --> topics.writer,
      dataList(
        idAttr := Lists.topicsId,
        children <-- topics.signal.map(_.map(topic => option(value := Research.written(topic))))
      ),
      child <-- rechecked.signal.map(_.fold(emptyNode)(recheckNote)),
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
      child <-- visible.signal
        .map(_.shown.isEmpty)
        .distinct
        .map(empty => if empty then p(Classes.of(Class.Muted), "Nothing in this list.") else emptyNode),
      div(
        role := "list",
        Classes.of(Class.QueueGroups),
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
        val (title, path) = Lists.heading(kind, item.topic)
        div(
          Classes.of(Class.QueueGroupHead),
          if path.isEmpty then emptyNode else div(Classes.of(Class.Muted, Class.GroupPath), path.mkString(" › ")),
          h3(Classes.of(Class.QueueGroup), title)
        )
      else emptyNode,
      div(
        Classes.of(Class.QueueItemLine),
        if kind == ListState.Kind.Log then emptyNode
        else
          held
            .allowed[Permission.ResearchWrite]
            .fold(
              inputTag(typ := "checkbox", Classes.of(Class.ItemCheck), disabled := true, checked := Lists.done(item))
            )(write => tick(item, write, refresh))
        ,
        div(
          Classes.of(Class.ItemBody),
          title := item.creator.fold("")(creator => creator.line(item.createdAt.map(Research.written(_)))),
          div(Classes.of(Class.QueueText), Lists.text(item.text, links, settings.doiResolver)),
          item.reason.map(reason => div(Classes.of(Class.Muted, Class.ItemReason), Research.written(reason))),
          item.doneAt
            .filter(_ => Lists.done(item))
            .map(at => div(Classes.of(Class.Muted, Class.ItemReason), s"done ${Research.written(at).take(10)}")),
          row.check
            .filter(_ => !Lists.done(item))
            .map(check =>
              div(
                Classes.of(Class.Muted, Class.ItemReason),
                title := s"checked ${Research.written(check.checks)} time(s)",
                Research.written(check.reason)
              )
            ),
          if row.goals.isEmpty then emptyNode
          else
            div(
              Classes.of(Class.Muted, Class.ItemGoals),
              if row.goals.size == 1 then "Goal: " else "Goals: ",
              row.goals.zipWithIndex.flatMap((goal, index) =>
                Option.when(index > 0)(span(", ")).toVector :+
                  links.goalLink(Goal.Slug.lift.rewrapped(goal.slug), Research.written(goal.title))
              )
            )
          ,
          if item.createdBy.isEmpty && item.closedBy.isEmpty then emptyNode
          else
            div(
              Classes.of(Class.Muted, Class.ItemProvenance),
              item.createdBy.map(job => Lists.jobLink(links, job, "Written by agent work or job ")),
              if item.createdBy.isDefined && item.closedBy.isDefined then span(" · ") else emptyNode,
              item.closedBy.map(job => Lists.jobLink(links, job, "ticked off by agent work or job "))
            )
          ,
          if kind == ListState.Kind.Log then emptyNode
          else
            held
              .allowed[Permission.ResearchWrite]
              .fold(emptyNode)(write => actions(item, write, refresh))
          ,
          if kind == ListState.Kind.Acquire && !Lists.done(item) then
            held.allowed[Permission.LibraryWrite].fold(emptyNode)(write => acquireActions(item, write, refresh))
          else emptyNode
        )
      ),
      onMountCallback(ctx => if hash.now().lists.target.contains(item.id) then ctx.thisNode.ref.focus())
    )

  private def recheckButton(
      allowed: Allowed[Permission.LibraryWrite],
      item: Option[QueueItem.Id],
      refresh: () => Unit
  ): HtmlElement =
    given Allowed[Permission.LibraryWrite] = allowed
    val request = Request.of(RecheckOperations, RecheckOperations.Run, transport)
    button(
      typ := "button",
      Classes.of(Class.Btn, Class.BtnSm),
      if item.isEmpty then "Re-check all" else "Re-check now",
      title := (if item.isEmpty then
                  "Look for a legal open copy of every open item naming a DOI, now (a background job)"
                else "Look for a legal open copy of this one, now"),
      disabled <-- request.state.map(Sidebar.busy),
      request.state --> { loaded =>
        loaded match
          case Loaded.Ready(_) =>
            rechecked.set(Some(loaded))
            refresh()
          case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => rechecked.set(Some(loaded))
          case Loaded.Idle | Loaded.Loading(_)                           => ()
      },
      onClick --> (_ => request.run(Lists.recheck(item)))
    )

  private def recheckNote(loaded: Loaded[Rechecked]): Node = loaded match
    case Loaded.Ready(answer) =>
      p(
        Classes.of(Class.Muted),
        role := "status",
        answer.job.fold[Modifier[HtmlElement]](Lists.recheckLine(answer))(job =>
          Seq(
            span("Re-check running as "),
            links.routeLink(Route.JobPage(job.id), s"job ${Research.written(job.id).take(8)}"),
            span(" — it closes what it finds; "),
            links.routeLink(Route.Activity(Activity.Tab.Jobs), "follow it in Activity"),
            span(".")
          )
        )
      )
    case failed @ (Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_)) =>
      p(
        Classes.of(Class.Status, Class.StatusFailed),
        role := "alert",
        s"Could not re-check: ${Sidebar.line[Rechecked](_ => "")(failed)}"
      )
    case Loaded.Idle | Loaded.Loading(_) => emptyNode

  private def acquireActions(
      item: QueueItem,
      allowed: Allowed[Permission.LibraryWrite],
      refresh: () => Unit
  ): HtmlElement =
    val linking = Var(false)
    div(
      div(
        Classes.of(Class.BtnGroup, Class.ItemActions),
        recheckButton(allowed, Some(item.id), refresh),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnSm),
          "Upload…",
          onClick --> (_ => links.opening(WindowKey.UploadFor(Worklist.Id.lift.rewrapped(item.id))))
        ),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnSm),
          Classes.when(linking.signal, Class.IsCurrent),
          "Link existing source…",
          onClick --> (_ => linking.update(!_))
        )
      ),
      child <-- linking.signal.map(open =>
        if !open then emptyNode
        else
          held
            .allowed[Permission.LibraryRead]
            .fold(emptyNode)(readable =>
              held
                .allowed[Permission.ResearchWrite]
                .fold(emptyNode)(writable =>
                  linkPicker(item, readable, writable, close = () => linking.set(false), refresh = refresh)
                )
            )
      )
    )

  private def linkPicker(
      item: QueueItem,
      readable: Allowed[Permission.LibraryRead],
      writable: Allowed[Permission.ResearchWrite],
      close: () => Unit,
      refresh: () => Unit
  ): HtmlElement =
    given Allowed[Permission.LibraryRead] = readable
    given Allowed[Permission.ResearchWrite] = writable
    val search = Request.of(SearchOperations, SearchOperations.Sources, transport)
    val patch = Request.of(QueueOperations, QueueOperations.PatchItem, transport)
    val query = Var(Lists.searchQuery(item.text))
    def find(text: String): Unit =
      search.run(
        (
          Filter.none
            .searching(Filter.present[Search.Words](text.trim))
            .asked(limit = Some(Search.Count(8)), offset = None),
          None
        )
      )
    div(
      Classes.of(Class.ResearchForm),
      inputTag(
        typ := "search",
        Classes.of(Class.Field),
        aria.label := "search the corpus for the source",
        placeholder := "title, author or DOI of the source",
        controlled(value <-- query.signal, onInput.mapToValue --> query.writer)
      ),
      query.signal.changes.debounce(250) --> (text => find(text)),
      child <-- search.state.map {
        case Loaded.Idle | Loaded.Loading(None) => p(Classes.of(Class.Muted), "Searching…")
        case loaded @ (Loaded.Loading(Some(_)) | Loaded.Ready(_) | Loaded.Failed(_) | Loaded.Garbled |
            Loaded.Unreachable(_)) =>
          loaded.shown.fold[HtmlElement](
            p(Classes.of(Class.Status, Class.StatusFailed), Sidebar.line[Search.Found](_ => "")(loaded))
          ) { found =>
            if found.hits.isEmpty then p(Classes.of(Class.Muted), "No source in the corpus matches.")
            else
              ul(
                Classes.of(Class.LinkHits),
                found.hits.map(hit =>
                  li(
                    button(
                      typ := "button",
                      Classes.of(Class.Btn, Class.BtnBare),
                      title := s"tick the item off as ingested as ${Research.written(hit.source.citekey)}",
                      span(Research.written(hit.source.title)),
                      hit.source.year.map(year => span(Classes.of(Class.Muted), s" (${Research.written(year)})")),
                      span(Classes.of(Class.Muted), s" · ${Research.written(hit.source.citekey)}"),
                      disabled <-- patch.state.map(Sidebar.busy),
                      onClick --> (_ =>
                        patch.run(
                          (
                            item.id,
                            QueueItem.Patch(
                              Some(QueueItem.Status("done")),
                              None,
                              None,
                              Lists.fulfilled(item.reason, hit.source.citekey),
                              None,
                              None,
                              None
                            )
                          )
                        )
                      )
                    )
                  )
                )
              )
          }
      },
      child <-- patch.state
        .map(Lists.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => p(Classes.of(Class.Status, Class.StatusFailed), reason))),
      Research.after(
        patch,
        (_: QueueItem) =>
          close()
          refresh()
      ),
      div(Classes.of(Class.BtnGroup), Research.button("cancel", close)),
      onMountCallback(_ => find(query.now()))
    )

  private def writable(kind: ListState.Kind): Boolean = kind match
    case ListState.Kind.Acquire                    => held.allowed[Permission.LibraryWrite].isDefined
    case ListState.Kind.Tasks | ListState.Kind.Log => held.allowed[Permission.ResearchWrite].isDefined

  private def tick(item: QueueItem, allowed: Allowed[Permission.ResearchWrite], refresh: () => Unit): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val patch = Request.of(QueueOperations, QueueOperations.PatchItem, transport)
    val done = Lists.done(item)
    span(
      Classes.of(Class.ItemCheckWrap),
      inputTag(
        typ := "checkbox",
        Classes.of(Class.ItemCheck),
        aria.label := (if done then "Reopen" else "Mark done"),
        checked := done,
        disabled <-- patch.state.map(Sidebar.busy),
        onClick --> (_ =>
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
      Research.after(patch, (_: QueueItem) => refresh()),
      child <-- patch.state
        .map(Lists.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => span(Classes.of(Class.Status, Class.StatusFailed), reason)))
    )

  private def actions(item: QueueItem, allowed: Allowed[Permission.ResearchWrite], refresh: () => Unit): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val patch = Request.of(QueueOperations, QueueOperations.PatchItem, transport)
    val delete = Request.of(QueueOperations, QueueOperations.DeleteItem, transport)
    val text = Var(item.text)
    val topic = Var(item.topic.getOrElse(QueueItem.Topic("")))
    val reason = Var(item.reason.getOrElse(QueueItem.Reason("")))
    val goal = Var(item.goal.getOrElse(QueueItem.Goal("")))
    val editing = Var(false)
    div(
      child <-- editing.signal.map(open =>
        if !open then
          div(
            Classes.of(Class.BtnGroup, Class.ItemActions),
            button(
              typ := "button",
              Classes.of(Class.Btn, Class.BtnSm),
              "edit",
              onClick --> (_ => editing.set(true))
            ),
            Confirmation(
              action = "delete",
              question = "Delete this item?",
              act = () => delete.run(item.id)
            ).element
          )
        else
          div(
            Classes.of(Class.QueueAdd),
            Lists.labelled("item", Lists.writing(text, "what is left to do")),
            Lists.labelled("topic", Lists.typing(topic, "topic — empty moves it out of its group", suggested = true)),
            Lists.labelled("reason", Lists.typing(reason, "optional — why it is wanted", suggested = false)),
            Lists.labelled("goal", Lists.typing(goal, "optional — the goal it serves", suggested = false)),
            div(
              Classes.of(Class.FormActions),
              Research.button(
                "save",
                () =>
                  patch.run(
                    (
                      item.id,
                      QueueItem
                        .Patch(
                          None,
                          Some(text.now()),
                          Some(topic.now()),
                          Some(reason.now()),
                          Some(goal.now()),
                          None,
                          None
                        )
                    )
                  )
              ),
              Research.button("cancel", () => editing.set(false))
            )
          )
      ),
      child <-- patch.state
        .map(Lists.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => p(Classes.of(Class.Status, Class.StatusFailed), reason))),
      child <-- delete.state
        .map(Lists.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => p(Classes.of(Class.Status, Class.StatusFailed), reason))),
      Research.after(
        patch,
        (_: QueueItem) =>
          editing.set(false)
          refresh()
      ),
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
      kind,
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
      cleared =>
        Research.after(
          request,
          (_: QueueItem) =>
            cleared()
            refresh()
        )
    )

  private def addAcquire(allowed: Allowed[Permission.LibraryWrite], refresh: () => Unit): HtmlElement =
    given Allowed[Permission.LibraryWrite] = allowed
    val request = Request.of(AcquisitionOperations, AcquisitionOperations.Add, transport)
    addForm(
      ListState.Kind.Acquire,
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
      cleared =>
        Research.after(
          request,
          (_: Worklist) =>
            cleared()
            refresh()
        )
    )

  private def addForm(
      kind: ListState.Kind,
      save: (QueueItem.Text, Option[QueueItem.Topic], Option[QueueItem.Reason], Option[QueueItem.Goal]) => Unit,
      status: HtmlElement,
      after: (() => Unit) => Modifier[HtmlElement]
  ): HtmlElement =
    val text = Var(QueueItem.Text(""))
    val topic = Var(QueueItem.Topic(""))
    val reason = Var(QueueItem.Reason(""))
    val goal = Var(hash.now().lists.goal.map(QueueItem.Goal.lift.rewrapped(_)).getOrElse(QueueItem.Goal("")))
    div(
      Classes.of(Class.QueueAdd),
      Lists.labelled(Lists.itemWord(kind), Lists.writing(text, Lists.itemHint(kind))),
      Lists.labelled(
        if kind == ListState.Kind.Log then "date" else "topic",
        Lists.typing(topic, Lists.topicHint(kind), suggested = true)
      ),
      if kind == ListState.Kind.Log then emptyNode
      else Lists.labelled("reason", Lists.typing(reason, "optional — why it is wanted", suggested = false)),
      Lists.labelled("goal", Lists.typing(goal, "optional — the goal it serves", suggested = false)),
      div(
        Classes.of(Class.FormActions),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnPrimary),
          "add",
          onClick --> (_ =>
            save(
              text.now(),
              Research.present(topic.now()),
              Research.present(reason.now()),
              Research.present(goal.now())
            )
          )
        ),
        button(typ := "button", Classes.of(Class.Btn), "close", onClick --> (_ => adding.set(false)))
      ),
      status,
      after(() =>
        text.set(QueueItem.Text(""))
        reason.set(QueueItem.Reason(""))
      )
    )

object Lists:
  enum Group derives CanEqual:
    case First, Following

  def topicsId: String = "queue-topics"

  def icon(kind: ListState.Kind): Icon = kind match
    case ListState.Kind.Tasks   => Icon.Tasks
    case ListState.Kind.Acquire => Icon.Acquire
    case ListState.Kind.Log     => Icon.Log

  def addWord(kind: ListState.Kind): String = kind match
    case ListState.Kind.Log                            => "add entry"
    case ListState.Kind.Tasks | ListState.Kind.Acquire => "add item"

  def topicsOf(rows: Vector[Row]): Vector[QueueItem.Topic] =
    rows
      .flatMap(_.item.topic)
      .filter(topic => Research.written(topic).trim.nonEmpty)
      .distinct
      .sortBy(Research.written(_))

  def itemWord(kind: ListState.Kind): String = kind match
    case ListState.Kind.Log                            => "entry"
    case ListState.Kind.Tasks | ListState.Kind.Acquire => "item"

  def itemHint(kind: ListState.Kind): String = kind match
    case ListState.Kind.Acquire => "e.g. Author, Title (Publisher, 2024; 10.…) — why it is wanted"
    case ListState.Kind.Tasks   => "what is left to do"
    case ListState.Kind.Log     => "what was done"

  def topicHint(kind: ListState.Kind): String = kind match
    case ListState.Kind.Log                            => "optional — today when left empty"
    case ListState.Kind.Tasks | ListState.Kind.Acquire => "optional — groups the item"

  def labelled(caption: String, control: HtmlElement): HtmlElement =
    div(Classes.of(Class.FormField), label(caption, control.amend(aria.label := caption)))

  def writing[A](state: Var[A], hint: String)(using dom: DomValue[A]): HtmlElement =
    textArea(
      Classes.of(Class.Field),
      rows := 3,
      placeholder := hint,
      controlled(
        value <-- state.signal.map(dom.write),
        onInput.mapToValue --> (text => dom.read(text).toOption.foreach(state.set))
      )
    )

  def typing[A](state: Var[A], hint: String, suggested: Boolean)(using dom: DomValue[A]): HtmlElement =
    inputTag(
      typ := "text",
      Classes.of(Class.Field),
      placeholder := hint,
      if suggested then listId := topicsId else emptyMod,
      controlled(
        value <-- state.signal.map(dom.write),
        onInput.mapToValue --> (text => dom.read(text).toOption.foreach(state.set))
      )
    )

  enum Refresh derives CanEqual:
    case Replace, Merge

  def recheck(item: Option[QueueItem.Id]): Rechecked.Asked =
    Rechecked.Asked(
      dryRun = None,
      all = if item.isEmpty then Some(Rechecked.All(literal = true)) else None,
      limit = None,
      id = item.map(Worklist.Id.lift.rewrapped(_)),
      by = Some(Worklist.Label("web"))
    )

  def recheckLine(answer: Rechecked): String =
    s"Re-checked: ${Research.written(answer.closed)} closed, ${Research.written(answer.fetched)} found, " +
      s"${Research.written(answer.noCopy)} with no legal copy yet."

  def searchQuery(text: QueueItem.Text): String =
    val written = Research.written(text)
    val reference = ItemReference.parse(written)
    reference.title
      .flatMap(title => title.split("[:.]").headOption.map(_.trim))
      .filter(_.nonEmpty)
      .orElse(reference.authors.headOption)
      .getOrElse(written.take(60).trim)

  def fulfilled(reason: Option[QueueItem.Reason], citekey: Citekey): Option[QueueItem.Reason] =
    val tag = s"ingested as [[${Research.written(citekey)}]]"
    val before = reason.map(Research.written(_).trim).filter(_.nonEmpty)
    val text = before match
      case Some(written) if written.contains(tag) => written
      case Some(written)                          => s"$written · $tag"
      case None                                   => tag
    summon[DomValue[QueueItem.Reason]].read(text).toOption

  def merged(newer: Vector[Row], shown: Vector[Row]): Vector[Row] = (newer ++ shown).distinctBy(_.item.id)

  def done(item: QueueItem): Boolean = Research.written(item.status) == "done"

  def refused[O](state: Loaded[O]): Option[String] = state match
    case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => Some(Sidebar.line[O](_ => "")(state))
    case Loaded.Idle | Loaded.Loading(_) | Loaded.Ready(_)         => None

  def summary(kind: ListState.Kind, rows: Vector[Row]): String =
    val shown = rows.filterNot(row => Research.written(row.item.status) == "note").distinctBy(_.item.id)
    kind match
      case ListState.Kind.Log =>
        val days = shown.map(_.item.topic).distinct.size
        s"${shown.size} entr${if shown.size == 1 then "y" else "ies"} · $days day${if days == 1 then "" else "s"}"
      case ListState.Kind.Tasks | ListState.Kind.Acquire =>
        val finished = shown.count(row => done(row.item))
        val noun = if kind == ListState.Kind.Acquire then "to get" else "open"
        s"${shown.size - finished} $noun" + (if finished > 0 then s" · $finished done" else "")

  def heading(kind: ListState.Kind, topic: Option[QueueItem.Topic]): (String, Vector[String]) =
    val parts = topic
      .map(Research.written(_))
      .toVector
      .flatMap(_.split(" > ").toVector)
      .map(_.trim.stripPrefix("**").stripSuffix("**").trim)
      .filter(_.nonEmpty)
      .map(words)
    parts.lastOption.fold((if kind == ListState.Kind.Log then "Undated" else "Uncategorised", Vector.empty[String]))(
      last => (last, parts.dropRight(1))
    )

  def words(heading: String): String =
    val spaced = heading.replace('_', ' ').replaceAll("\\s+", " ").trim
    spaced.headOption.fold(spaced)(first => s"${first.toUpper}${spaced.drop(1)}")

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

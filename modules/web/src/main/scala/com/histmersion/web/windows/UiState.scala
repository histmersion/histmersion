package com.histmersion
package web.windows

import api.data.exchange.Bundle
import kernel.boundary.dom.DomValue
import web.activity.{JobSelection, LogSelection}
import web.automation.RunSelection
import web.explore.{Filter, MapPrefs, PointLayers}
import web.explore.results.Sidebar
import web.kernel.route.Hashed
import web.layout.Sheet
import web.library.LibraryPage
import web.research.{BoardState, ListState}
import web.shell.Preview

import hearth.kindlings.optics.syntax.*

final case class UiState(
    open: Vector[WindowKey],
    filter: Filter,
    tab: Sidebar.Tab,
    library: LibraryPage.State = LibraryPage.State.empty,
    map: MapPrefs = MapPrefs.none,
    layers: PointLayers = PointLayers.defaults,
    lists: ListState = ListState.none,
    log: LogSelection = LogSelection.none,
    sheet: Sheet = Sheet.Peek,
    runs: RunSelection = RunSelection.none,
    jobs: JobSelection = JobSelection.none,
    detail: Option[Preview.Item] = None,
    bundle: Option[Bundle.Digest] = None,
    board: BoardState = BoardState.none
) derives CanEqual:
  def merging(chosen: Option[Bundle.Digest]): UiState = this.modify(_.bundle).setTo(chosen)

  def boarding(change: BoardState => BoardState): UiState = this.modify(_.board).using(change)

  def presenting(item: Preview.Item): UiState =
    this
      .modify(_.detail)
      .setTo(Some(item))
      .modify(_.tab)
      .setTo(Sidebar.Tab.presenting(item))
      .modify(_.sheet)
      .using(shown => if shown == Sheet.Peek then Sheet.Half else shown)

  def unpresented: UiState = this.modify(_.detail).setTo(None)

  def selectingRuns(selection: RunSelection): UiState = this.modify(_.runs).setTo(selection)

  def selectingJobs(selection: JobSelection): UiState = this.modify(_.jobs).setTo(selection)

  def sheeted(change: Sheet => Sheet): UiState = this.modify(_.sheet).using(change)

  def showing(keys: Vector[WindowKey]): UiState = this.modify(_.open).setTo(keys.distinct)

  def filtered(change: Filter => Filter): UiState = this.modify(_.filter).using(shown => change(shown).normalised)

  def choosing(shown: Sidebar.Tab): UiState = this.modify(_.tab).setTo(shown)

  def mapped(change: MapPrefs => MapPrefs): UiState = this.modify(_.map).using(change)

  def layered(change: PointLayers => PointLayers): UiState = this.modify(_.layers).using(change)

  def catalogued(change: LibraryPage.State => LibraryPage.State): UiState =
    this.modify(_.library).using(change)

  def listing(change: ListState => ListState): UiState = this.modify(_.lists).using(change)
  def logging(selection: LogSelection): UiState = this.modify(_.log).setTo(selection)

object UiState:
  def none: UiState = UiState(Vector.empty, Filter.none, Sidebar.Tab.Sources)

  given hashed: Hashed[UiState]:
    def entries(state: UiState): Vector[Hashed.Entry] =
      summon[Hashed[Filter]].entries(state.filter) ++
        summon[Hashed[LibraryPage.State]].entries(state.library) ++
        summon[Hashed[ListState]].entries(state.lists) ++
        summon[Hashed[LogSelection]].entries(state.log) ++
        summon[Hashed[RunSelection]].entries(state.runs) ++
        summon[Hashed[JobSelection]].entries(state.jobs) ++
        summon[Hashed[BoardState]].entries(state.board) ++
        Option.when(state.tab != Sidebar.Tab.Sources)(Hashed.Entry(key = "tab", text = state.tab.key)).toVector ++
        Option.when(state.sheet != Sheet.Peek)(Hashed.Entry(key = "sheet", text = state.sheet.key)).toVector ++
        state.open.distinct.map(key => Hashed.Entry(key = "open", text = key.wire)) ++
        state.detail.map(item => Hashed.Entry(key = "detail", text = item.address)).toVector ++
        state.bundle.map(digest => Hashed.Entry(key = "bundle", text = UiState.written(digest))).toVector ++
        MapPrefs.entries(state.map) ++ PointLayers.entries(state.layers)

    def state(entries: Vector[Hashed.Entry]): UiState =
      UiState(
        open = entries.filter(_.key == "open").flatMap(entry => WindowKey.parse(entry.text)).distinct,
        filter = summon[Hashed[Filter]].state(entries),
        tab = entries
          .filter(_.key == "tab")
          .flatMap(entry => Sidebar.Tab.keyed(entry.text))
          .lastOption
          .getOrElse(Sidebar.Tab.Sources),
        map = MapPrefs.read(entries),
        layers = PointLayers.read(entries),
        library = summon[Hashed[LibraryPage.State]].state(entries),
        lists = summon[Hashed[ListState]].state(entries),
        log = summon[Hashed[LogSelection]].state(entries),
        sheet =
          entries.filter(_.key == "sheet").flatMap(entry => Sheet.keyed(entry.text)).lastOption.getOrElse(Sheet.Peek),
        runs = summon[Hashed[RunSelection]].state(entries),
        jobs = summon[Hashed[JobSelection]].state(entries),
        board = summon[Hashed[BoardState]].state(entries),
        detail = entries.filter(_.key == "detail").flatMap(entry => Preview.Item.of(entry.text)).lastOption,
        bundle = entries
          .filter(entry => entry.key == "bundle" && entry.text.trim.nonEmpty)
          .flatMap(entry => summon[DomValue[Bundle.Digest]].read(entry.text.trim).toOption)
          .lastOption
      )

  private def written(digest: Bundle.Digest): String = summon[DomValue[Bundle.Digest]].write(digest)

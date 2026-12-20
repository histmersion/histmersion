package com.histmersion
package web.setup

import api.catalogue.events.Event
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.{Field, Page, SettingsOperations}
import api.settings.instance.UiConfig
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.settings.{Download, Downloads, Draft, Panels, ReferenceData, Sections, SettingControl, Settings}
import web.shell.{Route, SettingsSection}

import com.raquo.laminar.api.L.*

final class Wizard(transport: Fetcher, downloads: Downloads, go: Route => Unit):
  def element(held: Entitlements, config: UiConfig): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { readable =>
      held.allowed[Permission.SettingsWrite].fold(Sidebar.refused) { writable =>
        given Allowed[Permission.SettingsRead] = readable
        given Allowed[Permission.SettingsWrite] = writable
        val read = Request.of(SettingsOperations, SettingsOperations.Read, transport)
        val save = Request.of(SettingsOperations, SettingsOperations.Save, transport)
        val page = Var(Option.empty[Page])
        val draft = Var(Draft(Vector.empty, Map.empty))
        val step = Var(Wizard.Step.Welcome)
        val selected = Var(Vector.empty[Download])
        val offered = Var(Set.empty[Download])
        val pending = Var(Option.empty[Wizard.Finish])
        val finished = Var(Option.empty[Wizard.Finish])
        val data = ReferenceData(transport)
        val busy = save.state.map(Sidebar.busy)
        def finish(mode: Wizard.Finish): Unit =
          page.now().foreach { described =>
            val completed = Wizard.completed(draft.now())
            draft.set(completed)
            pending.set(Some(mode))
            if completed.changes.isEmpty then finished.set(Some(mode))
            else save.run(completed.write(described.version))
          }
        def choice(download: Download): HtmlElement =
          if !download.permitted(held) then span()
          else
            label(
              Classes.of(Class.SetupChoice),
              input(
                typ := "checkbox",
                Classes.of(Class.Field, Class.SettingCheck),
                disabled <-- busy,
                controlled(
                  checked <-- selected.signal.map(_.contains(download)),
                  onClick.mapToChecked --> (on => selected.update(Wizard.selected(_, download, on)))
                )
              ),
              download.label,
              onMountCallback { _ =>
                if !offered.now().contains(download) then
                  offered.update(_ + download)
                  if Wizard.recommended(download) then selected.update(Wizard.selected(_, download, on = true))
              }
            )
        div(
          Classes.of(Class.SettingsPage),
          read.state --> {
            case Loaded.Ready(answer) =>
              page.set(Some(answer))
              draft.set(Draft.of(answer))
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          },
          save.state --> {
            case Loaded.Ready(_) => finished.set(pending.now())
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          },
          Panels.status(read.state)(_ => ""),
          Panels.status(save.state)(_ => "Saved. Histmersion is set up."),
          child <-- page.signal.combineWith(step.signal, finished.signal).map {
            case (None, _, _)             => emptyNode
            case (Some(_), _, Some(mode)) =>
              div(
                Panels.card("Ready", p("Saved. You can change these choices later in Settings.")),
                if mode == Wizard.Finish.Downloads then
                  div(selected.now().map(_.launch(held, transport, downloads, Download.Launch.Automatic)))
                else emptyNode,
                downloads.element(held, config),
                button(
                  typ := "button",
                  Classes.of(Class.Btn, Class.BtnPrimary),
                  "Open the map",
                  onClick --> (_ => go(Route.Explore))
                )
              )
            case (Some(described), current, None) =>
              div(
                navTag(
                  Classes.of(Class.Toolbar),
                  aria.label := "Setup steps",
                  Wizard.Step.values.toVector
                    .map(each => span(Classes.when(step.signal.map(_ == each), Class.IsCurrent), each.label))
                ),
                h1(current.label),
                p(Classes.of(Class.SettingDoc), current.lead),
                Wizard
                  .fields(described, current)
                  .map(field => SettingControl.element(field, draft, busy, SettingControl.Access.Write)),
                current match
                  case Wizard.Step.Maps       => data.maps(held, choice, ReferenceData.Mode.Choose)
                  case Wizard.Step.Background => data.background(held, choice)
                  case Wizard.Step.Ready      =>
                    Panels.card(
                      "Downloads to start",
                      child <-- selected.signal.map(chosen =>
                        if chosen.isEmpty then p("Nothing to download.")
                        else ul(chosen.map(download => li(download.label)))
                      )
                    )
                  case Wizard.Step.Welcome | Wizard.Step.Papers | Wizard.Step.Agents | Wizard.Step.Calibre => emptyNode,
                div(
                  Classes.of(Class.Toolbar),
                  button(
                    typ := "button",
                    Classes.of(Class.Btn),
                    "Back",
                    disabled <-- busy.map(_ || current == Wizard.Step.Welcome),
                    onClick --> (_ => step.set(current.back))
                  ),
                  button(
                    typ := "button",
                    Classes.of(Class.Btn),
                    "Skip the rest, use the defaults",
                    disabled <-- busy,
                    onClick --> (_ => finish(Wizard.Finish.Defaults))
                  ),
                  if current == Wizard.Step.Ready then
                    button(
                      typ := "button",
                      Classes.of(Class.Btn, Class.BtnPrimary),
                      "Finish and start the downloads",
                      disabled <-- busy,
                      onClick --> (_ => finish(Wizard.Finish.Downloads))
                    )
                  else
                    button(
                      typ := "button",
                      Classes.of(Class.Btn, Class.BtnPrimary),
                      "Continue",
                      disabled <-- busy,
                      onClick --> (_ => step.set(current.next))
                    )
                )
              )
          },
          child <-- save.state.map(_.shown).map(_.fold[HtmlElement](span())(Settings.notice)),
          onMountCallback(_ => read.run(None))
        )
      }
    }

object Wizard:
  enum Finish derives CanEqual:
    case Defaults, Downloads

  enum Step(val label: String, val lead: String) derives CanEqual:
    case Welcome
        extends Step(
          "Welcome to Histmersion",
          "Keep a library of papers and books, and see what they say on a map and a timeline. Choose what to keep on this computer; downloads start only when you finish."
        )
    case Papers
        extends Step(
          "Finding open papers",
          "Choose where to look for free, legal copies of papers. Contact details are sent only to the indexes that require them."
        )
    case Maps
        extends Step(
          "Maps",
          "Offline maps keep the places you view private. Choose the area in the settings below and select the layers to download."
        )
    case Background
        extends Step(
          "Background data",
          "Places, periods, events and pictures put your sources in time and place. Select what to download."
        )
    case Agents
        extends Step(
          "Research agents",
          "Agents are optional. Set the model and its secret reference in Settings; enabling the pool takes effect after a restart."
        )
    case Calibre
        extends Step("Calibre library", "If you use Calibre, set its library folder. Otherwise keep the defaults.")
    case Ready
        extends Step(
          "Ready",
          "Finishing saves your choices before it starts any selected downloads. Skip saves your choices and downloads nothing."
        )

    def next: Step = Step.values.lift(ordinal + 1).getOrElse(this)
    def back: Step = Step.values.lift(ordinal - 1).getOrElse(this)

  def fields(page: Page, step: Step): Vector[Field] = step match
    case Step.Papers => Sections.in(page, SettingsSection.Finders).flatMap(_.fields)
    case Step.Maps   =>
      page.sections
        .flatMap(_.fields)
        .filter(field =>
          field.section == Field
            .Section("basemap") || Sidebar.written(field.key).startsWith("histmersion.ui.map-start.")
        )
    case Step.Background =>
      Sections.in(page, SettingsSection.Data).flatMap(_.fields).filterNot(_.section == Field.Section("basemap"))
    case Step.Agents               => Sections.in(page, SettingsSection.Agents).flatMap(_.fields)
    case Step.Calibre              => Sections.in(page, SettingsSection.Calibre).flatMap(_.fields)
    case Step.Welcome | Step.Ready => Vector.empty

  def completed(draft: Draft): Draft = draft.set(Field.Key("histmersion.setup.completed"), Some(Draft.Text("true")))

  def selected(current: Vector[Download], download: Download, on: Boolean): Vector[Download] =
    if on then (current :+ download).distinct else current.filterNot(_ == download)

  def recommended(download: Download): Boolean = download match
    case Download.Map(_) | Download.Bundled => true
    case Download.Events(provider)          => provider == Event.Provider("gvp") || provider == Event.Provider("noaa")
    case Download.Places(_) | Download.Periods | Download.Presets | Download.Pictures(_) => false

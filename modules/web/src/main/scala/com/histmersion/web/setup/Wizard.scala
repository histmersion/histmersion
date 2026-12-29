package com.histmersion
package web.setup

import api.basemap.Basemap
import api.catalogue.events.Event
import api.catalogue.gazetteer.Gazetteer
import api.data.storage.{StorageOperations, StorageReport}
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.media.imports.MediaImport
import api.plugins.{PluginsOperations, PluginsReport}
import api.settings.{Change, Field, Page, SettingsOperations, Write, Written}
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.map.{Camera, JsValue}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.settings.{DataPage, Download, Downloads, Draft, SettingControl, Settings, StartPlace}
import web.shell.{Route, SettingsSection}

import com.raquo.laminar.api.L.*
import hearth.kindlings.optics.syntax.*

import java.util.Locale

final class Wizard(
    transport: Fetcher,
    downloads: Downloads,
    go: Route => Unit,
    camera: Signal[Option[Camera]]
):
  def element(held: Entitlements, config: UiConfig): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { readable =>
      held.allowed[Permission.SettingsWrite].fold(Sidebar.refused) { writable =>
        given Allowed[Permission.SettingsRead] = readable
        given Allowed[Permission.SettingsWrite] = writable
        val read = Request.of(SettingsOperations, SettingsOperations.Read, transport)
        val save = Request.of(SettingsOperations, SettingsOperations.Save, transport)
        val listed = Request.of(PluginsOperations, PluginsOperations.List, transport)
        val storage = Request.of(StorageOperations, StorageOperations.Read, transport)
        val page = Var(Option.empty[Page])
        val plugins = Var(Vector.empty[PluginsReport.Entry])
        val step = Var(Wizard.Step.Welcome)
        val before = Var(Wizard.Choices.none)
        val choices = Var(Wizard.Choices.none)
        val start = Var(StartPlace.anatolia)
        val pending = Var(Option.empty[Wizard.Finish])
        val finished = Var(Option.empty[Wizard.Finish])
        val busy = save.state.map(Sidebar.busy)
        def finish(mode: Wizard.Finish): Unit =
          page.now().foreach { described =>
            pending.set(Some(mode))
            save.run(
              Write(
                Wizard.changes(
                  chosen = choices.now(),
                  before = before.now(),
                  start = start.now(),
                  startBefore = StartPlace.of(described)
                ),
                Some(described.version),
                Write.LiteralConsent(literal = false),
                Write.Reload(literal = true)
              )
            )
          }
        div(
          Classes.of(Class.SetupPage),
          read.state --> {
            case Loaded.Ready(answer) =>
              page.set(Some(answer))
              val found = Wizard.Choices.of(answer, plugins.now())
              before.set(found)
              choices.set(found)
              start.set(StartPlace.of(answer))
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          },
          listed.state --> {
            case Loaded.Ready(answer) =>
              val finders = answer.plugins.filter(Settings.finder)
              plugins.set(finders)
              before.update(_.found(finders))
              choices.update(_.found(finders))
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          },
          save.state --> {
            case Loaded.Ready(_) =>
              finished.set(pending.now())
              step.set(Wizard.Step.Ready)
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          },
          div(
            Classes.of(Class.SetupFrame),
            asideTag(
              Classes.of(Class.SetupAside),
              div(
                Classes.of(Class.SetupBrand),
                span(Classes.of(Class.BrandMark), aria.hidden := true, "H"),
                "Set up Histmersion"
              ),
              ol(
                Classes.of(Class.SetupSteps),
                aria.label := "Setup steps",
                Wizard.Step.values.toVector.map(each =>
                  li(
                    Classes.of(Class.SetupStep),
                    Classes.when(step.signal.map(_ == each), Class.IsCurrent),
                    Classes.when(step.signal.map(_.ordinal > each.ordinal), Class.IsDone),
                    aria.current <-- step.signal.map(shown => if shown == each then "step" else "false"),
                    span(
                      Classes.of(Class.SetupN),
                      aria.hidden := true,
                      child.text <-- step.signal
                        .map(shown => if shown.ordinal > each.ordinal then "✓" else (each.ordinal + 1).toString)
                    ),
                    span(each.label),
                    Option.when(each.optional)(span(Classes.of(Class.SetupOptional), " optional"))
                  )
                )
              ),
              p(
                Classes.of(Class.Muted, Class.SetupNote),
                "Everything you choose here can be changed later in Settings. Nothing is downloaded until you finish."
              ),
              p(
                Classes.of(Class.SetupLeave),
                a(Route.followed(Route.Settings(SettingsSection.General), go), "Leave the setup without saving")
              )
            ),
            mainTag(
              Classes.of(Class.SetupMain),
              child <-- page.signal.combineWith(step.signal, finished.signal).map {
                case (None, _, _)                        => p(Classes.of(Class.Muted), "Loading…")
                case (Some(described), shown, completed) =>
                  div(
                    div(Classes.of(Class.Muted), s"Step ${shown.ordinal + 1} of ${Wizard.Step.values.length}"),
                    h1(Classes.of(Class.SetupTitle), shown.title),
                    body(shown, described, choices, start, storage, completed, held, config)
                  )
              },
              child.maybe <-- save.state.map {
                case Loaded.Idle | Loaded.Ready(_)                                                               => None
                case unsettled @ (Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_)) =>
                  Some(
                    p(
                      Classes.of(Sidebar.statusClasses(unsettled)*),
                      role := "status",
                      Sidebar.line[Written](_ => "")(unsettled)
                    )
                  )
              },
              div(
                Classes.of(Class.SetupBar),
                button(
                  typ := "button",
                  Classes.of(Class.Btn),
                  "Back",
                  disabled <-- step.signal
                    .combineWith(finished.signal, busy)
                    .map((shown, done, writing) => shown == Wizard.Step.Welcome || done.isDefined || writing),
                  onClick --> (_ => step.update(_.back))
                ),
                child <-- finished.signal.map {
                  case Some(_) => emptyNode
                  case None    =>
                    button(
                      typ := "button",
                      Classes.of(Class.Btn, Class.BtnBare),
                      "Skip the rest, use the defaults",
                      title := "Saves what you chose so far; downloads nothing",
                      disabled <-- busy,
                      onClick --> (_ => finish(Wizard.Finish.Defaults))
                    )
                },
                child <-- step.signal.combineWith(finished.signal).map {
                  case (_, Some(_)) =>
                    button(
                      typ := "button",
                      Classes.of(Class.Btn, Class.BtnPrimary, Class.SetupContinue),
                      "Open the map",
                      onClick --> (_ => go(Route.Explore))
                    )
                  case (Wizard.Step.Ready, None) =>
                    button(
                      typ := "button",
                      Classes.of(Class.Btn, Class.BtnPrimary, Class.SetupContinue),
                      child.text <-- busy
                        .map(writing => if writing then "Saving…" else "Finish and start the downloads"),
                      disabled <-- busy,
                      onClick --> (_ => finish(Wizard.Finish.Downloads))
                    )
                  case (shown, None) =>
                    button(
                      typ := "button",
                      Classes.of(Class.Btn, Class.BtnPrimary, Class.SetupContinue),
                      "Continue",
                      onClick --> (_ => step.set(shown.next))
                    )
                }
              )
            )
          ),
          onMountCallback { _ =>
            listed.run(())
            read.run(None)
          }
        )
      }
    }

  private def body(
      shown: Wizard.Step,
      described: Page,
      choices: Var[Wizard.Choices],
      start: Var[StartPlace],
      storage: Request[Unit, StorageReport],
      completed: Option[Wizard.Finish],
      held: Entitlements,
      config: UiConfig
  ): HtmlElement = shown match
    case Wizard.Step.Welcome =>
      div(
        Classes.of(Class.SetupText),
        p(
          "Histmersion keeps a library of papers and books on history and myth, and shows what they say on a map " +
            "and a timeline. This takes a few minutes: how to find free copies of papers, which maps to keep on this " +
            "computer, and — if you want them — research agents and your Calibre library."
        ),
        p("The safe choice is already made at every step. You can stop at any time with “Skip the rest”.")
      )
    case Wizard.Step.Papers =>
      div(
        Classes.of(Class.SetupText),
        p(
          "When you add a paper by its DOI, Histmersion looks for a free, legal copy: the open-access indexes and " +
            "archives below. Crossref, OpenAlex and Unpaywall ask for an e-mail address so that they can write if " +
            "something goes wrong; Histmersion sends it to those three only, and to nothing else."
        ),
        div(
          Classes.of(Class.FormField),
          label(
            "Your e-mail address (optional)",
            input(
              typ := "email",
              Classes.of(Class.Field, Class.SetupField),
              placeholder := "you@example.org",
              controlled(
                value <-- choices.signal.map(_.email.toList.mkString),
                onInput.mapToValue --> (typed => choices.update(_.modify(_.email).setTo(Wizard.entered(typed))))
              )
            )
          )
        ),
        fieldSet(
          Classes.of(Class.SetupGroup, Class.SetupGroupGrid),
          legend("Where to look"),
          children <-- choices.signal
            .map(_.finders.keys.toVector.sorted)
            .distinct
            .map(
              _.map(id =>
                check(
                  SettingControl.pluginName(id),
                  None,
                  choices.signal.map(_.finders.getOrElse(id, true)),
                  on => choices.update(_.modify(_.finders).using(_.updated(id, on)))
                )
              )
            )
        )
      )
    case Wizard.Step.Maps =>
      val areas = Wizard.areas(described)
      div(
        Classes.of(Class.SetupText),
        p(
          "Histmersion draws its maps from files on this computer, so they work offline and nobody sees which places " +
            "you look at. Choose how much of the world to keep."
        ),
        fieldSet(
          Classes.of(Class.SetupGroup),
          legend("Which area?"),
          (areas.map(area => (Option(area.bbox), area.label, Some(area.gigabytes))) :+
            (None, "No map download", None)).map((box, caption, size) =>
            label(
              Classes.of(Class.SetupOpt),
              Classes.when(choices.signal.map(_.area == box), Class.IsSelected),
              input(
                typ := "radio",
                nameAttr := "setup-area",
                controlled(
                  checked <-- choices.signal.map(_.area == box),
                  onClick.mapTo(box) --> (chosen => choices.update(_.modify(_.area).setTo(chosen)))
                )
              ),
              span(strong(caption), span(Classes.of(Class.Muted), Wizard.areaNote(box))),
              span(Classes.of(Class.SetupSize), size.fold("Nothing")(Wizard.size))
            )
          ),
          p(
            Classes.of(Class.Muted),
            child.text <-- storage.state.map(
              _.shown.fold("")(report => s"Free on this disk: ${DataPage.human(DataPage.free(report))}")
            )
          )
        ),
        StartPlace.chooser(start, camera, held, transport, StartPlace.Legend.Shown),
        onMountCallback(_ => storage.run(()))
      )
    case Wizard.Step.Background =>
      div(
        Classes.of(Class.SetupText),
        p("Data that puts the sources in time and place. Each is downloaded once and can be updated later."),
        fieldSet(
          Classes.of(Class.SetupGroup),
          legend("What to download"),
          check(
            Wizard.boundaries,
            Some("Borders of states through time, and the periods of the timeline."),
            choices.signal.map(_.boundaries),
            on => choices.update(_.modify(_.boundaries).setTo(on))
          ),
          check(
            Wizard.events,
            Some("From the Smithsonian's Global Volcanism Program and NOAA's catalogues."),
            choices.signal.map(_.events),
            on => choices.update(_.modify(_.events).setTo(on))
          ),
          check(
            Wizard.pictures,
            Some("Pictures of the places on the map, each with its licence."),
            choices.signal.map(_.pictures),
            on => choices.update(_.modify(_.pictures).setTo(on))
          ),
          check(
            Wizard.morePlaces,
            Some("Several gigabytes; more modern places to search for."),
            choices.signal.map(_.morePlaces),
            on => choices.update(_.modify(_.morePlaces).setTo(on))
          )
        )
      )
    case Wizard.Step.Agents =>
      div(
        Classes.of(Class.SetupText),
        p(
          "Research agents read, enrich and write articles for you with an AI model. They are optional: everything " +
            "else works without them. Which model and which key they use is chosen later, in Settings › AI agents."
        ),
        check(
          "Run research agents on this server",
          Some("They start when the server is next restarted."),
          choices.signal.map(_.agents),
          on => choices.update(_.modify(_.agents).setTo(on))
        )
      )
    case Wizard.Step.Calibre =>
      div(
        Classes.of(Class.SetupText),
        p(
          "If you keep books and papers in Calibre, Histmersion can read their originals from your library and add " +
            "the papers it finds to it. Optional; leave it empty if you do not use Calibre."
        ),
        div(
          Classes.of(Class.FormField),
          label(
            "Your Calibre library folder",
            input(
              typ := "text",
              Classes.of(Class.Field, Class.SetupField),
              placeholder := "~/Calibre Library",
              controlled(
                value <-- choices.signal.map(_.calibre.toList.mkString),
                onInput.mapToValue --> (typed => choices.update(_.modify(_.calibre).setTo(Wizard.entered(typed))))
              )
            )
          )
        )
      )
    case Wizard.Step.Ready =>
      completed match
        case Some(mode) =>
          div(
            Classes.of(Class.SetupText),
            p("Saved. Histmersion is set up."),
            if mode == Wizard.Finish.Downloads then
              val wanted = Wizard.downloads(choices.now()).filter(_.permitted(held))
              if wanted.isEmpty then p("Nothing is downloading.")
              else
                ul(
                  Classes.of(Class.SetupSummary),
                  wanted.map(download => li(download.launch(held, transport, downloads, Download.Launch.Automatic)))
                )
            else p("Nothing is downloading."),
            downloads.element(held, config),
            p(
              "Follow the downloads, and change any of this, in ",
              a(Route.followed(Route.Settings(SettingsSection.Data), go), "Settings › Data and downloads"),
              "."
            )
          )
        case None =>
          div(
            Classes.of(Class.SetupText),
            p("Finishing saves these choices in the settings file and starts the downloads:"),
            child <-- choices.signal.map(chosen =>
              ul(
                Classes.of(Class.SetupSummary),
                Wizard.summary(chosen, Wizard.areas(described)).map(line => li(line))
              )
            )
          )

  private def check(caption: String, detail: Option[String], on: Signal[Boolean], set: Boolean => Unit): HtmlElement =
    label(
      Classes.of(Class.SetupOpt),
      input(typ := "checkbox", controlled(checked <-- on, onClick.mapToChecked --> (chosen => set(chosen)))),
      span(strong(caption), detail.map(text => span(Classes.of(Class.Muted), text)))
    )

object Wizard:
  enum Finish derives CanEqual:
    case Defaults, Downloads

  enum Step(val label: String) derives CanEqual:
    case Welcome extends Step("Welcome")
    case Papers extends Step("Finding open papers")
    case Maps extends Step("Maps")
    case Background extends Step("Background data")
    case Agents extends Step("Research agents")
    case Calibre extends Step("Calibre library")
    case Ready extends Step("Ready")

    def title: String = if this == Welcome then "Welcome to Histmersion" else label
    def optional: Boolean = this == Agents || this == Calibre
    def next: Step = Step.values.lift(ordinal + 1).getOrElse(this)
    def back: Step = Step.values.lift(ordinal - 1).getOrElse(this)

  final case class Area(label: String, bbox: String, gigabytes: Double)

  final case class Choices(
      email: Option[String],
      finders: Map[String, Boolean],
      area: Option[String],
      boundaries: Boolean,
      events: Boolean,
      pictures: Boolean,
      morePlaces: Boolean,
      agents: Boolean,
      calibre: Option[String]
  ):
    def found(plugins: Vector[PluginsReport.Entry]): Choices =
      this
        .modify(_.finders)
        .setTo(
          plugins
            .map(plugin => text(plugin.id) -> (plugin.enabled == PluginsReport.Enabled(literal = true)))
            .toMap
        )

  object Choices:
    def none: Choices = Choices(
      email = None,
      finders = Map.empty,
      area = Some("world"),
      boundaries = true,
      events = true,
      pictures = false,
      morePlaces = false,
      agents = false,
      calibre = None
    )

    def of(page: Page, plugins: Vector[PluginsReport.Entry]): Choices =
      def leaf(key: String): Option[String] =
        page.sections
          .flatMap(_.fields)
          .find(field => text(field.key) == s"histmersion.$key")
          .flatMap(field => field.effective.orElse(field.default))
          .map(value => text(Draft.Text.rendered(value)))
      none
        .modify(_.email)
        .setTo(leaf("acquire.contact-email").flatMap(entered))
        .modify(_.area)
        .setTo(Some(leaf("basemap.bbox").filter(_.trim.nonEmpty).getOrElse("world")))
        .modify(_.agents)
        .setTo(leaf("agents.enabled").contains("true"))
        .modify(_.calibre)
        .setTo(leaf("cli.calibre.library-dir").flatMap(entered))
        .found(plugins)

  def boundaries: String = "Historical boundaries, regions and named periods"
  def events: String = "Volcanic eruptions, earthquakes and tsunamis"
  def pictures: String = "Pictures of places from Wikidata and Wikimedia Commons"
  def morePlaces: String = "More place names (GeoNames and Wikidata)"

  def areas(page: Page): Vector[Area] =
    page.sections
      .flatMap(_.fields)
      .find(field => text(field.key) == "histmersion.basemap.setup-areas")
      .flatMap(field => field.effective.orElse(field.default))
      .toVector
      .flatMap(value => JsValue.parsed(text(value)).elements.flatMap(_.asText))
      .flatMap(area)

  def area(written: String): Option[Area] = written.split('|').toVector match
    case Vector(caption, bbox, size) =>
      size.trim.toDoubleOption.map(gigabytes => Area(label = caption.trim, bbox = bbox.trim, gigabytes = gigabytes))
    case _ => None

  def size(gigabytes: Double): String = String.format(Locale.ROOT, "%.1f GB", Double.box(gigabytes))

  def areaNote(box: Option[String]): String = box match
    case None                               => "Coastlines only. You can download later."
    case Some(bbox) if bbox.trim == "world" => "Recommended. Sites and events from every continent appear on the map."
    case Some(_)                            => "Smaller. Elsewhere the map shows coastlines only."

  def changes(chosen: Choices, before: Choices, start: StartPlace, startBefore: StartPlace): Vector[Change] =
    def change(key: String, value: Draft.Text): Option[Change] =
      Settings
        .parsed[Field.Key](s"histmersion.$key")
        .map(parsed => Change(parsed, Some(Change.Value.lift.carried(value))))
    def typed(value: String): Draft.Text = Draft.Text.entered(value)
    val finders = chosen.finders.toVector
      .sortBy(_._1)
      .collect {
        case (id, on) if !before.finders.get(id).contains(on) => change(s"plugins.$id.enabled", Draft.Text.flag(on))
      }
      .flatten
    def written(now: Option[String], earlier: Option[String], key: String): Option[Change] =
      now.map(_.trim).filter(_ != earlier.map(_.trim).mkString).flatMap(value => change(key, typed(value)))
    Vector(
      written(now = chosen.email, earlier = before.email, key = "acquire.contact-email"),
      chosen.area.filter(area => !before.area.contains(area)).flatMap(area => change("basemap.bbox", typed(area))),
      Option.when(chosen.agents != before.agents)(change("agents.enabled", Draft.Text.flag(chosen.agents))).flatten,
      written(now = chosen.calibre, earlier = before.calibre, key = "cli.calibre.library-dir")
    ).flatten ++ finders ++ (if start == startBefore then Vector.empty else start.changes) ++
      change("setup.completed", Draft.Text.flag(on = true)).toVector

  def entered(typed: String): Option[String] = Some(typed).filter(_.trim.nonEmpty)

  def downloads(chosen: Choices): Vector[Download] =
    chosen.area.flatMap(area => Settings.parsed[Basemap.Status.Bbox](area)).map(Download.Area(_)).toVector ++
      Option.when(chosen.boundaries)(Download.Bundled).toVector ++
      (if chosen.events then Vector(Download.Events(Event.Provider("gvp")), Download.Events(Event.Provider("noaa")))
       else Vector.empty) ++
      Option.when(chosen.pictures)(Download.Pictures(MediaImport.Provider("wikidata"))).toVector ++
      (if chosen.morePlaces then
         Vector(Download.Places(Gazetteer.Source("geonames")), Download.Places(Gazetteer.Source("wikidata")))
       else Vector.empty)

  def summary(chosen: Choices, areas: Vector[Area]): Vector[String] =
    val map =
      chosen.area.map(box => s"The background map (about ${size(areas.find(_.bbox == box).fold(0.0)(_.gigabytes))})")
    val lines = map.toVector ++ Option.when(chosen.boundaries)(boundaries).toVector ++
      Option.when(chosen.events)(events).toVector ++ Option.when(chosen.pictures)(pictures).toVector ++
      Option.when(chosen.morePlaces)(morePlaces).toVector
    if lines.isEmpty then Vector("Nothing to download.") else lines

  private def text[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

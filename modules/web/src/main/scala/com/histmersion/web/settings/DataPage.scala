package com.histmersion
package web.settings

import api.basemap.{Basemap, BasemapOperations}
import api.catalogue.events.{Event, EventCataloguesOperations, EventsOperations}
import api.catalogue.gazetteer.{Gazetteer, GazetteerOperations}
import api.data.diagnostics.{AboutOperations, AboutView}
import api.data.storage.{StorageOperations, StorageReport}
import api.jobs.{JobInfo, JobPage, JobsOperations}
import api.kernel.contribution.PluginStanding
import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.media.imports.{ImportOperations, MediaImport}
import api.settings.instance.UiConfig
import kernel.Newtype
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.explore.Delay
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.math.{log, min, pow, round}

final class DataPage(transport: Fetcher):
  def element(held: Entitlements, config: UiConfig): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { readable =>
      given Allowed[Permission.SettingsRead] = readable
      val said = Var(Option.empty[Either[String, String]])
      val jobs = Var(Vector.empty[JobInfo])
      val about = Request.of(AboutOperations, AboutOperations.Read, transport)
      val storage = Request.of(StorageOperations, StorageOperations.Read, transport)
      val running = Request.of(JobsOperations, JobsOperations.Page, transport)
      val queued = Request.of(JobsOperations, JobsOperations.Page, transport)
      val paused = Request.of(JobsOperations, JobsOperations.Page, transport)
      def refresh(): Unit =
        running.run(DataPage.asked(JobInfo.Status.Running))
        queued.run(DataPage.asked(JobInfo.Status.Queued))
        paused.run(DataPage.asked(JobInfo.Status.Paused))
      val refreshes = EventBus[Unit]()
      val starter = DataPage.Starter(said, refreshes)
      div(
        Classes.of(Class.SettingsSection),
        refreshes.events --> (_ => refresh()),
        running.state
          .combineWith(queued.state, paused.state)
          .map((a, b, c) => Vector(a, b, c).flatMap(_.shown.toVector.flatMap(_.jobs)).filter(DataPage.downloading)) -->
          jobs.writer,
        div(
          Classes.of(Class.DataHead),
          p(
            Classes.of(Class.SettingsLead),
            "Reference data Histmersion keeps on this computer. Everything here can also be done from the command line."
          ),
          child <-- storage.state.map(_.shown.fold[HtmlElement](span())(DataPage.disk))
        ),
        Option.when(held.allowed[Permission.SettingsWrite].isEmpty)(
          div(Classes.of(Class.PaneNote), "A key that may change settings is needed to download or remove data.")
        ),
        child <-- said.signal.map {
          case None              => emptyNode
          case Some(Left(why))   => p(Classes.of(Class.Status, Class.StatusFailed), why)
          case Some(Right(line)) => p(Classes.of(Class.SettingsSavedLine), role := "status", line)
        },
        DataPage.card("Downloading now", downloading(jobs.signal, held, refresh)),
        DataPage.card(
          "Maps",
          div(
            maps(held, starter),
            detailsTag(
              Classes.of(Class.DataMore),
              summaryTag("Choose the area, the depth and detailed relief"),
              MapRegions(transport).element(held, config)
            )
          )
        ),
        DataPage.card("Places, periods and events", places(held, starter, about.state)),
        DataPage.card("Pictures of places and objects", pictures(held, starter)),
        Delay.ticking(Delay.configured(config.jobPollMs)) --> (_ => if jobs.now().nonEmpty then refresh()),
        onMountCallback { _ =>
          about.run(())
          storage.run(())
          refresh()
        }
      )
    }

  private def downloading(jobs: Signal[Vector[JobInfo]], held: Entitlements, refresh: () => Unit)(using
      Allowed[Permission.SettingsRead]
  ): HtmlElement =
    div(
      Classes.of(Class.DownloadJobs),
      child <-- jobs.map { current =>
        if current.isEmpty then p(Classes.of(Class.Muted, Class.DownloadJobsNone), "Nothing is downloading now.")
        else
          ul(
            Classes.of(Class.ActivityList),
            current.map(job =>
              li(
                Classes.of(Class.ActivityRow),
                span(Downloads.line(job)),
                held.allowed[Permission.SettingsWrite].fold(emptyNode) { writable =>
                  given Allowed[Permission.SettingsWrite] = writable
                  controls(job, refresh)
                }
              )
            )
          )
      }
    )

  private def controls(job: JobInfo, refresh: () => Unit)(using Allowed[Permission.SettingsWrite]): HtmlElement =
    val pause = Request.of(JobsOperations, JobsOperations.Pause, transport)
    val resume = Request.of(JobsOperations, JobsOperations.Resume, transport)
    val cancel = Request.of(JobsOperations, JobsOperations.Cancel, transport)
    div(
      Classes.of(Class.Toolbar),
      pause.state
        .combineWith(resume.state, cancel.state)
        .map((a, b, c) => Vector(a, b, c).exists(_.shown.isDefined)) --> (done => if done then refresh()),
      if job.status == JobInfo.Status.Paused then
        button(typ := "button", Classes.of(Class.Btn, Class.BtnSm), "Resume", onClick --> (_ => resume.run(job.id)))
      else button(typ := "button", Classes.of(Class.Btn, Class.BtnSm), "Pause", onClick --> (_ => pause.run(job.id))),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnSm, Class.BtnGhost),
        "Cancel",
        onClick --> (_ => cancel.run(job.id))
      )
    )

  private def maps(held: Entitlements, starter: DataPage.Starter): HtmlElement =
    held.allowed[Permission.InstanceRead].fold(Sidebar.refused) { readable =>
      given Allowed[Permission.InstanceRead] = readable
      val status = Request.of(BasemapOperations, BasemapOperations.Status, transport)
      div(
        child <-- status.state.map {
          case Loaded.Idle | Loaded.Loading(None) => p(Classes.of(Class.Muted), "Loading…")
          case loaded @ (Loaded.Loading(Some(_)) | Loaded.Ready(_) | Loaded.Failed(_) | Loaded.Garbled |
              Loaded.Unreachable(_)) =>
            loaded.shown.fold[HtmlElement](
              p(Classes.of(Class.Status, Class.StatusFailed), Sidebar.line[Basemap.Status](_ => "")(loaded))
            )(found => div(mapRows(found, held, starter, () => status.run(()))))
        },
        onMountCallback(_ => status.run(()))
      )
    }

  private def mapRows(
      found: Basemap.Status,
      held: Entitlements,
      starter: DataPage.Starter,
      reread: () => Unit
  ): Vector[HtmlElement] =
    val main = found.layers.filter(layer => Set("vector", "terrain", "labels")(DataPage.text(layer.layer)))
    val sea = found.layers.filter(layer => DataPage.text(layer.layer) == "bathymetry")
    val area = if DataPage.text(found.bbox).trim.equalsIgnoreCase("world") then "the whole world"
    else DataPage.text(found.bbox)
    val mainThere = DataPage.present(main)
    val seaThere = DataPage.present(sea)
    def fetch(label: String, layer: Basemap.LayerWire, dry: Basemap.DryRun, primary: Boolean): HtmlElement =
      held.allowed[Permission.SettingsWrite].fold[HtmlElement](span()) { writable =>
        given Allowed[Permission.SettingsWrite] = writable
        starter.action(
          label,
          Request.of(BasemapOperations, BasemapOperations.Fetch, transport),
          Basemap.FetchQuery(
            layer,
            maxZoom = None,
            terrainMaxZoom = None,
            None,
            dry,
            Basemap.KeepAll.Trim,
            None
          ),
          primary
        )
      }
    Vector(
      DataPage.row(
        s"Background map — $area",
        Some(
          "Terrain, coastlines, rivers and physical names, for use offline" +
            (if mainThere then s" · ${DataPage.size(main)}" else "")
        ),
        DataPage.state(mainThere, if mainThere then s"Installed${DataPage.when(main)}" else "Not downloaded"),
        fetch("Check for update", Basemap.LayerWire("all"), Basemap.DryRun.DryRun, primary = false),
        fetch(
          if mainThere then "Update" else "Download",
          Basemap.LayerWire("all"),
          Basemap.DryRun.Apply,
          primary = !mainThere
        ),
        if mainThere then removing(held, reread) else span()
      ),
      DataPage.row(
        "Sea depth",
        Some(
          "The sea floor's depth, coloured on the Physical map" + (if seaThere then s" · ${DataPage.size(sea)}" else "")
        ),
        DataPage.state(seaThere, if seaThere then s"Installed${DataPage.when(sea)}" else "Not downloaded"),
        fetch(
          if seaThere then "Update" else "Download",
          Basemap.LayerWire("bathymetry"),
          Basemap.DryRun.Apply,
          primary = false
        )
      )
    )

  private def removing(held: Entitlements, reread: () => Unit): HtmlElement =
    held.allowed[Permission.SettingsWrite].fold[HtmlElement](span()) { writable =>
      given Allowed[Permission.SettingsWrite] = writable
      val sure = Var(false)
      val remove = Request.of(BasemapOperations, BasemapOperations.Remove, transport)
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnGhost),
        remove.state --> {
          case Loaded.Ready(_) =>
            sure.set(false)
            reread()
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        },
        child.text <-- sure.signal.map(asking => if asking then "Remove — sure?" else "Remove"),
        disabled <-- remove.state.map(Sidebar.busy),
        onClick --> (_ =>
          if sure.now() then remove.run(Basemap.RemoveQuery(Basemap.LayerWire("all"), None, Basemap.Cache.Keep))
          else sure.set(true)
        )
      )
    }

  private def places(
      held: Entitlements,
      starter: DataPage.Starter,
      about: Signal[Loaded[AboutView.About]]
  ): HtmlElement =
    held.allowed[Permission.CatalogueRead].fold(Sidebar.refused) { readable =>
      given Allowed[Permission.CatalogueRead] = readable
      val sources = Request.of(GazetteerOperations, GazetteerOperations.Sources, transport)
      val catalogues = Request.of(EventCataloguesOperations, EventCataloguesOperations.List, transport)
      val writing = held.allowed[Permission.CatalogueWrite]
      div(
        child <-- about.map(_.shown.flatMap(_.counts)).map { counts =>
          val installed = counts.exists(found => DataPage.text(found.places).toLongOption.exists(_ > 0))
          DataPage.row(
            "Ancient places, regions and named periods",
            Some(
              "Pleiades, the historical boundaries and the named periods (PeriodO)" + counts
                .fold("")(found =>
                  s" · ${DataPage.text(found.places)} places · ${DataPage.text(found.periods)} periods"
                )
            ),
            DataPage
              .state(installed, if counts.isEmpty then "" else if installed then "Installed" else "Not loaded yet"),
            writing.fold[HtmlElement](span()) { writable =>
              given Allowed[Permission.CatalogueWrite] = writable
              starter.action(
                "Update now",
                Request.of(GazetteerOperations, GazetteerOperations.Init, transport),
                Some(Gazetteer.Fetch(literal = true)),
                primary = false
              )
            }
          )
        },
        children <-- sources.state.map(
          _.shown.toVector.flatten.filter(source => DataPage.text(source.kind) != "lpf").map { source =>
            val loaded = source.importedAt.isDefined
            DataPage.row(
              DataPage.text(source.title),
              Some(
                (source.licence.map(DataPage.text(_)).toVector ++
                  source.places.map(count => s"${DataPage.text(count)} places").toVector).mkString(" · ")
              ),
              DataPage.state(
                loaded,
                source.importedAt.fold("Not loaded")(at => s"Loaded ${DataPage.text(at).take(10)}")
              ),
              writing.fold[HtmlElement](span()) { writable =>
                given Allowed[Permission.CatalogueWrite] = writable
                starter.action(
                  if loaded then "Update now" else "Load",
                  Request.of(GazetteerOperations, GazetteerOperations.Fetch, transport),
                  (Gazetteer.Source.lift.carried(source.key), None),
                  primary = false
                )
              }
            )
          }
        ),
        children <-- catalogues.state.map(_.shown.toVector.flatten.map { catalogue =>
          DataPage.row(
            DataPage.text(catalogue.title),
            Some(DataPage.text(catalogue.licence)),
            span(Classes.of(Class.DataState)),
            catalogue.standing match
              case PluginStanding.Installed(_) =>
                writing.fold[HtmlElement](span()) { writable =>
                  given Allowed[Permission.CatalogueWrite] = writable
                  starter.action(
                    "Update now",
                    Request.of(EventsOperations, EventsOperations.Import, transport),
                    Event.ImportRequest(
                      Event.Provider.lift.carried(catalogue.id),
                      Event.DryRun(literal = false),
                      limit = None,
                      bbox = None,
                      from = None,
                      to = None,
                      None,
                      None,
                      Event.Refresh(literal = false)
                    ),
                    primary = false
                  )
                }
              case PluginStanding.Known(_) | PluginStanding.NotInstalled => span()
          )
        }),
        onMountCallback { _ =>
          sources.run(())
          catalogues.run(())
        }
      )
    }

  private def pictures(held: Entitlements, starter: DataPage.Starter): HtmlElement =
    held.allowed[Permission.MediaRead].fold(Sidebar.refused) { readable =>
      given Allowed[Permission.MediaRead] = readable
      val providers = Request.of(ImportOperations, ImportOperations.Providers, transport)
      div(
        children <-- providers.state.map(_.shown.toVector.flatten.map { provider =>
          val on = provider.standing match
            case PluginStanding.Installed(_)                           => true
            case PluginStanding.Known(_) | PluginStanding.NotInstalled => false
          DataPage.row(
            DataPage.text(provider.title),
            Some(DataPage.text(provider.description)),
            DataPage.state(on, if on then "" else "Turned off: see Plugins and Keys"),
            if !on then span()
            else
              held.allowed[Permission.MediaWrite].fold[HtmlElement](span()) { writable =>
                given Allowed[Permission.MediaWrite] = writable
                starter.action(
                  "Fetch new pictures",
                  Request.of(ImportOperations, ImportOperations.Start, transport),
                  MediaImport.Request(
                    Some(provider.name),
                    Some(MediaImport.DryRun(literal = false)),
                    None,
                    place = None,
                    event = None,
                    None
                  ),
                  primary = false
                )
              }
          )
        }),
        onMountCallback(_ => providers.run(()))
      )
    }

object DataPage:
  final class Starter(said: Var[Option[Either[String, String]]], refreshes: EventBus[Unit]):
    def action[I](label: String, request: Request[I, JobInfo], asked: I, primary: Boolean): HtmlElement =
      button(
        typ := "button",
        Classes.of((Vector(Class.Btn) ++ Option.when(primary)(Class.BtnPrimary))*),
        label,
        disabled <-- request.state.map(Sidebar.busy),
        request.state --> {
          case Loaded.Ready(_) =>
            said.set(Some(Right(s"$label: started. It is listed under “Downloading now”.")))
            refreshes.emit(())
          case failed @ (Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_)) =>
            said.set(Some(Left(s"$label: ${Sidebar.line[JobInfo](_ => "")(failed)}")))
          case Loaded.Idle | Loaded.Loading(_) => ()
        },
        onClick --> (_ => request.run(asked))
      )

  type Percent = Percent.T
  object Percent extends Newtype[Int, Pure]:
    def of(share: Int): Percent = carry(share)

  def kinds: Set[String] = Set("basemap-fetch", "init", "places-fetch", "events-import", "media-import")

  def downloading(job: JobInfo): Boolean = kinds(text(job.kind)) && Downloads.active(job)

  def asked(status: JobInfo.Status): JobPage.Asked =
    JobPage.Asked(
      kind = None,
      status = Some(status),
      limit = Some(JobPage.Limit(50)),
      before = None,
      since = None,
      until = None,
      subject = None
    )

  def present(layers: Vector[Basemap.LayerInfo]): Boolean =
    layers.exists(_.present == Basemap.LayerInfo.Present.Present)

  def size(layers: Vector[Basemap.LayerInfo]): String =
    human(
      layers.filter(_.present == Basemap.LayerInfo.Present.Present).flatMap(layer => text(layer.bytes).toLongOption).sum
    )

  def when(layers: Vector[Basemap.LayerInfo]): String =
    layers.flatMap(_.fetchedAt).map(text(_)).maxOption.fold("")(at => s" · ${at.take(10)}")

  def human(count: Long): String =
    val units = Vector("kB", "MB", "GB", "TB")
    if count < 1000L then s"$count B"
    else
      val exponent = units.size.min((log(count.toDouble) / log(1000.0)).toInt)
      val scaled = count.toDouble / pow(1000.0, exponent.toDouble)
      String.format(Locale.ROOT, "%.1f %s", Double.box(scaled), units(exponent - 1))

  def share(used: Long, free: Long): Int =
    if used <= 0 then 0
    else if free <= 0 then 100
    else min(100, round(used.toDouble * 100 / free.toDouble).toInt)

  def used(report: StorageReport): Long =
    report.entries.filter(_.within.isEmpty).flatMap(_.bytes.flatMap(bytes => text(bytes).toLongOption)).sum

  def free(report: StorageReport): Long =
    report.volumes.flatMap(volume => text(volume.freeBytes).toLongOption).minOption.getOrElse(0L)

  def disk(report: StorageReport): HtmlElement =
    val total = used(report)
    val left = free(report)
    val percent = share(used = total, free = left)
    div(
      Classes.of(Class.DataDisk),
      div(
        Classes.of(Class.DataDiskLine),
        span("Disk used by Histmersion"),
        strong(
          if report.entries.isEmpty then
            if report.measuring == StorageReport.Measuring(literal = true) then "measuring…" else "unknown"
          else human(total)
        )
      ),
      div(
        Classes.of(Class.Meter),
        role := "progressbar",
        aria.label := s"$percent% of the free space on this disk",
        inContext(meter =>
          onMountCallback(_ => meter.ref.writeProperty(s"--${Token.MeterFill.name}", DataPage.Percent.of(percent)))
        ),
        i()
      ),
      div(
        Classes.of(Class.Muted),
        if report.volumes.isEmpty then "" else s"$percent% of the free space on this disk · ${human(left)} free"
      )
    )

  def card(title: String, body: HtmlElement): HtmlElement =
    sectionTag(
      Classes.of(Class.SettingsCard),
      aria.label := title,
      div(Classes.of(Class.SettingsCardHead), h2(Classes.of(Class.SettingsCardTitle), title)),
      div(Classes.of(Class.SettingsCardBody), body)
    )

  def row(title: String, detail: Option[String], state: HtmlElement, actions: HtmlElement*): HtmlElement =
    div(
      Classes.of(Class.DataRow),
      div(
        Classes.of(Class.DataWhat),
        strong(title),
        detail.filter(_.nonEmpty).map(text => div(Classes.of(Class.Muted), text))
      ),
      state,
      div(Classes.of(Class.DataActions), actions)
    )

  def state(on: Boolean, label: String): HtmlElement =
    span(Classes.of((Vector(Class.DataState) ++ Option.when(!on)(Class.DataStateOff))*), label)

  def text[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

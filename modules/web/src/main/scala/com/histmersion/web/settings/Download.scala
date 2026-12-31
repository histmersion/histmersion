package com.histmersion
package web.settings

import api.basemap.{Basemap, BasemapOperations}
import api.catalogue.events.{Event, EventsOperations}
import api.catalogue.gazetteer.{Gazetteer, GazetteerOperations}
import api.catalogue.periods.PeriodsOperations
import api.jobs.JobInfo
import api.kernel.operation.Permission
import api.media.imports.{ImportOperations, MediaImport}
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*

enum Download derives CanEqual:
  case Map(layer: Basemap.LayerWire)
  case Area(bbox: Basemap.Status.Bbox)
  case Bundled
  case Places(source: Gazetteer.Source)
  case Periods
  case Presets
  case Events(provider: Event.Provider)
  case Pictures(provider: MediaImport.Provider)

  def label: String = this match
    case Map(layer)         => s"Map: ${Sidebar.written(layer)}"
    case Area(_)            => "The background map"
    case Bundled            => "Boundaries and period presets"
    case Places(source)     => s"Places: ${Sidebar.written(source)}"
    case Periods            => "PeriodO periods"
    case Presets            => "Bundled period presets"
    case Events(provider)   => s"Events: ${Sidebar.written(provider)}"
    case Pictures(provider) => s"Pictures: ${Sidebar.written(provider)}"

  def permitted(held: Entitlements): Boolean = this match
    case Map(_) | Area(_)                                    => held.allowed[Permission.SettingsWrite].isDefined
    case Bundled | Places(_) | Periods | Presets | Events(_) => held.allowed[Permission.CatalogueWrite].isDefined
    case Pictures(_)                                         => held.allowed[Permission.MediaWrite].isDefined

  def launch(held: Entitlements, transport: Fetcher, downloads: Downloads, mode: Download.Launch): HtmlElement =
    this match
      case Map(layer) =>
        held.allowed[Permission.SettingsWrite].fold[HtmlElement](span()) { allowed =>
          given Allowed[Permission.SettingsWrite] = allowed
          val request = Request.of(BasemapOperations, BasemapOperations.Fetch, transport)
          Download.start(
            label,
            request,
            Basemap.FetchQuery(
              layer,
              maxZoom = None,
              terrainMaxZoom = None,
              None,
              Basemap.DryRun.Apply,
              Basemap.KeepAll.Trim,
              None
            ),
            downloads,
            mode
          )
        }
      case Area(bbox) =>
        held.allowed[Permission.SettingsWrite].fold[HtmlElement](span()) { allowed =>
          given Allowed[Permission.SettingsWrite] = allowed
          Download.start(
            label,
            Request.of(BasemapOperations, BasemapOperations.Fetch, transport),
            Basemap.FetchQuery(
              Basemap.LayerWire("all"),
              maxZoom = None,
              terrainMaxZoom = None,
              Some(bbox),
              Basemap.DryRun.Apply,
              Basemap.KeepAll.Trim,
              None
            ),
            downloads,
            mode
          )
        }
      case Bundled =>
        held.allowed[Permission.CatalogueWrite].fold[HtmlElement](span()) { allowed =>
          given Allowed[Permission.CatalogueWrite] = allowed
          Download.start(
            label,
            Request.of(GazetteerOperations, GazetteerOperations.Init, transport),
            Some(Gazetteer.Fetch(literal = true)),
            downloads,
            mode
          )
        }
      case Places(source) =>
        held.allowed[Permission.CatalogueWrite].fold[HtmlElement](span()) { allowed =>
          given Allowed[Permission.CatalogueWrite] = allowed
          Download.start(
            label,
            Request.of(GazetteerOperations, GazetteerOperations.Fetch, transport),
            (source, None),
            downloads,
            mode
          )
        }
      case Periods =>
        held.allowed[Permission.CatalogueWrite].fold[HtmlElement](span()) { allowed =>
          given Allowed[Permission.CatalogueWrite] = allowed
          val request = Request.of(PeriodsOperations, PeriodsOperations.Fetch, transport)
          val asked = (PeriodsOperations.Source.Periodo, Vector.empty[PeriodsOperations.Collection])
          div(
            Panels.action(label, request, () => asked)(answer =>
              s"Imported ${Sidebar.written(answer.periods)} periods."
            ),
            onMountCallback(_ => if mode == Download.Launch.Automatic then request.run(asked))
          )
        }
      case Presets =>
        held.allowed[Permission.CatalogueWrite].fold[HtmlElement](span()) { allowed =>
          given Allowed[Permission.CatalogueWrite] = allowed
          val request = Request.of(PeriodsOperations, PeriodsOperations.Seed, transport)
          div(
            Panels.action(label, request, () => None)(answer =>
              s"Imported ${Sidebar.written(answer.presets)} presets."
            ),
            onMountCallback(_ => if mode == Download.Launch.Automatic then request.run(None))
          )
        }
      case Events(provider) =>
        held.allowed[Permission.CatalogueWrite].fold[HtmlElement](span()) { allowed =>
          given Allowed[Permission.CatalogueWrite] = allowed
          Download.start(
            label,
            Request.of(EventsOperations, EventsOperations.Import, transport),
            Event.ImportRequest(
              provider,
              Event.DryRun(literal = false),
              limit = None,
              bbox = None,
              from = None,
              to = None,
              None,
              None,
              Event.Refresh(literal = false)
            ),
            downloads,
            mode
          )
        }
      case Pictures(provider) =>
        held.allowed[Permission.MediaWrite].fold[HtmlElement](span()) { allowed =>
          given Allowed[Permission.MediaWrite] = allowed
          Download.start(
            label,
            Request.of(ImportOperations, ImportOperations.Start, transport),
            MediaImport.Request(
              Some(provider),
              Some(MediaImport.DryRun(literal = false)),
              None,
              place = None,
              event = None,
              None
            ),
            downloads,
            mode
          )
        }

object Download:
  enum Launch derives CanEqual:
    case Manual, Automatic

  private def start[I](
      label: String,
      request: Request[I, JobInfo],
      asked: I,
      downloads: Downloads,
      mode: Launch
  ): HtmlElement =
    div(
      Panels.action(label, request, () => asked)(Downloads.line),
      request.state --> {
        case Loaded.Ready(job) => downloads.started(job)
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      onMountCallback(_ => if mode == Launch.Automatic then request.run(asked))
    )

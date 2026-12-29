package com.histmersion
package web.settings

import api.basemap.{Basemap, BasemapOperations}
import api.jobs.{JobInfo, JobsOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.explore.Delay
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*

import scala.annotation.tailrec

final class MapRegions(transport: Fetcher):
  def element(held: Entitlements, config: UiConfig): HtmlElement =
    held.allowed[Permission.InstanceRead].fold(Sidebar.refused) { readable =>
      given Allowed[Permission.InstanceRead] = readable
      val status = Request.of(BasemapOperations, BasemapOperations.Status, transport)
      val pick = Var(MapRegions.configured)
      val box = Var("")
      val content = Var(MapRegions.Content.Map)
      val depth = Var("")
      val problem = Var(Option.empty[String])
      div(
        Classes.of(Class.MapRegions),
        h3(Classes.of(Class.AboutTitle), "Map regions"),
        status.state --> {
          case Loaded.Ready(found) => if box.now().isEmpty then box.set(MapRegions.text(found.bbox))
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        },
        child <-- status.state.map(
          _.shown.fold[HtmlElement](p(Classes.of(Class.Muted), "Loading…"))(found =>
            downloaded(found, held, () => status.run(()))
          )
        ),
        held
          .allowed[Permission.SettingsWrite]
          .fold[HtmlElement](
            div(Classes.of(Class.PaneNote), "A key that may change settings is needed to download map regions.")
          )(writable =>
            held
              .allowed[Permission.SettingsRead]
              .fold[HtmlElement](span())(jobs =>
                form(
                  status = status,
                  pick = pick,
                  box = box,
                  content = content,
                  depth = depth,
                  problem = problem,
                  config = config
                )(using writable, jobs)
              )
          ),
        onMountCallback(_ => status.run(()))
      )
    }

  private def form(
      status: Request[Unit, Basemap.Status],
      pick: Var[String],
      box: Var[String],
      content: Var[MapRegions.Content],
      depth: Var[String],
      problem: Var[Option[String]],
      config: UiConfig
  )(using Allowed[Permission.SettingsWrite], Allowed[Permission.SettingsRead]): HtmlElement =
    val fetch = Request.of(BasemapOperations, BasemapOperations.Fetch, transport)
    val follow = Request.of(JobsOperations, JobsOperations.Show, transport)
    val job = Var(Option.empty[JobInfo])
    val picked = EventBus[String]()
    val asked = Var(Option.empty[Basemap.FetchQuery])
    val checked = Var(Option.empty[Basemap.FetchQuery])
    def current(dry: Basemap.DryRun): Either[String, Basemap.FetchQuery] =
      MapRegions.query(
        box = box.now(),
        content = content.now(),
        named = MapRegions.named(pick.now()),
        depth = depth.now(),
        dry = dry
      )
    def start(dry: Basemap.DryRun): Unit = current(dry) match
      case Left(why)    => problem.set(Some(why))
      case Right(query) =>
        problem.set(None)
        asked.set(Some(query))
        fetch.run(query)
    val running = job.signal.map(_.exists(found => !MapRegions.finished(found)))
    div(
      fetch.state --> {
        case Loaded.Ready(started)                                                => job.set(Some(started))
        case failed @ (Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_)) =>
          problem.set(Some(Sidebar.line[JobInfo](_ => "")(failed)))
        case Loaded.Idle | Loaded.Loading(_) => ()
      },
      follow.state --> {
        case Loaded.Ready(found) =>
          job.set(Some(found))
          if MapRegions.finished(found) then
            if found.status == JobInfo.Status.Done then
              checked.set(asked.now().filter(_.dryRun == Basemap.DryRun.DryRun).map(MapRegions.applied))
            status.run(())
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      Delay.ticking(Delay.configured(config.jobPollMs)) --> (_ =>
        job.now().filter(found => !MapRegions.finished(found)).foreach(found => follow.run(found.id))
      ),
      div(
        Classes.of(Class.MapRegionsForm),
        div(
          Classes.of(Class.FormField),
          label(
            "region",
            select(
              Classes.of(Class.Field),
              children <-- status.state.map(
                _.shown.toVector.flatMap(MapRegions.choices).map(choice => option(value := choice.id, choice.label))
              ),
              controlled(
                value <-- status.state.combineWith(pick.signal).map((_, chosen) => chosen),
                onChange.mapToValue --> picked.writer
              ),
              picked.events.withCurrentValueOf(status.state) --> { (chosen, loaded) =>
                pick.set(chosen)
                loaded.shown
                  .foreach(found => MapRegions.choices(found).find(_.id == chosen).flatMap(_.bbox).foreach(box.set))
                checked.set(None)
              }
            )
          )
        ),
        div(
          Classes.of(Class.FormField),
          label(
            "box (west, south, east, north)",
            input(
              typ := "text",
              Classes.of(Class.Field),
              placeholder := "minLon,minLat,maxLon,maxLat or world",
              controlled(
                value <-- box.signal,
                onInput.mapToValue --> { typed =>
                  box.set(typed)
                  pick.set(MapRegions.ownBox)
                  checked.set(None)
                }
              )
            )
          )
        ),
        div(
          Classes.of(Class.FormField),
          label(
            "download",
            select(
              Classes.of(Class.Field),
              MapRegions.Content.values.toVector.map(each => option(value := each.toString, each.label)),
              controlled(
                value <-- content.signal.map(_.toString),
                onChange.mapToValue --> { chosen =>
                  content.set(MapRegions.Content.parse(chosen))
                  checked.set(None)
                }
              )
            )
          )
        ),
        div(
          Classes.of(Class.FormField),
          label(
            "deepest zoom",
            input(
              typ := "text",
              Classes.of(Class.Field),
              placeholder := "as configured",
              controlled(
                value <-- depth.signal,
                onInput.mapToValue --> { typed =>
                  depth.set(typed)
                  checked.set(None)
                }
              )
            )
          )
        ),
        child <-- problem.signal.map(
          _.fold[HtmlElement](span())(why => div(Classes.of(Class.FieldError), role := "alert", why))
        ),
        div(
          Classes.of(Class.FormActions),
          button(
            typ := "button",
            Classes.of(Class.Btn),
            "check the size",
            disabled <-- running,
            onClick --> (_ => start(Basemap.DryRun.DryRun))
          ),
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnPrimary),
            "download",
            title := "check the size first",
            disabled <-- checked.signal
              .combineWith(box.signal, content.signal, depth.signal, pick.signal, running)
              .map((ok, _, _, _, _, busy) =>
                busy || !ok.exists(query => current(Basemap.DryRun.Apply).toOption.contains(query))
              ),
            onClick --> (_ => start(Basemap.DryRun.Apply))
          )
        )
      ),
      child <-- job.signal.map(_.fold[HtmlElement](span())(MapRegions.jobView))
    )

  private def downloaded(found: Basemap.Status, held: Entitlements, reread: () => Unit): HtmlElement =
    val map = found.layers.find(layer =>
      MapRegions.text(layer.layer) == "vector" && layer.present == Basemap.LayerInfo.Present.Present
    )
    val focus = found.layers.filter(layer => MapRegions.text(layer.layer) == "terrain").flatMap(_.focus)
    val total = DataPage.human(
      found.layers
        .filter(_.present == Basemap.LayerInfo.Present.Present)
        .flatMap(layer => MapRegions.text(layer.bytes).toLongOption)
        .sum
    )
    dl(
      Classes.of(Class.AboutRows, Class.MapRegionsDownloaded),
      map.toVector.flatMap(layer =>
        Vector(
          dt("the map"),
          dd(
            span(
              s"${layer.bbox.fold("")(MapRegions.text(_))}, zoom ≤ ${layer.maxZoom.fold("0")(MapRegions.text(_))}"
            ),
            span(Classes.of(Class.AboutDetail, Class.Muted), s"$total in all"),
            removing(held, Basemap.RemoveQuery(Basemap.LayerWire("all"), None, Basemap.Cache.Keep), reread, sure = true)
          )
        )
      ) ++ focus.flatMap(region =>
        Vector(
          dt(s"relief: ${MapRegions.text(region.name)}"),
          dd(
            span(
              s"${MapRegions.text(region.bbox)}, zoom ${MapRegions.text(region.minZoom)}–${MapRegions.text(region.maxZoom)}"
            ),
            span(
              Classes.of(Class.AboutDetail, Class.Muted),
              DataPage.human(MapRegions.text(region.bytes).toLongOption.getOrElse(0L))
            ),
            removing(
              held,
              Basemap.RemoveQuery(Basemap.LayerWire("none"), Some(region.name), Basemap.Cache.Keep),
              reread,
              sure = false
            )
          )
        )
      ) ++ (if map.isEmpty && focus.isEmpty then
              Vector(dt("nothing"), dd(span(Classes.of(Class.Muted), "no region is downloaded yet")))
            else Vector.empty)
    )

  private def removing(held: Entitlements, query: Basemap.RemoveQuery, reread: () => Unit, sure: Boolean): HtmlElement =
    held.allowed[Permission.SettingsWrite].fold[HtmlElement](span()) { writable =>
      given Allowed[Permission.SettingsWrite] = writable
      val remove = Request.of(BasemapOperations, BasemapOperations.Remove, transport)
      val asking = Var(false)
      button(
        typ := "button",
        Classes.of((Vector(Class.Btn, Class.BtnSm) ++ Option.when(sure)(Class.BtnDanger))*),
        remove.state --> {
          case Loaded.Ready(_) =>
            asking.set(false)
            reread()
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        },
        child.text <-- asking.signal.map(waiting =>
          if !sure then "remove" else if waiting then "remove everything — sure?" else "remove everything"
        ),
        disabled <-- remove.state.map(Sidebar.busy),
        onClick --> (_ => if !sure || asking.now() then remove.run(query) else asking.set(true))
      )
    }

object MapRegions:
  enum Content(val label: String) derives CanEqual:
    case Map extends Content("the map, every layer (in place of the region downloaded now)")
    case Relief extends Content("the detailed relief, kept beside the map")

  object Content:
    def parse(name: String): Content = values.find(_.toString == name).getOrElse(Map)

  final case class Choice(id: String, label: String, bbox: Option[String])

  def configured: String = "configured"

  def ownBox: String = "own"

  def choices(found: Basemap.Status): Vector[Choice] =
    val bbox = text(found.bbox)
    val world = Choice(id = "world", label = "the whole world", bbox = Some("world"))
    val mine =
      if bbox.trim.equalsIgnoreCase("world") then
        Choice(id = configured, label = "the configured region (the whole world)", bbox = Some("world"))
      else Choice(id = configured, label = s"the configured region ($bbox)", bbox = Some(bbox))
    Vector(mine) ++ found.regions.map(region =>
      Choice(
        id = text(region.name),
        label = s"${text(region.name)} (${text(region.bbox)})",
        bbox = Some(text(region.bbox))
      )
    ) ++ Option.unless(mine.bbox == world.bbox)(world).toVector :+ Choice(
      id = ownBox,
      label = "a box of my own",
      bbox = None
    )

  def named(pick: String): Option[Basemap.FocusName] =
    Option
      .when(pick != configured && pick != ownBox && pick != "world")(pick)
      .flatMap(Settings.parsed[Basemap.FocusName])

  def query(
      box: String,
      content: Content,
      named: Option[Basemap.FocusName],
      depth: String,
      dry: Basemap.DryRun
  ): Either[String, Basemap.FetchQuery] =
    val typed = box.trim
    for
      bbox <- Option.when(typed.nonEmpty)(typed).flatMap(Settings.parsed[Basemap.Status.Bbox]).toRight("Write a box.")
      zoom <- depth.trim match
        case ""   => Right(None)
        case text =>
          Settings.parsed[Basemap.Zoom](text).map(Some(_)).toRight("The deepest zoom is a whole number.")
    yield content match
      case Content.Map =>
        Basemap.FetchQuery(
          Basemap.LayerWire("all"),
          maxZoom = zoom,
          terrainMaxZoom = None,
          Some(bbox),
          dry,
          Basemap.KeepAll.Trim,
          None
        )
      case Content.Relief =>
        Basemap.FetchQuery(
          Basemap.LayerWire("terrain"),
          maxZoom = None,
          terrainMaxZoom = zoom,
          Some(bbox),
          dry,
          Basemap.KeepAll.Trim,
          named
        )

  def applied(query: Basemap.FetchQuery): Basemap.FetchQuery =
    Basemap.FetchQuery(
      query.layer,
      maxZoom = query.maxZoom,
      terrainMaxZoom = query.terrainMaxZoom,
      query.bbox,
      Basemap.DryRun.Apply,
      query.keepAll,
      query.focus
    )

  def finished(job: JobInfo): Boolean =
    job.status == JobInfo.Status.Done || job.status == JobInfo.Status.Failed || job.status == JobInfo.Status.Cancelled

  final case class Sizes(line: String, zooms: Vector[String])

  def sizes(answer: String): Vector[Sizes] =
    @tailrec def loop(rest: List[String], done: Vector[Sizes]): Vector[Sizes] = rest match
      case Nil                                                            => done
      case part :: tail if part.startsWith("by zoom — ") && done.nonEmpty =>
        val zooms = part.stripPrefix("by zoom — ").split(" · ").toVector.map(_.trim)
        loop(tail, done.init :+ Sizes(done.last.line, zooms))
      case part :: tail => loop(tail, done :+ Sizes(part, Vector.empty))
    loop(answer.split("; ").toList.map(_.trim).filter(_.nonEmpty), Vector.empty)

  def jobView(job: JobInfo): HtmlElement =
    val purpose = job.detail.flatMap(_.about).map(text(_))
    val dry = purpose.exists(_.startsWith("dry run"))
    val ended = finished(job)
    div(
      p(
        span(Classes.of(Class.AboutState), s"${if dry then "size check" else "download"}: ${text(job.status)}"),
        purpose.map(about => span(Classes.of(Class.AboutDetail, Class.Muted), about))
      ),
      job.problems.toVector
        .flatMap(_.toVector)
        .map(problem => p(Classes.of(Class.Status, Class.StatusFailed), role := "alert", text(problem.text))),
      job.progress.filter(_ => !ended).map(progress => p(Classes.of(Class.Muted), text(progress))),
      job.progress
        .filter(_ => ended)
        .map(progress =>
          div(
            sizes(text(progress)).map(found =>
              div(
                p(Classes.of(Class.MapRegionLayer), found.line),
                Option.when(found.zooms.nonEmpty)(ul(found.zooms.map(zoom => li(zoom))))
              )
            )
          )
        )
    )

  def text[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

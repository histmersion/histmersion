package com.histmersion
package util.basemap

import domain.kernel.problem.Problems
import kernel.Newtype
import util.http.Url
import util.nonempty.NonEmptyVector
import util.storage.Key

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.security.MessageDigest
import java.util.Locale

import scala.caps.SharedCapability

trait BasemapService extends SharedCapability:
  def plan(query: Basemap.FetchQuery): Either[Problems, Vector[BasemapService.LayerSource]]
  def fetchSource(
      source: BasemapService.LayerSource,
      dryRun: Basemap.DryRun,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Basemap.LayerFetch]
  def status(running: Option[Basemap.Status.Running]): Either[Problems, Basemap.Status]
  def remove(query: Basemap.RemoveQuery): Either[Problems, Basemap.Removed]
  def tile(
      layer: Basemap.Layer.Wire,
      zoom: Basemap.Zoom,
      x: Basemap.Tile.Column,
      y: Basemap.Tile.Row,
      layers: Option[Basemap.Tile.Layers] = None,
      keys: Option[Basemap.Tile.Keys] = None
  ): Either[Problems, Basemap.TileAnswer]
  def fetchLayer(
      layer: Basemap.Layer,
      dryRun: Basemap.DryRun,
      cancellation: Basemap.Cancellation^ = Basemap.Cancellation.never
  ): Either[Problems, Basemap.LayerFetch]

object BasemapService:
  type Overfetch = Overfetch.T
  object Overfetch extends Newtype[Double, Pure]:
    private[basemap] def rawOf(overfetch: Overfetch): Double = unwrap(overfetch)

  final case class LayerSource(
      layer: Basemap.Layer,
      url: Url,
      attribution: Basemap.Text,
      listing: Option[Listing] = None,
      maximum: Option[PmTiles.Zoom] = None,
      bbox: Basemap.Status.Bbox = Basemap.Status.Bbox("world"),
      minimum: Option[PmTiles.Zoom] = None,
      destination: Option[Key] = None,
      keepAll: Basemap.KeepAll = Basemap.KeepAll.Trim,
      demand: Option[Demand] = None,
      drop: Option[Basemap.VectorDrop] = None,
      acquisition: Acquisition = Acquisition.Archive,
      outsideAttribution: Option[Basemap.Text] = None
  )

  enum Acquisition:
    case Archive
    case PhysicalNames(settings: Names)
    case Etopo(settings: BasemapService.Etopo)
    case Gebco(settings: BasemapService.Gebco)

  final case class Etopo(gap: Etopo.Gap, tiles: Etopo.Tiles, estimate: Etopo.Bytes, minimumFree: Etopo.Bytes)
  object Etopo:
    type Gap = Gap.T
    object Gap extends Newtype[Long, Pure]:
      private[basemap] def rawOf(gap: Gap): Long = unwrap(gap)
    type Tiles = Tiles.T
    object Tiles extends Newtype[Int, Pure]:
      private[basemap] def rawOf(tiles: Tiles): Int = unwrap(tiles)
    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]:
      private[basemap] def rawOf(bytes: Bytes): Long = unwrap(bytes)

  final case class Gebco(
      url: Url,
      degrees: Gebco.Degrees,
      headers: PmTiles.ByteCount,
      rows: Gebco.Rows,
      grids: Gebco.Grids,
      pixels: Gebco.Pixels,
      cacheBytes: Etopo.Bytes,
      download: Etopo
  )
  object Gebco:
    type Degrees = Degrees.T
    object Degrees extends Newtype[Int, Pure]:
      private[basemap] def rawOf(degrees: Degrees): Int = unwrap(degrees)
    type Rows = Rows.T
    object Rows extends Newtype[Int, Pure]:
      private[basemap] def rawOf(rows: Rows): Int = unwrap(rows)
    type Grids = Grids.T
    object Grids extends Newtype[Int, Pure]:
      private[basemap] def rawOf(grids: Grids): Int = unwrap(grids)
    type Pixels = Pixels.T
    object Pixels extends Newtype[Int, Pure]

  final case class Names(
      files: Vector[Names.File],
      features: Names.Features,
      tiles: Names.Tiles,
      bytes: Names.Bytes,
      estimate: Names.Bytes
  )
  object Names:
    type File = File.T
    object File extends Newtype[String, Pure]:
      private[basemap] def rawOf(file: File): String = unwrap(file)
    type Features = Features.T
    object Features extends Newtype[Int, Pure]
    type Tiles = Tiles.T
    object Tiles extends Newtype[Int, Pure]
    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]
  final case class Demand(
      enabled: Demand.Enabled,
      maximum: PmTiles.Zoom,
      cacheBytes: Demand.Bytes,
      retrySeconds: Demand.Seconds,
      requestsPerSecond: Demand.Rate,
      concurrency: Demand.Concurrency
  )
  object Demand:
    enum Enabled derives CanEqual:
      case Enabled, Disabled
    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]:
      private[basemap] def rawOf(bytes: Bytes): Long = unwrap(bytes)
    type Seconds = Seconds.T
    object Seconds extends Newtype[Long, Pure]:
      private[basemap] def rawOf(seconds: Seconds): Long = unwrap(seconds)
    type Rate = Rate.T
    object Rate extends Newtype[Double, Pure]:
      private[basemap] def rawOf(rate: Rate): Double = unwrap(rate)
    type Concurrency = Concurrency.T
    object Concurrency extends Newtype[Int, Pure]:
      private[basemap] def rawOf(concurrency: Concurrency): Int = unwrap(concurrency)

  final case class Listing(url: Url, build: Basemap.Text)

  final case class Site(
      dir: Basemap.Status.Dir,
      bbox: Basemap.Status.Bbox,
      fetchCommand: Basemap.Status.FetchCommand,
      mapMaxZoom: Basemap.Status.MapMaxZoom,
      tileCacheSeconds: TileCacheSeconds,
      language: Basemap.Language,
      sources: Vector[LayerSource],
      focusRegions: Vector[(Basemap.Focus.Name, Basemap.Status.Bbox)] = Vector.empty,
      terrainDetailZoom: PmTiles.Zoom = PmTiles.Zoom(12)
  ):
    def sourceOf(layer: Basemap.Layer): Option[LayerSource] = sources.find(_.layer == layer)

  type TileCacheSeconds = TileCacheSeconds.T
  object TileCacheSeconds extends Newtype[Int, Pure]:
    private[basemap] def lifted(raw: Int): TileCacheSeconds = carry(raw)
    private[basemap] def rawOf(value: TileCacheSeconds): Int = unwrap(value)

  def apply(store: BasemapStore^, fetch: Basemap.Fetch^, site: Site, sampler: TerrainSampler^): BasemapService =
    Implementation(store = store, fetch = fetch, site = site, sampler = sampler)

  def sha256(bytes: Vector[Byte]): Basemap.Text =
    val digest = MessageDigest.getInstance("SHA-256")
    bytes.foreach(byte => digest.update(byte))
    Basemap.Text.lifted(digest.digest().map(byte => f"${byte & 0xff}%02x").mkString)

  def description(query: Basemap.FetchQuery, sources: Vector[LayerSource], site: Site): Basemap.Text =
    val dry = if query.dryRun == Basemap.DryRun.DryRun then "dry run: " else ""
    val what = sources.find(_.destination.isDefined) match
      case Some(source) =>
        val name = source.destination.fold("")(key =>
          Basemap.Text.rawOf(Basemap.Text.lift.carried(key.name)).stripSuffix(".pmtiles")
        )
        val box = PmTilesExtract.bounds(source.bbox).map(_.bbox).getOrElse(source.bbox)
        val minimum = source.minimum.map(PmTiles.Zoom.rawOf).getOrElse(0)
        val maximum = source.maximum.map(PmTiles.Zoom.rawOf).getOrElse(0)
        s"the relief of focus region '$name' (${Basemap.Status.Bbox.rawOf(box)}), zoom $minimum–$maximum"
      case None =>
        val layers = sources.map(source => Basemap.Layer.Wire.rawOf(source.layer.wire)).mkString(" + ")
        val box = Basemap.Status.Bbox.rawOf(query.bbox.getOrElse(site.bbox))
        val zooms = sources
          .flatMap { source =>
            val zoom = source.maximum.map(PmTiles.Zoom.rawOf).getOrElse(0)
            source.layer match
              case Basemap.Layer.Vector     => Some(s"$zoom (vector)")
              case Basemap.Layer.Terrain    => Some(s"$zoom (terrain)")
              case Basemap.Layer.Labels     => None
              case Basemap.Layer.Bathymetry =>
                val grid = source.acquisition match
                  case Acquisition.Gebco(_)                                                      => "gebco"
                  case Acquisition.Etopo(_) | Acquisition.Archive | Acquisition.PhysicalNames(_) => "etopo1"
                Some(s"$zoom (sea floor, $grid)")
          }
          .mkString(" / ")
        s"$layers, bbox $box, zoom ≤ $zooms"
    Basemap.Text.lifted(s"${dry}terrain base map — $what")

  private def one(problem: Basemap.Problem): Problems = NonEmptyVector.one(problem)

  private def bboxText(header: PmTiles.Header): String =
    s"${PmTiles.Header.E7.rawOf(header.minLon)},${PmTiles.Header.E7.rawOf(header.minLat)}," +
      s"${PmTiles.Header.E7.rawOf(header.maxLon)},${PmTiles.Header.E7.rawOf(header.maxLat)}"

  final private class Implementation(store: BasemapStore^, fetch: Basemap.Fetch^, site: Site, sampler: TerrainSampler^)
      extends BasemapService:
    def plan(query: Basemap.FetchQuery): Either[Problems, Vector[LayerSource]] =
      val askedBox = query.bbox.filter(box => Basemap.Status.Bbox.rawOf(box).trim.nonEmpty)
      for
        layers <- Basemap.Layer.parseMany(query.layer)
        box <- PmTilesExtract.validate(askedBox.getOrElse(site.bbox))
        name <- query.focus
          .filter(name => Basemap.Focus.Name.rawOf(name).trim.nonEmpty)
          .fold[Either[Problems, Option[Basemap.Focus.Name]]](Right(None))(name =>
            Basemap.Focus.Name.validated(name).map(Some(_))
          )
        focused <- name match
          case Some(value) =>
            askedBox
              .orElse(site.focusRegions.find(_._1 == value).map(_._2))
              .toRight(
                one(
                  Basemap.Problem.UnreadablePath(
                    at = Basemap.Text.lifted("focus"),
                    damage = Basemap.Text.lifted("unknown focus region: give its bbox")
                  )
                )
              )
              .map(bounds => Some(value -> bounds))
          case None =>
            val terrain = site.sourceOf(Basemap.Layer.Terrain).flatMap(_.maximum).map(PmTiles.Zoom.rawOf).getOrElse(0)
            val deeper = query.terrainMaxZoom.orElse(query.maxZoom).exists(zoom => PmTiles.Zoom.rawOf(zoom) > terrain)
            Right(
              Option.when(layers == Vector(Basemap.Layer.Terrain) && askedBox.isDefined && deeper)(
                Basemap.Focus.nameOf(box) -> box
              )
            )
        _ <- site
          .sourceOf(Basemap.Layer.Vector)
          .flatMap(_.drop)
          .fold[Either[Problems, Unit]](Right(()))(VectorTiles.validateDrop)
        selected = if focused.isDefined then Vector(Basemap.Layer.Terrain) else layers
        sources <- selected.foldLeft[Either[Problems, Vector[LayerSource]]](Right(Vector.empty)) { (done, layer) =>
          done.flatMap { held =>
            site.sourceOf(layer).toRight(one(Basemap.Problem.MissingSource(layer.wire))).flatMap { source =>
              val zoom = if layer == Basemap.Layer.Terrain then
                query.terrainMaxZoom
                  .orElse(query.maxZoom.filter(_ => layers == Vector(Basemap.Layer.Terrain)))
                  .orElse(Option.when(focused.isDefined)(site.terrainDetailZoom))
                  .orElse(source.maximum)
              else if layer == Basemap.Layer.Vector then query.maxZoom.orElse(source.maximum)
              else source.maximum
              val base = source.maximum.map(PmTiles.Zoom.rawOf).getOrElse(0)
              if zoom.exists(z => PmTiles.Zoom.rawOf(z) < 0 || PmTiles.Zoom.rawOf(z) > 14) then
                Left(
                  one(
                    Basemap.Problem.UnreadablePath(
                      at = Basemap.Text.lifted("maxZoom"),
                      damage = Basemap.Text.lifted("expected a zoom between 0 and 14")
                    )
                  )
                )
              else if focused.isDefined && zoom.forall(z => PmTiles.Zoom.rawOf(z) <= base) then
                Left(
                  one(
                    Basemap.Problem.UnreadablePath(
                      at = Basemap.Text.lifted("focus"),
                      damage = Basemap.Text.lifted("focus must be deeper than the terrain extract")
                    )
                  )
                )
              else
                val drop = if layer != Basemap.Layer.Terrain then source.drop
                else if focused.isDefined then None
                else site.sourceOf(Basemap.Layer.Vector).flatMap(_.drop).orElse(source.drop)
                val chosen = source
                  .modify(_.bbox)
                  .setTo(focused.fold(box)(_._2))
                  .modify(_.maximum)
                  .setTo(zoom)
                  .modify(_.keepAll)
                  .setTo(query.keepAll)
                  .modify(_.drop)
                  .setTo(drop)
                Right(held :+ focused.fold(chosen) { (region, _) =>
                  chosen
                    .modify(_.minimum)
                    .setTo(Some(PmTiles.Zoom.lifted(base + 1)))
                    .modify(_.destination)
                    .setTo(Some(Basemap.Focus.key(region)))
                })
            }
          }
        }
      yield sources

    def fetchSource(
        source: LayerSource,
        dryRun: Basemap.DryRun,
        cancellation: Basemap.Cancellation^
    ): Either[Problems, Basemap.LayerFetch] =
      source.destination match
        case None      => fetch.transfer(source, store, dryRun, cancellation)
        case Some(key) => fetch.transfer(source, store.at(key), dryRun, cancellation)

    def status(running: Option[Basemap.Status.Running]): Either[Problems, Basemap.Status] =
      val focuses = focusInfo.toOption.getOrElse(Vector.empty)
      val focusVersion = focuses
        .map(info => Basemap.Focus.Name.rawOf(info.name) + Basemap.Text.rawOf(info.version))
        .mkString("|")
        .hashCode
        .toHexString
      val layers = Basemap.Layer.values.toVector.map { layer =>
        val file = s"${BasemapStore.Where.rawOf(store.where)}/${Basemap.Layer.File.rawOf(layer.file)}"
        store.metadata(layer) match
          case Left(_) =>
            Basemap.LayerInfo(
              layer = layer.wire,
              present = Basemap.LayerInfo.Present.Absent,
              file = Basemap.LayerInfo.File.lifted(file),
              bytes = Basemap.LayerInfo.Bytes.lifted(0L),
              minZoom = None,
              maxZoom = None,
              bbox = None,
              tiles = None,
              tileType = None,
              attribution = attributionOf(layer),
              version = None,
              error = Some(Basemap.Text.lifted("the layer could not be read"))
            )
          case Right(None) =>
            Basemap.LayerInfo(
              layer = layer.wire,
              present = Basemap.LayerInfo.Present.Absent,
              file = Basemap.LayerInfo.File.lifted(file),
              bytes = Basemap.LayerInfo.Bytes.lifted(0L),
              minZoom = None,
              maxZoom = None,
              bbox = None,
              tiles = None,
              tileType = None,
              attribution = attributionOf(layer),
              version = None,
              error = None
            )
          case Right(Some(metadata)) =>
            val header = metadata.header
            Basemap.LayerInfo(
              layer = layer.wire,
              present = Basemap.LayerInfo.Present.Present,
              file = Basemap.LayerInfo.File.lifted(file),
              bytes = Basemap.LayerInfo.Bytes.lift.carried(metadata.bytes),
              minZoom = header.map(h => PmTiles.Zoom.lifted(PmTiles.Zoom.rawOf(h.minZoom))),
              maxZoom = header.map(h => PmTiles.Zoom.lifted(PmTiles.Zoom.rawOf(h.maxZoom))),
              bbox = header.map(h => Basemap.LayerInfo.Bbox.lifted(bboxText(h))),
              tiles =
                header.map(h => Basemap.LayerInfo.Tiles.lifted(PmTiles.Header.AddressedTiles.rawOf(h.addressedTiles))),
              tileType =
                header.map(h => Basemap.LayerInfo.TileType.lifted(PmTiles.TileType.Mime.rawOf(h.tileType.mime))),
              attribution = attributionOf(layer, Some(metadata)),
              version = Some(
                Basemap.LayerInfo.Version.lifted(
                  Basemap.Text.rawOf(metadata.version) + (if layer == Basemap.Layer.Terrain && focuses.nonEmpty then
                                                            "-" + focusVersion
                                                          else "")
                )
              ),
              error = metadata.error.map(_ => Basemap.Text.lifted("the archive could not be indexed")),
              focus = if layer == Basemap.Layer.Terrain then focuses else Vector.empty,
              source = metadata.provenance.flatMap(_.build),
              fetchedAt = metadata.provenance.flatMap(_.fetchedAt),
              kept = Option
                .when(layer == Basemap.Layer.Vector)(Basemap.Text.lifted(metadata.provenance.flatMap(_.vector) match
                  case Some(policy) if policy.keepAll == Basemap.KeepAll.KeepAll => "everything (unfiltered)"
                  case Some(policy) if policy.drop.exists(drop => Basemap.VectorDrop.rawOf(drop).trim.isEmpty) =>
                    "everything (nothing dropped)"
                  case Some(policy) if policy.drop.isDefined =>
                    "all but: " + policy.drop.map(Basemap.VectorDrop.rawOf).mkString
                  case _ => "earth, water and land cover only (fetched before the drop list)")),
              dropped = if layer != Basemap.Layer.Vector then Vector.empty
              else
                metadata.provenance.flatMap(_.vector) match
                  case Some(policy) if policy.keepAll == Basemap.KeepAll.KeepAll => Vector.empty
                  case Some(policy) if policy.drop.isDefined                     =>
                    policy.drop.toVector.flatMap(drop => VectorTiles.dropped(drop).toOption.toVector.flatten)
                  case _ =>
                    Vector("boundaries", "buildings", "landuse", "places", "pois", "roads", "transit").map(
                      Basemap.Text.lifted
                    )
            )
      }
      val available =
        layers.exists(info =>
          info.layer == Basemap.Layer.Vector.wire && info.present == Basemap.LayerInfo.Present.Present &&
            info.error.isEmpty
        )
      val pending = layers.iterator
      val described = Vector.newBuilder[Basemap.LayerInfo]
      var failure: Option[Problems] = None
      while pending.hasNext && failure.isEmpty do
        val info = pending.next()
        val source = site.sources.find(_.layer.wire == info.layer)
        val demand = source
          .filter(_ => info.present == Basemap.LayerInfo.Present.Present && info.error.isEmpty)
          .fold[Either[Problems, Option[Basemap.OnDemand]]](Right(None))(fetch.demandStatus(_, store))
          .left
          .map(_ =>
            NonEmptyVector.one(
              Basemap.Problem.UnreadablePath(
                Basemap.Text("on-demand cache"),
                Basemap.Text("the demand cache could not be read")
              )
            )
          )
        demand match
          case Left(problems) => failure = Some(problems)
          case Right(value)   => described += info.modify(_.onDemand).setTo(value)
      failure.toLeft(()).flatMap { _ =>
        store.usable.left
          .map(_ =>
            NonEmptyVector.one(
              Basemap.Problem.UnreadablePath(
                Basemap.Text("basemap"),
                Basemap.Text("the basemap's free disk space could not be read")
              )
            )
          )
          .map { free =>
            val complete = described.result()
            val styles = StatusHints.styles(complete)
            Basemap.Status(
              available =
                if available then Basemap.Status.Available.Available else Basemap.Status.Available.Unavailable,
              dir = Basemap.Status.Dir.lifted("Basemap"),
              bbox = site.bbox,
              layers = complete,
              fetchCommand = site.fetchCommand,
              running = running,
              mapMaxZoom = site.mapMaxZoom,
              freeBytes = free.fold(Basemap.Status.FreeBytes(0L))(Basemap.Status.FreeBytes.lift.carried(_)),
              styles = styles,
              hints = StatusHints.hints(complete, styles, site.fetchCommand),
              regions = site.focusRegions.map((name, bbox) => Basemap.Region(name, bbox))
            )
          }
      }

    private def focusInfo: Either[Problems, Vector[Basemap.Focus]] =
      store.children(Key("terrain-focus")).map { keys =>
        keys.flatMap { key =>
          val name = Basemap.Text.rawOf(Basemap.Text.lift.carried(key.name)).stripSuffix(".pmtiles")
          for
            valid <- Basemap.Focus.Name.validated(Basemap.Focus.Name.lifted(name)).toOption
            metadata <- store.at(key).metadata(Basemap.Layer.Terrain).toOption.flatten
            header <- metadata.header
          yield Basemap.Focus(
            valid,
            Basemap.LayerInfo.File.lifted("Basemap/terrain-focus/" + name + ".pmtiles"),
            Basemap.LayerInfo.Bytes.lift.carried(metadata.bytes),
            Basemap.LayerInfo.Bbox.lifted(bboxText(header)),
            minZoom = header.minZoom,
            maxZoom = header.maxZoom,
            Basemap.LayerInfo.Tiles.lifted(PmTiles.Header.AddressedTiles.rawOf(header.addressedTiles)),
            metadata.provenance.flatMap(_.fetchedAt),
            metadata.version
          )
        }
      }

    private def attributionOf(
        layer: Basemap.Layer,
        metadata: Option[BasemapStore.Metadata] = None
    ): Basemap.LayerInfo.Attribution =
      Basemap.LayerInfo.Attribution.lifted(
        site.sourceOf(layer).fold("") { source =>
          val credit = if layer != Basemap.Layer.Bathymetry then source.attribution
          else
            val fallback = source.outsideAttribution.getOrElse(source.attribution)
            if metadata.exists(_.header.isDefined) then
              BathymetryCredit.attribution(
                metadata.flatMap(_.attribution),
                fallback,
                source.demand.fold(Demand.Enabled.Disabled)(_.enabled)
              )
            else fallback
          Basemap.Text.rawOf(credit)
        }
      )

    def remove(query: Basemap.RemoveQuery): Either[Problems, Basemap.Removed] =
      val which = Basemap.Layer.Wires.rawOf(query.layer).trim.toLowerCase(Locale.ROOT)
      val all = which.isEmpty || which == "all"
      val layers = if which == "none" then Right(Vector.empty) else Basemap.Layer.parseMany(query.layer)
      for
        selected <- layers
        focuses <- store.children(Key("terrain-focus"))
        roots <- store.list
        allFocusKeys = focuses.flatMap { key =>
          val name =
            Basemap.Focus.Name.lifted(Basemap.Text.rawOf(Basemap.Text.lift.carried(key.name)).stripSuffix(".pmtiles"))
          Vector(key, Basemap.Focus.work(name))
        } ++ roots.filter { key =>
          val name = Basemap.Text.rawOf(Basemap.Text.lift.carried(key.name))
          name.startsWith(".terrain-focus-") && name.endsWith(".part")
        }
        focusKeys <- query.focus.filter(name => Basemap.Focus.Name.rawOf(name).trim.nonEmpty) match
          case Some(name) if Basemap.Focus.Name.rawOf(name).trim == "all" => Right(allFocusKeys.distinct)
          case Some(name)                                                 =>
            Basemap.Focus.Name.validated(name).flatMap { valid =>
              val key = Basemap.Focus.key(valid)
              val work = Basemap.Focus.work(valid)
              store.children(work).flatMap { parts =>
                if focuses.contains(key) || parts.nonEmpty then Right(Vector(key, work))
                else
                  Left(
                    one(
                      Basemap.Problem.UnreadablePath(
                        at = Basemap.Text.lifted("focus"),
                        damage = Basemap.Text.lifted("unknown stored focus region")
                      )
                    )
                  )
              }
            }
          case None => Right(if all then allFocusKeys.distinct else Vector.empty)
        work = selected.flatMap(layer => Vector(store.keyOf(layer), layer.work))
        caches =
          if query.cache == Basemap.Cache.Clear || all then
            Vector(Basemap.Layer.Terrain.cache, Basemap.Layer.Vector.cache, Basemap.Layer.Bathymetry.cache)
          else Vector.empty
        removed <- (work ++ focusKeys ++ caches)
          .foldLeft[Either[Problems, Vector[(Key, BasemapStore.Bytes)]]](Right(Vector.empty)) { (done, key) =>
            done.flatMap { held =>
              store.statKey(key).flatMap { info =>
                store.children(key).flatMap { children =>
                  if info.isEmpty && children.isEmpty then Right(held)
                  else store.deleteTree(key).map(bytes => held :+ (key -> bytes))
                }
              }
            }
          }
      yield Basemap.Removed(
        removed = removed.map((key, _) =>
          Basemap.Removed.Value
            .lifted(BasemapStore.Where.rawOf(store.where) + "/" + Basemap.Text.rawOf(Basemap.Text.lift.carried(key)))
        ),
        bytes = Basemap.Removed.Bytes.lifted(removed.map((_, bytes) => BasemapStore.Bytes.rawOf(bytes)).sum)
      )

    def tile(
        wire: Basemap.Layer.Wire,
        zoom: Basemap.Zoom,
        x: Basemap.Tile.Column,
        y: Basemap.Tile.Row,
        layers: Option[Basemap.Tile.Layers] = None,
        keys: Option[Basemap.Tile.Keys] = None
    ): Either[Problems, Basemap.TileAnswer] =
      val selected = layers.filter(spec => Basemap.Tile.Layers.rawOf(spec).trim.nonEmpty)
      val valid = selected.fold[Either[Problems, Unit]](Right(()))(spec => VectorTiles.validate(spec, zoom))
      valid
        .flatMap { _ =>
          Basemap.Layer.parse(wire) match
            case None        => Left(Basemap.unknownLayer(wire))
            case Some(layer) =>
              store.tile(layer, zoom, x, y).flatMap {
                case Some(answer: Basemap.TileAnswer.Found) => Right(answer)
                case Some(empty: Basemap.TileAnswer.Empty)  =>
                  store.metadata(layer).flatMap { metadata =>
                    val deeper = metadata
                      .flatMap(_.header)
                      .exists(header => PmTiles.Zoom.rawOf(zoom) > PmTiles.Zoom.rawOf(header.maxZoom))
                    val outside =
                      metadata
                        .flatMap(_.header)
                        .exists(header =>
                          PmTilesExtract.coverage(header, zoom, x, y) == PmTilesExtract.Coverage.Outside
                        )
                    def demand: Either[Problems, Basemap.TileAnswer] =
                      site.sourceOf(layer) match
                        case Some(source) if source.demand.isDefined =>
                          fetch
                            .tile(
                              metadata.flatMap(_.provenance).flatMap(_.vector).fold(source) { policy =>
                                val pinned =
                                  source.modify(_.keepAll).setTo(policy.keepAll).modify(_.drop).setTo(policy.drop)
                                policy.url
                                  .fold(pinned)(url => pinned.modify(_.url).setTo(url).modify(_.listing).setTo(None))
                              },
                              store,
                              zoom,
                              x,
                              y
                            )
                            .map(_.getOrElse(empty))
                            .left
                            .map(_ => one(Basemap.Problem.Offline(layer.wire)))
                        case _ => Right(empty)
                    if layer == Basemap.Layer.Terrain && deeper then
                      val exact: Either[Problems, Basemap.TileAnswer] = focusTile(zoom, x, y).flatMap {
                        case Some(answer) => Right(answer)
                        case None         => demand
                      }
                      exact match
                        case Right(found: Basemap.TileAnswer.Found) => Right(found)
                        case other                                  =>
                          val fallback = metadata
                            .flatMap(_.header)
                            .flatMap(header => ancestorTile(zoom = zoom, x = x, y = y, baseMaximum = header.maxZoom))
                          fallback.fold[Either[Problems, Basemap.TileAnswer]](other)(Right(_))
                    else if (layer == Basemap.Layer.Vector || layer == Basemap.Layer.Bathymetry) && (deeper || outside)
                    then demand
                    else Right(empty)
                  }
                case None =>
                  Left(
                    one(
                      Basemap.Problem.Undownloaded(
                        layer.title,
                        Basemap.Text.lifted(Basemap.Status.FetchCommand.rawOf(site.fetchCommand))
                      )
                    )
                  )
              }

        }
        .flatMap { answer =>
          (answer, selected) match
            case (Basemap.TileAnswer.Found(bytes, mime, _), Some(spec)) if mime == PmTiles.TileType.Mvt.mime =>
              VectorTiles.subset(bytes, spec, keys, zoom).map { filtered =>
                if filtered.isEmpty then Basemap.TileAnswer.Empty(mime)
                else Basemap.TileAnswer.Found(filtered, mime, Basemap.TileAnswer.GzipEncoded.lifted(raw = true))
              }
            case _ => Right(answer)
        }

    private def ancestorTile(
        zoom: Basemap.Zoom,
        x: Basemap.Tile.Column,
        y: Basemap.Tile.Row,
        baseMaximum: Basemap.Zoom
    ): Option[Basemap.TileAnswer.Found] =
      val focus = store.children(Key("terrain-focus")).getOrElse(Vector.empty)
      val maxima = focus.flatMap(key =>
        store.at(key).metadata(Basemap.Layer.Terrain).toOption.flatten.flatMap(_.header).map(_.maxZoom)
      ) ++ site
        .sourceOf(Basemap.Layer.Terrain)
        .flatMap(_.demand)
        .filter(_.enabled == Demand.Enabled.Enabled)
        .map(_.maximum)
        .toVector :+ baseMaximum
      val ceiling = maxima.map(PmTiles.Zoom.rawOf).maxOption.getOrElse(0)
      val target = PmTiles.Zoom.rawOf(zoom)
      val maximumDepth = TerrainSampler.Depth.rawOf(sampler.maximumDepth).max(0).min(target)
      if target > ceiling then None
      else
        var depth = 1
        var found: Option[(Basemap.TileAnswer.Found, TerrainSampler.Depth)] = None
        while depth <= maximumDepth && found.isEmpty do
          val ancestor = PmTiles.Zoom.lifted(target - depth)
          val column = PmTiles.TileColumn.lifted(PmTiles.TileColumn.rawOf(x) >> depth)
          val row = PmTiles.TileRow.lifted(PmTiles.TileRow.rawOf(y) >> depth)
          val focused = focusTile(ancestor, column, row).toOption.flatten.flatMap(Basemap.TileAnswer.found)
          val parent =
            focused.orElse(
              store
                .tile(Basemap.Layer.Terrain, ancestor, column, row)
                .toOption
                .flatten
                .flatMap(Basemap.TileAnswer.found)
            )
          found = parent.map(value => (value, TerrainSampler.Depth.between(child = zoom, parent = ancestor)))
          depth += 1
        found.flatMap((parent, distance) => sampler.descendant(parent, distance, x, y))

    private def focusTile(
        zoom: Basemap.Zoom,
        x: Basemap.Tile.Column,
        y: Basemap.Tile.Row
    ): Either[Problems, Option[Basemap.TileAnswer]] =
      store.children(Key("terrain-focus")).flatMap { keys =>
        keys
          .sortBy(key => Basemap.Text.rawOf(Basemap.Text.lift.carried(key)))
          .foldLeft[Either[Problems, Option[Basemap.TileAnswer]]](Right(None)) { (done, key) =>
            done.flatMap {
              case found @ Some(_) => Right(found)
              case None            =>
                store.at(key).tile(Basemap.Layer.Terrain, zoom, x, y) match
                  case Right(Some(found: Basemap.TileAnswer.Found)) => Right(Some(found))
                  case _                                            => Right(None)
            }
          }
      }

    def fetchLayer(
        layer: Basemap.Layer,
        dryRun: Basemap.DryRun,
        cancellation: Basemap.Cancellation^ = Basemap.Cancellation.never
    ): Either[Problems, Basemap.LayerFetch] =
      site.sourceOf(layer) match
        case None =>
          Left(one(Basemap.Problem.MissingSource(layer.wire)))
        case Some(source) =>
          fetch.transfer(source.modify(_.bbox).setTo(site.bbox), store, dryRun, cancellation)

  final class InMemory(store: BasemapStore^, fetch: Basemap.Fetch^, site: Site, sampler: TerrainSampler^)
      extends BasemapService:
    private val implementation = BasemapService(store = store, fetch = fetch, site = site, sampler = sampler)

    def plan(query: Basemap.FetchQuery): Either[Problems, Vector[LayerSource]] = implementation.plan(query)

    def fetchSource(
        source: LayerSource,
        dryRun: Basemap.DryRun,
        cancellation: Basemap.Cancellation^
    ): Either[Problems, Basemap.LayerFetch] = implementation.fetchSource(source, dryRun, cancellation)

    def status(running: Option[Basemap.Status.Running]): Either[Problems, Basemap.Status] =
      implementation.status(running)

    def remove(query: Basemap.RemoveQuery): Either[Problems, Basemap.Removed] = implementation.remove(query)

    def tile(
        layer: Basemap.Layer.Wire,
        zoom: Basemap.Zoom,
        x: Basemap.Tile.Column,
        y: Basemap.Tile.Row,
        layers: Option[Basemap.Tile.Layers] = None,
        keys: Option[Basemap.Tile.Keys] = None
    ): Either[Problems, Basemap.TileAnswer] = implementation.tile(layer, zoom, x, y, layers, keys)

    def fetchLayer(
        layer: Basemap.Layer,
        dryRun: Basemap.DryRun,
        cancellation: Basemap.Cancellation^ = Basemap.Cancellation.never
    ): Either[Problems, Basemap.LayerFetch] = implementation.fetchLayer(layer, dryRun, cancellation)

package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.kernel.boundary.raster.{PmTilesLayout, Raster}
import com.histmersion.util.http.{Address, Client, Header, Http, Request, Response, Status, Url}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.plugins.Grants
import scala.annotation.tailrec
import scala.math.ceil
import scala.caps.SharedCapability
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import scala.util.Try
import java.security.MessageDigest
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.{AtomicBoolean, AtomicLong}
import com.histmersion.util.storage.{Content, Files, Key}
import com.histmersion.util.runtime.RateGate
import java.time.{Clock, Duration, Instant}
import java.util.concurrent.{ConcurrentHashMap, CountDownLatch, Semaphore}
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

final class HttpBasemapFetch(
    http: Http^,
    grants: Grants,
    largest: Response.Largest,
    clock: Clock,
    block: PmTiles.ByteCount,
    minimumFree: BasemapStore.Bytes = BasemapStore.Bytes(0L),
    timeout: Option[Client.Seconds] = None,
    retries: BasemapRetry.Retries = BasemapRetry.Retries(0),
    gap: HttpBasemapFetch.Gap = HttpBasemapFetch.Gap(0L),
    pause: HttpBasemapFetch.Wait = HttpBasemapFetch.Wait.thread
) extends Basemap.Fetch,
      SharedCapability:
  final private case class Cached(bytes: Long, order: Long)
  private enum GapFrom derives CanEqual:
    case Start, Completion
  final private case class Remote(
      source: BasemapService.LayerSource,
      requested: Url,
      first: RangeAnswer,
      index: PmTiles.Index
  )
  final private class Pending:
    val finished = CountDownLatch(1)
    val result = AtomicReference[Option[Either[Problems, Option[Basemap.TileAnswer]]]](None)

  final private class DemandState(val gate: RateGate, val requests: Semaphore):
    val lock = ReentrantLock()
    val remoteLock = ReentrantLock()
    val pending = ConcurrentHashMap[Key, Pending]()
    val entries = AtomicReference[Option[Map[Key, Cached]]](None)
    val order = AtomicLong(0L)
    val remote = AtomicReference[Option[Remote]](None)
    val offlineUntil = AtomicLong(0L)

  private val demands = ConcurrentHashMap[Basemap.Layer, DemandState]()
  private val extractionGate = RateGate(clock, Duration.ofMillis(HttpBasemapFetch.Gap.rawOf(gap)))

  private def retried[A](
      source: BasemapService.LayerSource,
      cancellation: Basemap.Cancellation^,
      received: AtomicReference[Option[Response]],
      consumed: AtomicBoolean
  )(send: => Either[Problems, A]): Either[Problems, A] =
    def once(): Either[Problems, A] =
      received.set(None)
      if cancellation.state == Basemap.Cancellation.State.Cancelled then
        Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
      else send
    def delay(result: Either[Problems, A], attempt: BasemapRetry.Attempt): Option[Duration] =
      if consumed.get() then None
      else
        received.get() match
          case Some(head) => BasemapRetry.response(head, attempt, retries, clock.instant())
          case None       => result.left.toOption.flatMap(BasemapRetry.network(_, attempt, retries))
    var attempt = BasemapRetry.Attempt(0)
    var result = once()
    var pending = delay(result, attempt)
    while pending.nonEmpty do
      pending.foreach(pause.sleep)
      attempt = BasemapRetry.Attempt.next(attempt)
      result = once()
      pending = delay(result, attempt)
    result

  private def room(store: BasemapStore^, required: Vector[BasemapStore.Bytes]): Either[Problems, Unit] =
    val need = required.iterator.map(bytes => BigInt(BasemapStore.Bytes.rawOf(bytes))).sum
    val minimum = BigInt(BasemapStore.Bytes.rawOf(minimumFree))
    store.usable.left
      .map(_ =>
        NonEmptyVector.one(
          Basemap.Problem.UnreadablePath(
            Basemap.Text("download budget"),
            Basemap.Text("free disk space could not be read")
          )
        )
      )
      .flatMap {
        case Some(free) if BigInt(BasemapStore.Bytes.rawOf(free)) - need < minimum =>
          Left(
            NonEmptyVector.one(
              Basemap.Problem.Space(
                need = BasemapStore.Bytes.lifted(need.min(BigInt(Long.MaxValue)).toLong),
                free = free,
                minimum = minimumFree
              )
            )
          )
        case _ => Right(())
      }

  private def partsRoom(
      store: BasemapStore^,
      parts: Vector[(Key, PmTiles.ByteCount)],
      output: Vector[BasemapStore.Bytes]
  ): Either[Problems, Unit] =
    val required = Vector.newBuilder[BasemapStore.Bytes]
    val pending = parts.iterator
    var failure: Option[Problems] = None
    while pending.hasNext && failure.isEmpty do
      val (key, count) = pending.next()
      store.statKey(key) match
        case Left(problems) => failure = Some(problems)
        case Right(found)   =>
          if !found.exists(stat => BasemapStore.Bytes.rawOf(stat.bytes) == PmTiles.ByteCount.rawOf(count)) then
            required += BasemapStore.Bytes.lift.carried(count)
    failure.toLeft(()).flatMap(_ => room(store, required.result() ++ output))

  private def cacheRoot(layer: Basemap.Layer): Key = layer match
    case Basemap.Layer.Terrain    => Key("terrain-cache")
    case Basemap.Layer.Vector     => Key("vector-cache")
    case Basemap.Layer.Bathymetry => Key("sea-cache")
    case Basemap.Layer.Labels     => Key("labels-cache")

  private def demandState(layer: Basemap.Layer, policy: BasemapService.Demand): DemandState =
    val gap = ceil(1000.0 / BasemapService.Demand.Rate.rawOf(policy.requestsPerSecond).max(0.001)).toLong
    demands.computeIfAbsent(
      layer,
      _ =>
        new DemandState(
          RateGate(clock, Duration.ofMillis(gap)),
          Semaphore(BasemapService.Demand.Concurrency.rawOf(policy.concurrency).max(1), true)
        )
    )

  def demandStatus(
      source: BasemapService.LayerSource,
      store: BasemapStore^
  ): Either[Problems, Option[Basemap.OnDemand]] = source.demand match
    case None         => Right(None)
    case Some(policy) =>
      val state = demandState(source.layer, policy)
      val root = cacheRoot(source.layer)
      state.lock.lockInterruptibly()
      try
        loadCache(store, root, state).map { _ =>
          val entries = state.entries.get().getOrElse(Map.empty)
          val until = state.offlineUntil.get()
          Some(
            Basemap.OnDemand(
              enabled = policy.enabled,
              maxZoom = policy.maximum,
              dir = Basemap.Status.Dir.lifted(
                BasemapStore.Where.rawOf(store.where) + "/" +
                  Basemap.Text.rawOf(Basemap.Text.lift.carried(root))
              ),
              tiles = Basemap.LayerInfo.Tiles.lifted(entries.size.toLong),
              bytes = BasemapStore.Bytes.lifted(entries.valuesIterator.map(_.bytes).sum),
              maxBytes = policy.cacheBytes,
              offlineUntil = Option.when(until > clock.millis())(
                Basemap.OnDemand.OfflineUntil.lifted(Instant.ofEpochMilli(until).toString)
              )
            )
          )
        }
      finally state.lock.unlock()

  def tile(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      zoom: Basemap.Zoom,
      x: Basemap.Tile.Column,
      y: Basemap.Tile.Row
  ): Either[Problems, Option[Basemap.TileAnswer]] =
    source.demand match
      case None => Right(None)
      case Some(policy)
          if policy.enabled == BasemapService.Demand.Enabled.Disabled || PmTiles.Zoom
            .rawOf(zoom) > PmTiles.Zoom.rawOf(policy.maximum) =>
        Right(None)
      case Some(policy) =>
        val state = demandState(source.layer, policy)
        demandTile(source, store, policy, state, zoom, x, y)

  private def demandTile(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      policy: BasemapService.Demand,
      state: DemandState,
      zoom: Basemap.Zoom,
      x: Basemap.Tile.Column,
      y: Basemap.Tile.Row
  ): Either[Problems, Option[Basemap.TileAnswer]] =
    val root = cacheRoot(source.layer)
    val coordinate =
      s"${PmTiles.Zoom.rawOf(zoom).toString}/${PmTiles.TileColumn.rawOf(x).toString}/${PmTiles.TileRow.rawOf(y).toString}"
    val extension = source.layer match
      case Basemap.Layer.Vector     => "mvt"
      case Basemap.Layer.Bathymetry => "png"
      case Basemap.Layer.Terrain    => "webp"
      case Basemap.Layer.Labels     => "mvt"
    val relative = Basemap.Text.lifted("tiles/" + coordinate)
    val tileKey =
      root / Key.lift.parsed(Basemap.Text.lifted(Basemap.Text.rawOf(relative) + "." + extension)).getOrElse(Key.Root)
    val noneKey =
      root / Key.lift.parsed(Basemap.Text.lifted(Basemap.Text.rawOf(relative) + ".none")).getOrElse(Key.Root)
    def answer(bytes: Option[Vector[Byte]]): Option[Basemap.TileAnswer] =
      val mime = source.layer match
        case Basemap.Layer.Vector     => PmTiles.TileType.Mvt.mime
        case Basemap.Layer.Bathymetry => PmTiles.TileType.Png.mime
        case Basemap.Layer.Terrain    => PmTiles.TileType.Webp.mime
        case Basemap.Layer.Labels     => PmTiles.TileType.Mvt.mime
      Some(
        bytes.fold[Basemap.TileAnswer](Basemap.TileAnswer.Empty(mime))(value =>
          Basemap.TileAnswer.Found(value, mime, Basemap.TileAnswer.GzipEncoded.lifted(PmTiles.isGzip(value)))
        )
      )
    def cached(): Either[Problems, Option[Basemap.TileAnswer]] =
      state.lock.lockInterruptibly()
      try
        loadCache(store, root, state).flatMap { _ =>
          val existing = state.entries.get().getOrElse(Map.empty)
          val key =
            if existing.contains(tileKey) then Some(tileKey) else Option.when(existing.contains(noneKey))(noneKey)
          key.fold[Either[Problems, Option[Basemap.TileAnswer]]](Right(None)) { held =>
            store.at(held).read(source.layer).flatMap {
              case Some(bytes) =>
                val tick = state.order.incrementAndGet()
                val _ = state.entries.updateAndGet(
                  _.map(_.updated(held, Cached(bytes = bytes.length.toLong, order = tick)))
                )
                store
                  .touch(held, BasemapStore.Touched.lifted(clock.instant()))
                  .map(_ => answer(Option.when(held != noneKey)(bytes)))
              case None =>
                val _ = state.entries.updateAndGet(_.map(_.removed(held)))
                Right(None)
            }
          }
        }
      finally state.lock.unlock()

    def read(): Either[Problems, Option[Basemap.TileAnswer]] =
      if clock.millis() < state.offlineUntil.get() then
        failed(source, source.url, "the provider is in its offline retry pause")
      else
        remoteTile(source, store, state, zoom, x, y) match
          case Left(problems) =>
            val until = clock.millis() + BasemapService.Demand.Seconds.rawOf(policy.retrySeconds) * 1000L
            val _ = state.offlineUntil.accumulateAndGet(until, (previous, next) => previous.max(next))
            Left(problems)
          case Right(found) =>
            val filtered = (found, source.drop.filter(_ => source.keepAll == Basemap.KeepAll.Trim)) match
              case (Some(bytes), Some(drop)) =>
                VectorTiles
                  .drop(
                    bytes,
                    if PmTiles.isGzip(bytes) then PmTiles.Compression.Gzip else PmTiles.Compression.None,
                    drop
                  )
                  .map(value => Option.when(value.nonEmpty)(value))
              case _ => Right(found)
            filtered.flatMap { bytes =>
              state.lock.lockInterruptibly()
              try
                val key = if bytes.isEmpty then noneKey else tileKey
                store.at(key).write(source.layer, bytes.getOrElse(Vector.empty)).flatMap { _ =>
                  val tick = state.order.incrementAndGet()
                  val _ = state.entries.updateAndGet(
                    _.map(_.updated(key, Cached(bytes = bytes.fold(0L)(_.length.toLong), order = tick)))
                  )
                  evictCache(store, state, BasemapService.Demand.Bytes.rawOf(policy.cacheBytes)).map(_ => answer(bytes))
                }
              finally state.lock.unlock()
            }

    cached().flatMap {
      case hit @ Some(_) => Right(hit)
      case None          =>
        val mine = new Pending
        Option(state.pending.putIfAbsent(tileKey, mine)) match
          case Some(previous) =>
            previous.finished.await()
            previous.result.get().getOrElse(failed(source, source.url, "the tile request did not complete"))
          case None =>
            try
              val result = cached().flatMap {
                case hit @ Some(_) => Right(hit)
                case None          => read()
              }
              mine.result.set(Some(result))
              result
            finally
              mine.finished.countDown()
              val _ = state.pending.remove(tileKey, mine)
    }

  private def loadCache(store: BasemapStore^, root: Key, state: DemandState): Either[Problems, Unit] =
    if state.entries.get().isDefined then Right(())
    else
      def walk(key: Key): Either[Problems, Vector[(Key, BasemapStore.Stat)]] =
        store.statKey(key).flatMap {
          case Some(stat) => Right(Vector(key -> stat))
          case None       =>
            store
              .children(key)
              .flatMap(
                _.foldLeft[Either[Problems, Vector[(Key, BasemapStore.Stat)]]](Right(Vector.empty))((done, child) =>
                  done.flatMap(held => walk(child).map(held ++ _))
                )
              )
        }
      walk(root / Key("tiles")).map { entries =>
        val ordered = entries.sortBy((_, stat) => BasemapStore.Modified.rawOf(stat.modified))
        val cached = ordered.zipWithIndex.map { case ((key, stat), index) =>
          key -> Cached(bytes = BasemapStore.Bytes.rawOf(stat.bytes), order = index.toLong)
        }.toMap
        state.entries.set(Some(cached))
        state.order.set(cached.size.toLong)
      }

  private def evictCache(store: BasemapStore^, state: DemandState, budget: Long): Either[Problems, Unit] =
    var result: Either[Problems, Unit] = Right(())
    var entries = state.entries.get().getOrElse(Map.empty)
    var total = entries.valuesIterator.map(_.bytes.max(1L)).sum
    while total > budget && entries.nonEmpty && result.isRight do
      val (key, entry) = entries.minBy(_._2.order)
      result = store.deleteTree(key).map { _ =>
        entries = entries.removed(key)
        total -= entry.bytes.max(1L)
        state.entries.set(Some(entries))
      }
    result

  private def remoteTile(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      state: DemandState,
      zoom: Basemap.Zoom,
      x: Basemap.Tile.Column,
      y: Basemap.Tile.Row
  ): Either[Problems, Option[Vector[Byte]]] = source.acquisition match
    case BasemapService.Acquisition.Etopo(_) | BasemapService.Acquisition.Gebco(_) =>
      val url = SeaFloorTiles.Tile(zoom, x, y).url(source.url)
      state.requests.acquire()
      try
        followed(source, url, 0, pacing = Some(state.gate), gapFrom = GapFrom.Start).flatMap { response =>
          if response.status == Status(404) then Right(None)
          else if response.status == Status(200) && response.body.size > 0L then
            Right(Some(response.body.toBytes.toVector))
          else failed(source, url, "the bathymetry tile was not available")
        }
      finally state.requests.release()
    case BasemapService.Acquisition.Archive | BasemapService.Acquisition.PhysicalNames(_) =>
      archiveTile(source, store, state, zoom, x, y)

  private def archiveTile(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      state: DemandState,
      zoom: Basemap.Zoom,
      x: Basemap.Tile.Column,
      y: Basemap.Tile.Row
  ): Either[Problems, Option[Vector[Byte]]] =
    def readRemote(remote: Remote): Either[Problems, Option[Vector[Byte]]] =
      val reader = remoteReader(remote.source, remote.first, Some(state), store)
      remote.index.tile(zoom, x, y, reader).left.map(NonEmptyVector.one(_))
    def opened(cache: Basemap.Cache): Either[Problems, Remote] =
      resolved(source).flatMap { chosen =>
        def indexed(first: RangeAnswer): Either[Problems, Remote] =
          PmTiles.Index.open(remoteReader(chosen, first, Some(state), store)).left.map(NonEmptyVector.one(_)).map {
            index =>
              Remote(chosen, source.url, first, index)
          }
        def fresh: Either[Problems, Remote] =
          for
            _ <- store.deleteTree(DemandArchiveCache.root(source.layer))
            first <- ranged(
              chosen,
              start = 0L,
              length = 127L,
              expected = None,
              cancellation = Basemap.Cancellation.never,
              pacing = Some(state)
            )
            wanted = first.total
              .min(PmTilesLayout.Bytes.long(PmTilesLayout.prefix))
              .min(PmTiles.ByteCount.rawOf(PmTiles.ByteCount.lift.carried(largest)))
            prefix <-
              if wanted <= first.bytes.size.toLong then Right(first)
              else
                ranged(
                  chosen,
                  start = first.bytes.size.toLong,
                  length = wanted - first.bytes.size.toLong,
                  expected = Some(first),
                  cancellation = Basemap.Cancellation.never,
                  pacing = Some(state)
                )
                  .map(rest => RangeAnswer(first.bytes ++ rest.bytes, first.total, first.etag))
            remote <- indexed(prefix)
            _ <- DemandArchiveCache.save(
              chosen,
              store,
              DemandArchiveCache.Saved(prefix.bytes, PmTiles.ByteCount.lifted(prefix.total), prefix.etag)
            )
          yield remote
        val saved = cache match
          case Basemap.Cache.Clear => Right(None)
          case Basemap.Cache.Keep  => DemandArchiveCache.load(chosen, store, PmTiles.ByteCount.lift.carried(largest))
        saved
          .flatMap {
            case Some(saved) =>
              indexed(RangeAnswer(saved.head, PmTiles.ByteCount.rawOf(saved.total), saved.etag)).orElse(fresh)
            case None => fresh
          }
          .map { remote =>
            state.remote.set(Some(remote))
            remote
          }
      }
    def described: Either[Problems, Remote] =
      state.remoteLock.lockInterruptibly()
      try state.remote.get().filter(_.requested == source.url).fold(opened(Basemap.Cache.Keep))(Right(_))
      finally state.remoteLock.unlock()
    described.flatMap(readRemote) match
      case Left(problems) if changedArchive(problems) =>
        state.remoteLock.lockInterruptibly()
        val refreshed =
          try
            state.remote.set(None)
            opened(Basemap.Cache.Clear)
          finally state.remoteLock.unlock()
        refreshed.flatMap(readRemote)
      case other => other

  private def changedArchive(problems: Problems): Boolean = problems.head match
    case PmTiles.Problem.Read(damage) => PmTiles.Damage.rawOf(damage).contains("archive version")
    case _                            => false

  private def remoteReader(
      source: BasemapService.LayerSource,
      first: RangeAnswer,
      pacing: Option[DemandState],
      store: BasemapStore^
  ): PmTiles.Reader^ = new PmTiles.Reader:
    def read(offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[PmTiles.Problem, Vector[Byte]] =
      val start = PmTiles.ByteOffset.rawOf(offset)
      val length = PmTiles.ByteCount.rawOf(count)
      val header = PmTiles.parseHeader(first.bytes.take(127))
      def requested: Either[Problems, Vector[Byte]] =
        ranged(
          source,
          start,
          length,
          Some(first),
          Basemap.Cancellation.never,
          pacing
        ).map(_.bytes)
      header.flatMap { header =>
        val leafStart = PmTiles.ByteOffset.rawOf(header.leafOffset)
        val leafEnd = leafStart + PmTiles.ByteCount.rawOf(header.leafLength)
        if start >= leafStart && start < leafEnd && length <= leafEnd - start then
          val key = DemandArchiveCache.root(source.layer) / Key.lift
            .parsed(
              Basemap.Text.lifted(
                s"leaf-${start - leafStart}-$length.bin"
              )
            )
            .getOrElse(Key.Root)
          DemandArchiveCache
            .bounded(store, key, count)
            .flatMap {
              case Some(bytes) if bytes.size.toLong == length => Right(bytes)
              case _                                          =>
                requested.flatMap(bytes => DemandArchiveCache.write(store, key, source.layer, bytes).map(_ => bytes))
            }
            .left
            .map(problems => PmTiles.Problem.Read(PmTiles.Damage.lifted(problems.head.toString)))
        else if start >= 0L && length >= 0L && start <= first.bytes.size.toLong &&
          length <= first.bytes.size.toLong - start && start < PmTiles.ByteOffset.rawOf(header.dataOffset)
        then Right(first.bytes.slice(start.toInt, (start + length).toInt))
        else requested.left.map(problems => PmTiles.Problem.Read(PmTiles.Damage.lifted(problems.head.toString)))
      }

  def transfer(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      dryRun: Basemap.DryRun,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Basemap.LayerFetch] = source.acquisition match
    case BasemapService.Acquisition.Archive                 => archive(source, store, dryRun, cancellation)
    case BasemapService.Acquisition.PhysicalNames(settings) =>
      physicalNames(source, store, settings, dryRun, cancellation)
    case BasemapService.Acquisition.Etopo(settings) => etopo(source, store, settings, dryRun, cancellation)
    case BasemapService.Acquisition.Gebco(settings) => gebco(source, store, settings, dryRun, cancellation)

  private def gebco(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      settings: BasemapService.Gebco,
      dryRun: Basemap.DryRun,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Basemap.LayerFetch] =
    val gap = BasemapService.Etopo.Gap.rawOf(settings.download.gap)
    val minimum = BasemapService.Etopo.Bytes.rawOf(settings.download.minimumFree)
    val each = BasemapService.Etopo.Bytes.rawOf(settings.download.estimate)
    val budget = Raster.Budget.lift.carried(settings.pixels)
    if gap < 0L || minimum < 0L || each <= 0L || BasemapService.Etopo.Bytes.rawOf(
        settings.cacheBytes
      ) <= 0L || !Raster.Budget.admits(width = 256, height = 256, budget = budget)
    then
      Left(
        NonEmptyVector.one(
          Basemap.Problem.UnreadablePath(
            at = Basemap.Text("GEBCO"),
            damage = Basemap.Text("the acquisition or rendering budget is invalid")
          )
        )
      )
    else
      val pins = ConcurrentHashMap[Url, RangeAnswer]()
      val gate = ReentrantLock()
      val pacing = RateGate(clock, Duration.ofMillis(gap))
      val remote = new GebcoSeaFloor.Remote:
        def range(url: Url, offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[Problems, Vector[Byte]] =
          gate.lockInterruptibly()
          try
            ranged(
              source.modify(_.url).setTo(url),
              start = PmTiles.ByteOffset.rawOf(offset),
              length = PmTiles.ByteCount.rawOf(count),
              expected = Option(pins.get(url)),
              cancellation = cancellation,
              gate = Some(pacing)
            ).map { answer =>
              val _ = pins.putIfAbsent(url, RangeAnswer(Vector.empty, answer.total, answer.etag))
              answer.bytes
            }
          finally gate.unlock()
      val fallback = new GebcoSeaFloor.Fallback:
        def tile(coordinate: SeaFloorTiles.Tile): Either[Problems, Option[Vector[Byte]]] =
          gate.lockInterruptibly()
          try
            val url = coordinate.url(source.url)
            if cancellation.state == Basemap.Cancellation.State.Cancelled then
              Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
            else
              followed(source, url, 0, pacing = Some(pacing), cancellation = cancellation).flatMap { response =>
                if response.status == Status(404) then Right(None)
                else if response.status == Status(200) && response.body.size > 0L then
                  Right(Some(response.body.toBytes.toVector))
                else failed(source, url, "the bathymetry edge tile was not available")
              }
          finally gate.unlock()
      for
        plan <- GebcoSeaFloor.plan(source, settings, PmTiles.ByteCount.lift.carried(largest), remote, cancellation)
        need <-
          val read = PmTiles.ByteCount.rawOf(plan.readBytes)
          val count = plan.tiles.size.toLong.max(1L)
          if read < 0L || each > (Long.MaxValue - read) / count / 2L then
            Left(
              NonEmptyVector.one(
                Basemap.Problem.UnreadablePath(
                  at = Basemap.Text("GEBCO"),
                  damage = Basemap.Text("the acquisition estimate exceeds the byte budget")
                )
              )
            )
          else Right(read + each * plan.tiles.size.toLong * 2L)
        result <-
          if dryRun == Basemap.DryRun.DryRun then
            Right(
              Basemap.LayerFetch(
                source.layer,
                Basemap.LayerFetch.Bytes.lift.carried(plan.readBytes),
                None,
                Basemap.LayerFetch.Written.lifted(raw = false)
              )
            )
          else
            store.usable.flatMap { available =>
              available match
                case Some(free) if BasemapStore.Bytes.rawOf(free) - need < minimum =>
                  Left(
                    NonEmptyVector.one(
                      Basemap.Problem.Space(BasemapStore.Bytes.lifted(need), free, BasemapStore.Bytes.lifted(minimum))
                    )
                  )
                case _ =>
                  val versions = plan.parts.map { part =>
                    val held = pins.get(part.url)
                    Json.obj(
                      "url" -> Json.fromString(Basemap.Text.rawOf(Basemap.Text.lift.carried(part.url))),
                      "etag" -> Json.fromString(Basemap.Text.rawOf(Basemap.Text.lift.carried(held.etag))),
                      "total" -> Json.fromLong(held.total)
                    )
                  }
                  val identity = Json.obj(
                    "grid" -> Json.fromString(Basemap.Text.rawOf(Basemap.Text.lift.carried(settings.url))),
                    "fallback" -> Json.fromString(Basemap.Text.rawOf(Basemap.Text.lift.carried(source.url))),
                    "versions" -> Json.arr(versions*)
                  )
                  val work = workKey(source)
                  val root = work / Key.lift
                    .parsed(BasemapService.sha256(writeToString(identity).getBytes(StandardCharsets.UTF_8).toVector))
                    .getOrElse(Key.Root)
                  for
                    _ <- GebcoSeaFloor.download(plan, store, root, remote, cancellation)
                    tiles <- GebcoSeaFloor.build(plan, store, root, settings, budget, fallback, cancellation)
                    archive <- GeneratedArchive
                      .plan(
                        GeneratedArchive.header(
                          plan.region,
                          source.maximum.getOrElse(PmTiles.Zoom(0)),
                          PmTiles.TileType.Png,
                          PmTiles.Compression.None
                        ),
                        tiles,
                        SeaFloorTiles
                          .metadata(source, plan.region, clock.instant(), settings.url, Basemap.Text("GEBCO grid"))
                      )
                      .left
                      .map(NonEmptyVector.one(_))
                    written <- publishGenerated(source, store, archive, cancellation)
                    _ <- store.deleteTree(work)
                  yield written
            }
      yield result

  private def etopo(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      settings: BasemapService.Etopo,
      dryRun: Basemap.DryRun,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Basemap.LayerFetch] =
    for
      region <- PmTilesExtract.bounds(source.bbox)
      coordinates <- SeaFloorTiles
        .plan(region, source.maximum.getOrElse(PmTiles.Zoom(0)), settings.tiles)
        .left
        .map(NonEmptyVector.one(_))
      estimate <-
        val each = BasemapService.Etopo.Bytes.rawOf(settings.estimate)
        val count = coordinates.size.toLong.max(1L)
        if each <= 0L || each > Long.MaxValue / count / 2L || BasemapService.Etopo.Gap.rawOf(
            settings.gap
          ) < 0L || BasemapService.Etopo.Bytes.rawOf(settings.minimumFree) < 0L
        then failed(source, source.url, "the bathymetry acquisition settings are invalid")
        else Right(each * coordinates.size.toLong)
      result <-
        if cancellation.state == Basemap.Cancellation.State.Cancelled then
          Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
        else if dryRun == Basemap.DryRun.DryRun then
          Right(
            Basemap.LayerFetch(
              source.layer,
              Basemap.LayerFetch.Bytes.lifted(estimate),
              None,
              Basemap.LayerFetch.Written.lifted(raw = false)
            )
          )
        else
          val minimum = BasemapService.Etopo.Bytes.rawOf(settings.minimumFree)
          store.usable.flatMap { available =>
            available match
              case Some(free) if BasemapStore.Bytes.rawOf(free) - estimate * 2L < minimum =>
                Left(
                  NonEmptyVector.one(
                    Basemap.Problem
                      .Space(BasemapStore.Bytes.lifted(estimate * 2L), free, BasemapStore.Bytes.lifted(minimum))
                  )
                )
              case _ =>
                val identity = BasemapService.sha256(
                  Basemap.Text.rawOf(Basemap.Text.lift.carried(source.url)).getBytes(StandardCharsets.UTF_8).toVector
                )
                val work = workKey(source)
                val root = work / Key.lift.parsed(identity).getOrElse(Key.Root)
                val gate = RateGate(clock, Duration.ofMillis(BasemapService.Etopo.Gap.rawOf(settings.gap)))
                val tiles = Vector.newBuilder[GeneratedArchive.Tile]
                val pending = coordinates.iterator
                var result: Either[Problems, Unit] = Right(())
                while pending.hasNext && result.isRight do
                  val coordinate = pending.next()
                  result = etopoTile(source, store, root, coordinate, gate, cancellation).map(_.foreach(tiles += _))
                result.flatMap { _ =>
                  GeneratedArchive
                    .plan(
                      template = GeneratedArchive.header(
                        region,
                        source.maximum.getOrElse(PmTiles.Zoom(0)),
                        PmTiles.TileType.Png,
                        PmTiles.Compression.None
                      ),
                      tiles = tiles.result(),
                      metadata = SeaFloorTiles.metadata(
                        source,
                        region,
                        clock.instant(),
                        source.url,
                        Basemap.Text("ETOPO1 (Mapzen terrain tiles)")
                      )
                    )
                    .left
                    .map(NonEmptyVector.one(_))
                    .flatMap(plan => publishGenerated(source, store, plan, cancellation))
                    .flatMap { written =>
                      store.deleteTree(work).map(_ => written)
                    }
                }
          }
    yield result

  private def etopoTile(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      root: Key,
      coordinate: SeaFloorTiles.Tile,
      gate: RateGate,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Option[GeneratedArchive.Tile]] =
    val key = root / coordinate.key
    val missing = root / coordinate.missing
    def descriptor(bytes: Vector[Byte]): Option[GeneratedArchive.Tile] = Some(
      GeneratedArchive.Tile.staged(coordinate.id, key, bytes)
    )
    if cancellation.state == Basemap.Cancellation.State.Cancelled then
      Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
    else
      store.statKey(key).flatMap {
        case Some(stat)
            if BasemapStore.Bytes.rawOf(stat.bytes) <= 0L || BasemapStore.Bytes.rawOf(stat.bytes) > PmTiles.ByteCount
              .rawOf(PmTiles.ByteCount.lift.carried(largest)) =>
          failed(
            source,
            coordinate.url(source.url),
            "the staged bathymetry tile exceeds the response budget or is empty"
          )
        case Some(_) =>
          store
            .at(key)
            .read(source.layer)
            .flatMap(
              _.toRight(
                NonEmptyVector.one(
                  Basemap.Problem
                    .UnreadablePath(Basemap.Text.lift.carried(key), Basemap.Text("the staged tile disappeared"))
                )
              )
            )
            .map(descriptor)
        case None =>
          store.statKey(missing).flatMap {
            case Some(stat) if BasemapStore.Bytes.rawOf(stat.bytes) == 0L => Right(None)
            case Some(_) => failed(source, coordinate.url(source.url), "the staged missing-tile marker is not empty")
            case None    =>
              if cancellation.state == Basemap.Cancellation.State.Cancelled then
                Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
              else
                val url = coordinate.url(source.url)
                followed(source, url, 0, pacing = Some(gate), cancellation = cancellation).flatMap { response =>
                  if response.status == Status(404) then
                    store.at(missing).write(source.layer, Vector.empty).map(_ => None)
                  else if response.status != Status(200) || response.body.size == 0L then
                    failed(source, url, "the bathymetry tile was not available")
                  else
                    val bytes = response.body.toBytes.toVector
                    store.at(key).write(source.layer, bytes).map(_ => descriptor(bytes))
                }
          }
      }

  private def physicalNames(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      settings: BasemapService.Names,
      dryRun: Basemap.DryRun,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Basemap.LayerFetch] =
    PmTilesExtract.bounds(source.bbox).flatMap { region =>
      if cancellation.state == Basemap.Cancellation.State.Cancelled then
        Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
      else if dryRun == Basemap.DryRun.DryRun then
        Right(
          Basemap.LayerFetch(
            layer = source.layer,
            bytes = Basemap.LayerFetch.Bytes.lift.carried(settings.estimate),
            sha256 = None,
            written = Basemap.LayerFetch.Written.lifted(raw = false)
          )
        )
      else
        val labels = Vector.newBuilder[NaturalEarth.Label]
        val files = settings.files.iterator
        var result: Either[Problems, Unit] = room(store, Vector(BasemapStore.Bytes.lift.carried(settings.bytes)))
        while files.hasNext && result.isRight do
          val file = files.next()
          val name = BasemapService.Names.File.rawOf(file)
          val url = Url.lift.carried(
            Basemap.Text.lifted(
              Basemap.Text.rawOf(Basemap.Text.lift.carried(source.url)).replace("{file}", name)
            )
          )
          result =
            if cancellation.state == Basemap.Cancellation.State.Cancelled then
              Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
            else
              followed(source, url, 0, cancellation = cancellation).flatMap { response =>
                if response.status != Status(200) then failed(source, url, "the Natural Earth file was not available")
                else
                  Try(readFromString[Json](response.body.text)).toEither.left
                    .map(_ =>
                      NonEmptyVector.one(
                        Basemap.Problem.UnreadablePath(
                          at = Basemap.Text.lifted(name),
                          damage = Basemap.Text("the Natural Earth file is not valid JSON")
                        )
                      )
                    )
                    .flatMap(document =>
                      NaturalEarth
                        .parse(
                          file = Basemap.Text.lifted(name),
                          document = document,
                          maximum = NaturalEarth.FeatureLimit.lift.carried(settings.features)
                        )
                        .left
                        .map(NonEmptyVector.one(_))
                    )
                    .map { parsed =>
                      labels ++= parsed
                      ()
                    }
              }
        result.flatMap { _ =>
          val kept = labels.result().filter(NaturalEarth.within(_, region))
          val limits = NaturalEarthTiles.Limits(
            tiles = NaturalEarthTiles.Limits.Tiles.lift.carried(settings.tiles),
            bytes = NaturalEarthTiles.Limits.Bytes.lift.carried(settings.bytes)
          )
          for
            tiles <- NaturalEarthTiles
              .generate(kept, source.maximum.getOrElse(PmTiles.Zoom(0)), limits, cancellation)
              .left
              .map(NonEmptyVector.one(_))
            plan <- NaturalEarthArchive
              .plan(source = source, region = region, labels = kept, tiles = tiles, fetched = clock.instant())
              .left
              .map(NonEmptyVector.one(_))
            written <- publishGenerated(source = source, store = store, plan = plan, cancellation = cancellation)
          yield written
        }
    }

  private def publishGenerated(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      plan: GeneratedArchive.Plan,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Basemap.LayerFetch] =
    val digest = MessageDigest.getInstance("SHA-256")
    val producer = new BasemapStore.Producer:
      def produce(writer: BasemapStore.Writer^): Either[Problems, Unit] =
        val hashing = new BasemapStore.Writer:
          def append(bytes: Vector[Byte]): Either[Problems, Unit] =
            if cancellation.state == Basemap.Cancellation.State.Cancelled then
              Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
            else
              bytes.foreach(byte => digest.update(byte))
              writer.append(bytes)
        val parts = Iterator(GeneratedArchive.Part.Inline(plan.head)) ++ plan.contents.iterator ++
          Iterator(GeneratedArchive.Part.Inline(plan.metadata), GeneratedArchive.Part.Inline(plan.leaves))
        var result: Either[Problems, Unit] = Right(())
        while parts.hasNext && result.isRight do
          if cancellation.state == Basemap.Cancellation.State.Cancelled then
            result = Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
          else
            result = parts.next() match
              case GeneratedArchive.Part.Inline(bytes)                 => hashing.append(bytes)
              case GeneratedArchive.Part.Staged(key, length, expected) =>
                val partDigest = MessageDigest.getInstance("SHA-256")
                val count = AtomicLong(0L)
                val damaged = NonEmptyVector.one(
                  Basemap.Problem.UnreadablePath(
                    at = Basemap.Text.lift.carried(key),
                    damage = Basemap.Text("the staged tile changed after archive planning")
                  )
                )
                val checking = new BasemapStore.Writer:
                  def append(bytes: Vector[Byte]): Either[Problems, Unit] =
                    if count.addAndGet(bytes.size.toLong) > PmTiles.Entry.Length.rawOf(length).toLong then Left(damaged)
                    else
                      bytes.foreach(byte => partDigest.update(byte))
                      hashing.append(bytes)
                store.at(key).copyTo(source.layer, checking, block).flatMap { _ =>
                  val actual = GeneratedArchive.Tile.Sha256.lift.carried(
                    Basemap.Text.lifted(
                      partDigest.digest().map(byte => f"${byte & 0xff}%02x").mkString
                    )
                  )
                  Either.cond(
                    count.get() == PmTiles.Entry.Length.rawOf(length).toLong && actual == expected,
                    (),
                    damaged
                  )
                }
        result
    val written = room(store, Vector(BasemapStore.Bytes.lift.carried(plan.bytes))).flatMap { _ =>
      source.destination match
        case None      => store.writeStreaming(source.layer, producer)
        case Some(key) => store.at(key).writeStreaming(source.layer, producer)
    }
    written.map { _ =>
      Basemap.LayerFetch(
        layer = source.layer,
        bytes = plan.bytes,
        sha256 = Some(Basemap.Text.lifted(digest.digest().map(byte => f"${byte & 0xff}%02x").mkString)),
        written = Basemap.LayerFetch.Written.lifted(raw = true)
      )
    }

  private def archive(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      dryRun: Basemap.DryRun,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Basemap.LayerFetch] =
    resolved(source, cancellation).flatMap { chosen =>
      ranged(chosen, start = 0L, length = 127L, expected = None, cancellation = cancellation).flatMap { first =>
        val reader = new PmTiles.Reader:
          def read(offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[PmTiles.Problem, Vector[Byte]] =
            ranged(
              chosen,
              start = PmTiles.ByteOffset.rawOf(offset),
              length = PmTiles.ByteCount.rawOf(count),
              expected = Some(first),
              cancellation = cancellation
            )
              .map(_.bytes)
              .left
              .map(problems => PmTiles.Problem.Read(PmTiles.Damage.lifted(problems.head.toString)))
        val planned = for
          index <- PmTiles.Index.open(reader)
          entries <- index.entries(reader, chosen.maximum.getOrElse(index.header.maxZoom))
          metadata <-
            if PmTiles.ByteCount.rawOf(index.header.metadataLength) == 0L then Right(Vector.empty[Byte])
            else reader.read(index.header.metadataOffset, index.header.metadataLength)
        yield (index, entries, metadata)
        planned.left.map(NonEmptyVector.one(_)).flatMap { (index, entries, originalMetadata) =>
          val metadata = annotated(chosen, index.header, originalMetadata)
          PmTilesExtract
            .plan(
              index,
              entries,
              metadata,
              chosen.bbox,
              chosen.maximum.getOrElse(index.header.maxZoom),
              PmTiles.ByteCount.lift.carried(largest),
              chosen.minimum
            )
            .flatMap { plan =>
              dryRun match
                case Basemap.DryRun.DryRun =>
                  Right(
                    Basemap.LayerFetch(
                      chosen.layer,
                      Basemap.LayerFetch.Bytes.lift.carried(plan.bytes),
                      None,
                      Basemap.LayerFetch.Written.lifted(raw = false)
                    )
                  )
                case Basemap.DryRun.Apply =>
                  chosen.drop
                    .filter(_ => chosen.keepAll == Basemap.KeepAll.Trim && chosen.layer == Basemap.Layer.Vector) match
                    case Some(drop) if Basemap.VectorDrop.rawOf(drop).trim.nonEmpty =>
                      thinned(chosen, store, index, first, plan, metadata, drop, cancellation)
                    case _ => staged(chosen, store, index, first, plan, cancellation)
            }
        }
      }
    }

  private def annotated(
      source: BasemapService.LayerSource,
      header: PmTiles.Header,
      metadata: Vector[Byte]
  ): Vector[Byte] =
    if source.drop.isEmpty then metadata
    else
      val original = PmTiles
        .decompress(metadata, header.internalCompression)
        .toOption
        .flatMap(bytes => Try(readFromString[Json](Content.ofVector(bytes).text)).toOption)
        .flatMap(_.asObject)
        .toVector
        .flatMap(_.fields)
        .filterNot(_._1 == "histmersion")
      val url = Basemap.Text.rawOf(Basemap.Text.lift.carried(source.url))
      val mine = Json.obj(
        "layer" -> Json.fromString(Basemap.Layer.Wire.rawOf(source.layer.wire)),
        "source" -> Json.fromString(url),
        "build" -> Json.fromString(url.split('/').lastOption.getOrElse(url)),
        "bbox" -> Json.fromString(Basemap.Status.Bbox.rawOf(source.bbox)),
        "maxZoom" -> Json.fromInt(PmTiles.Zoom.rawOf(source.maximum.getOrElse(header.maxZoom))),
        "keepAll" -> Json.fromBoolean(source.keepAll == Basemap.KeepAll.KeepAll),
        "drop" -> source.drop.fold[Json](Json.Null)(drop => Json.fromString(Basemap.VectorDrop.rawOf(drop))),
        "fetchedAt" -> Json.fromString(clock.instant().toString)
      )
      PmTiles.compress(
        writeToString(Json.obj((original :+ ("histmersion" -> mine))*)).getBytes(StandardCharsets.UTF_8).toVector,
        header.internalCompression
      )

  private def workKey(source: BasemapService.LayerSource): Key = source.destination match
    case Some(key) =>
      Basemap.Focus.work(
        Basemap.Focus.Name.lifted(Basemap.Text.rawOf(Basemap.Text.lift.carried(key.name)).stripSuffix(".pmtiles"))
      )
    case None =>
      Key.lift
        .parsed(Basemap.Text.lifted("." + Basemap.Layer.Wire.rawOf(source.layer.wire) + ".part"))
        .getOrElse(Key.Root)

  private def workIdentity(source: BasemapService.LayerSource, first: RangeAnswer): Basemap.Text =
    val identity = Json.obj(
      "url" -> Json.fromString(Basemap.Text.rawOf(Basemap.Text.lift.carried(source.url))),
      "etag" -> Json.fromString(Basemap.Text.rawOf(Basemap.Text.lift.carried(first.etag))),
      "total" -> Json.fromLong(first.total),
      "bbox" -> Json.fromString(Basemap.Status.Bbox.rawOf(source.bbox)),
      "minimum" -> source.minimum.fold[Json](Json.Null)(zoom => Json.fromInt(PmTiles.Zoom.rawOf(zoom))),
      "maximum" -> source.maximum.fold[Json](Json.Null)(zoom => Json.fromInt(PmTiles.Zoom.rawOf(zoom))),
      "keepAll" -> Json.fromBoolean(source.keepAll == Basemap.KeepAll.KeepAll),
      "drop" -> source.drop.fold[Json](Json.Null)(drop => Json.fromString(Basemap.VectorDrop.rawOf(drop)))
    )
    BasemapService.sha256(writeToString(identity).getBytes(StandardCharsets.UTF_8).toVector)

  final private case class Thinned(chunk: PmTilesExtract.Chunk, key: Key, length: PmTiles.ByteCount)
  final private case class Thinning(chunk: PmTilesExtract.Chunk, raw: Key, cut: Key)

  private def thinningRoom(
      store: BasemapStore^,
      parts: Vector[Thinning],
      output: BasemapStore.Bytes
  ): Either[Problems, Unit] =
    val raw = Vector.newBuilder[(Key, PmTiles.ByteCount)]
    val cuts = Vector.newBuilder[BasemapStore.Bytes]
    val pending = parts.iterator
    var failure: Option[Problems] = None
    while pending.hasNext && failure.isEmpty do
      val part = pending.next()
      store.statKey(part.cut) match
        case Left(problems) => failure = Some(problems)
        case Right(None)    =>
          raw += ((part.raw, part.chunk.count))
          cuts += BasemapStore.Bytes.lift.carried(part.chunk.count)
        case Right(Some(_)) => ()
    failure.toLeft(()).flatMap { _ =>
      partsRoom(store, raw.result(), cuts.result() :+ output)
    }

  private def thinned(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      index: PmTiles.Index,
      first: RangeAnswer,
      plan: PmTilesExtract.Plan,
      metadata: Vector[Byte],
      drop: Basemap.VectorDrop,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Basemap.LayerFetch] =
    val work = workKey(source)
    val identity = workIdentity(source, first)
    val root = work / Key.lift.parsed(identity).getOrElse(Key.Root)
    val contents = plan.entries
      .map(entry =>
        PmTilesExtract.Chunk(entry.offset, PmTiles.ByteCount.lifted(PmTiles.Entry.Length.rawOf(entry.length).toLong))
      )
      .distinct
      .sortBy(chunk => PmTiles.ByteOffset.rawOf(chunk.offset))
    val pending = contents.map { chunk =>
      val name =
        Key.lift.parsed(Basemap.Text.lifted(PmTiles.ByteOffset.rawOf(chunk.offset).toString)).getOrElse(Key.Root)
      Thinning(chunk, root / Key("raw") / name, root / Key("cut") / name)
    }
    val output = BasemapStore.Bytes.lift.carried(plan.bytes)
    val processed = thinningRoom(store, pending, output).flatMap { _ =>
      val completed = Vector.newBuilder[Thinned]
      val remaining = pending.iterator
      var result: Either[Problems, Unit] = Right(())
      while remaining.hasNext && result.isRight do
        val part = remaining.next()
        val next = locally {
          val chunk = part.chunk
          val rawKey = part.raw
          val cutKey = part.cut
          val producer = new BasemapStore.Producer:
            def produce(writer: BasemapStore.Writer^): Either[Problems, Unit] = streamRange(
              source,
              start = PmTiles.ByteOffset.rawOf(index.header.dataOffset) + PmTiles.ByteOffset.rawOf(chunk.offset),
              length = PmTiles.ByteCount.rawOf(chunk.count),
              expected = first,
              cancellation = cancellation,
              writer = writer,
              digest = None
            )
          if cancellation.state == Basemap.Cancellation.State.Cancelled then
            Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
          else
            store.statKey(cutKey).flatMap {
              case Some(stat) => Right(Thinned(chunk, cutKey, PmTiles.ByteCount.lift.carried(stat.bytes)))
              case None       =>
                store.statKey(rawKey).flatMap { existing =>
                  val downloaded =
                    if existing
                        .exists(stat => BasemapStore.Bytes.rawOf(stat.bytes) == PmTiles.ByteCount.rawOf(chunk.count))
                    then Right(())
                    else
                      room(
                        store,
                        Vector(
                          BasemapStore.Bytes.lift.carried(chunk.count),
                          BasemapStore.Bytes.lift.carried(chunk.count),
                          output
                        )
                      )
                        .flatMap(_ => store.at(rawKey).writeStreaming(source.layer, producer))
                  downloaded.flatMap(_ => store.at(rawKey).read(source.layer)).flatMap {
                    case None        => failed(source, source.url, "a completed tile part is missing")
                    case Some(bytes) =>
                      VectorTiles.drop(bytes, index.header.tileCompression, drop).flatMap { filtered =>
                        room(store, Vector(BasemapStore.Bytes.lifted(filtered.size.toLong), output)).flatMap { _ =>
                          store
                            .at(cutKey)
                            .write(source.layer, filtered)
                            .map(_ => Thinned(chunk, cutKey, PmTiles.ByteCount.lifted(filtered.length.toLong)))
                        }
                      }
                  }
                }
            }
        }
        result = next.map { value =>
          completed += value
          ()
        }
      result.map(_ => completed.result())
    }
    processed.flatMap { parts =>
      var position = 0L
      val offsets = parts.map { part =>
        val at = position
        position += PmTiles.ByteCount.rawOf(part.length)
        part.chunk -> (PmTiles.ByteOffset.lifted(at), part.length)
      }.toMap
      val entries = plan.entries.flatMap { entry =>
        val (offset, length) = offsets(
          PmTilesExtract.Chunk(entry.offset, PmTiles.ByteCount.lifted(PmTiles.Entry.Length.rawOf(entry.length).toLong))
        )
        Option.when(PmTiles.ByteCount.rawOf(length) > 0L)(
          entry
            .modify(_.offset)
            .setTo(offset)
            .modify(_.length)
            .setTo(PmTiles.Entry.Length.lifted(PmTiles.ByteCount.rawOf(length).toInt))
        )
      }
      PmTilesExtract.repack(index.header, entries, metadata, source, PmTiles.ByteCount.lift.carried(largest)).flatMap {
        packed =>
          publish(
            source,
            store,
            packed,
            parts.filter(part => PmTiles.ByteCount.rawOf(part.length) > 0L).map(_.key),
            work,
            cancellation
          )
      }
    }

  private def staged(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      index: PmTiles.Index,
      first: RangeAnswer,
      plan: PmTilesExtract.Plan,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Basemap.LayerFetch] =
    val work = workKey(source)
    val identity = workIdentity(source, first)
    val root = work / Key.lift.parsed(identity).getOrElse(Key.Root)
    val parts = plan.chunks.map { chunk =>
      val name = Basemap.Text.lifted(
        PmTiles.ByteOffset.rawOf(chunk.offset).toString + "-" + PmTiles.ByteCount.rawOf(chunk.count).toString
      )
      (chunk, root / Key.lift.parsed(name).getOrElse(Key.Root))
    }
    val output = BasemapStore.Bytes.lift.carried(plan.bytes)
    val downloaded = partsRoom(store, parts.map((chunk, key) => (key, chunk.count)), Vector(output)).flatMap { _ =>
      parts.foldLeft[Either[Problems, Unit]](Right(())) { case (done, (chunk, key)) =>
        done.flatMap { _ =>
          if cancellation.state == Basemap.Cancellation.State.Cancelled then
            Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
          else
            store.statKey(key).flatMap { existing =>
              if existing.exists(stat => BasemapStore.Bytes.rawOf(stat.bytes) == PmTiles.ByteCount.rawOf(chunk.count))
              then Right(())
              else
                val producer = new BasemapStore.Producer:
                  def produce(writer: BasemapStore.Writer^): Either[Problems, Unit] = streamRange(
                    source,
                    start = PmTiles.ByteOffset.rawOf(index.header.dataOffset) + PmTiles.ByteOffset.rawOf(chunk.offset),
                    length = PmTiles.ByteCount.rawOf(chunk.count),
                    expected = first,
                    cancellation = cancellation,
                    writer = writer,
                    digest = None
                  )
                room(store, Vector(BasemapStore.Bytes.lift.carried(chunk.count), output))
                  .flatMap(_ => store.at(key).writeStreaming(source.layer, producer))
            }
        }
      }
    }
    downloaded.flatMap(_ => publish(source, store, plan, parts.map(_._2), work, cancellation))

  private def publish(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      plan: PmTilesExtract.Plan,
      parts: Vector[Key],
      work: Key,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Basemap.LayerFetch] =
    val digest = MessageDigest.getInstance("SHA-256")
    val producer = new BasemapStore.Producer:
      def produce(writer: BasemapStore.Writer^): Either[Problems, Unit] =
        val hashing = new BasemapStore.Writer:
          def append(bytes: Vector[Byte]): Either[Problems, Unit] =
            if cancellation.state == Basemap.Cancellation.State.Cancelled then
              Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
            else
              bytes.foreach(byte => digest.update(byte))
              writer.append(bytes)
        hashing.append(plan.prefix).flatMap { _ =>
          parts.foldLeft[Either[Problems, Unit]](Right(())) { (done, key) =>
            done.flatMap(_ => store.at(key).copyTo(source.layer, hashing, block))
          }
        }
    room(store, Vector(BasemapStore.Bytes.lift.carried(plan.bytes)))
      .flatMap(_ => store.writeStreaming(source.layer, producer))
      .flatMap { _ =>
        store.deleteTree(work).map { _ =>
          Basemap.LayerFetch(
            source.layer,
            Basemap.LayerFetch.Bytes.lift.carried(plan.bytes),
            Some(Basemap.Text.lifted(digest.digest().map(byte => f"${byte & 0xff}%02x").mkString)),
            Basemap.LayerFetch.Written.lifted(raw = true)
          )
        }
      }
  final private case class RangeAnswer(bytes: Vector[Byte], total: Long, etag: Header.Value)

  private def ranged(
      source: BasemapService.LayerSource,
      start: Long,
      length: Long,
      expected: Option[RangeAnswer],
      cancellation: Basemap.Cancellation^,
      pacing: Option[DemandState] = None,
      gate: Option[RateGate] = None
  ): Either[Problems, RangeAnswer] =
    val end = start + length - 1L
    val headers = Vector(
      Header(
        Header.Name("Range"),
        Header.Value.lift.carried(Basemap.Text.lifted(s"bytes=${start.toString}-${end.toString}"))
      )
    ) ++ expected.map(answer => Header(Header.Name("If-Match"), answer.etag))
    if cancellation.state == Basemap.Cancellation.State.Cancelled then
      Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
    else
      val response = pacing match
        case None        => followed(source, source.url, 0, headers, pacing = gate, cancellation = cancellation)
        case Some(state) =>
          state.requests.acquire()
          try
            followed(
              source,
              source.url,
              0,
              headers,
              pacing = Some(state.gate),
              gapFrom = GapFrom.Start,
              cancellation = cancellation
            )
          finally state.requests.release()
      response.flatMap { response =>
        val contentRange =
          response
            .header(Header.Name("Content-Range"))
            .map(value => Basemap.Text.rawOf(Basemap.Text.lift.carried(value)))
        val total = contentRange.flatMap(_.split('/').lastOption).flatMap(_.toLongOption)
        val etag = response.header(Header.Name("ETag"))
        (total, etag) match
          case (Some(size), Some(tag))
              if response.status == Status(206) && size > end && contentRange.contains(
                s"bytes ${start.toString}-${end.toString}/${size.toString}"
              ) && response.body.size == length && expected
                .forall(answer => answer.total == size && answer.etag == tag) =>
            Right(RangeAnswer(response.body.toBytes.toVector, size, tag))
          case _ => failed(source, source.url, "the range answer has the wrong length, range or archive version")
      }

  private def streamRange(
      source: BasemapService.LayerSource,
      start: Long,
      length: Long,
      expected: RangeAnswer,
      cancellation: Basemap.Cancellation^,
      writer: BasemapStore.Writer^,
      digest: Option[MessageDigest]
  ): Either[Problems, Unit] =
    val end = start + length - 1L
    val headers = Vector(
      Header(
        Header.Name("Range"),
        Header.Value.lift.carried(Basemap.Text.lifted(s"bytes=${start.toString}-${end.toString}"))
      ),
      Header(Header.Name("If-Match"), expected.etag)
    )
    val consumed = AtomicBoolean(false)
    def follow(url: Url, hops: Int): Either[Problems, Unit] =
      if cancellation.state == Basemap.Cancellation.State.Cancelled then
        Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
      else
        val received = AtomicReference[Option[Response]](None)
        retried(source, cancellation, received, consumed) {
          admitted(source, url).flatMap { at =>
            val consumer = new Response.Consumer:
              def consume(head: Response, chunks: Files.Chunks^): Either[Problems, Unit] =
                received.set(Some(head))
                head.redirect(url) match
                  case Some(_) if hops >= 5 => failed(source, url, "the redirect chain is too long")
                  case Some(next)           => follow(next, hops + 1)
                  case None                 =>
                    val range = head
                      .header(Header.Name("Content-Range"))
                      .map(value => Basemap.Text.rawOf(Basemap.Text.lift.carried(value)))
                    if head.status != Status(206) || !head.header(Header.Name("ETag")).contains(expected.etag) ||
                      !range.contains(s"bytes ${start.toString}-${end.toString}/${expected.total.toString}")
                    then failed(source, url, "the range answer has the wrong length, range or archive version")
                    else
                      consumed.set(true)
                      val count = AtomicLong(0L)
                      var done = false
                      var result: Either[Problems, Unit] = Right(())
                      while !done && result.isRight do
                        if cancellation.state == Basemap.Cancellation.State.Cancelled then
                          result = Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
                        else
                          chunks.next() match
                            case Left(problems)       => result = Left(problems)
                            case Right(None)          => done = true
                            case Right(Some(content)) =>
                              val size = count.addAndGet(content.size)
                              if size > length then result = failed(source, url, "the range body exceeds its length")
                              else
                                val bytes = content.toBytes.toVector
                                digest.foreach(value => bytes.foreach(byte => value.update(byte)))
                                result = writer.append(bytes)
                      result.flatMap { _ =>
                        if count.get() == length then Right(())
                        else failed(source, url, "the range body ended before its length")
                      }
            extractionGate.enter()
            try
              if cancellation.state == Basemap.Cancellation.State.Cancelled then
                Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
              else http.stream(request(url, headers), at, largest, consumer)
            finally extractionGate.completed()
          }
        }
    follow(source.url, 0)

  private def resolved(
      source: BasemapService.LayerSource,
      cancellation: Basemap.Cancellation^ = Basemap.Cancellation.never
  ): Either[Problems, BasemapService.LayerSource] =
    source.listing match
      case None          => Right(source)
      case Some(listing) =>
        followed(source, listing.url, 0, cancellation = cancellation).flatMap { answer =>
          if answer.status.family != Status.Family.Success then failed(source, listing.url, "the build listing failed")
          else
            val builds = Try(readFromString[Json](answer.body.text)).toOption
              .flatMap(_.asArray)
              .toVector
              .flatten
              .flatMap(_.asObject.flatMap(_("key")).flatMap(_.asString))
              .filter(_.endsWith(".pmtiles"))
              .sorted
            val asked = Basemap.Text.rawOf(listing.build).trim
            val chosen: Option[String] =
              if asked.isEmpty || asked.equalsIgnoreCase("latest") then builds.lastOption else Some(asked)
            chosen match
              case None        => failed(source, listing.url, "the build listing contains no PMTiles build")
              case Some(build) =>
                Right(
                  source
                    .modify(_.url)
                    .setTo(
                      Url.lift.carried(
                        Basemap.Text
                          .lifted(Basemap.Text.rawOf(Basemap.Text.lift.carried(source.url)).replace("{build}", build))
                      )
                    )
                )
        }

  private def request(url: Url, headers: Vector[Header]): Request =
    Request.get(url).modify(_.headers).setTo(headers).modify(_.timeout).setTo(timeout)

  @tailrec private def followed(
      source: BasemapService.LayerSource,
      url: Url,
      hops: Int,
      headers: Vector[Header] = Vector.empty,
      pacing: Option[RateGate] = None,
      gapFrom: GapFrom = GapFrom.Completion,
      cancellation: Basemap.Cancellation^ = Basemap.Cancellation.never
  ): Either[Problems, Response] =
    val received = AtomicReference[Option[Response]](None)
    val consumed = AtomicBoolean(false)
    val answer = retried(source, cancellation, received, consumed) {
      admitted(source, url).flatMap { at =>
        pacing.getOrElse(extractionGate).enter()
        try
          if cancellation.state == Basemap.Cancellation.State.Cancelled then
            Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
          else
            http.download(request(url, headers), at, largest).map { response =>
              received.set(Some(response))
              response
            }
        finally if gapFrom == GapFrom.Completion then pacing.getOrElse(extractionGate).completed()
      }
    }
    answer match
      case Left(problems)  => Left(problems)
      case Right(response) =>
        response.redirect(url) match
          case Some(_) if hops >= 5 => failed(source, url, "the redirect chain is too long")
          case Some(next)           => followed(source, next, hops + 1, headers, pacing, gapFrom, cancellation)
          case None                 => Right(response)

  private def admitted(source: BasemapService.LayerSource, url: Url): Either[Problems, Address] =
    if grants.reaches(url) != Url.Coverage.Within || url.transport != Some(Url.Transport.Https) then
      refused(source, url)
    else
      url.host match
        case None       => refused(source, url)
        case Some(host) =>
          http.addresses(host).flatMap {
            case first +: others if (first +: others).forall(_.reach == Address.Reach.Public) => Right(first)
            case _                                                                            => refused(source, url)
          }

  private def refused[A](source: BasemapService.LayerSource, url: Url): Either[Problems, A] =
    Left(
      NonEmptyVector.one(
        Basemap.Problem.FetchRefused(url, Basemap.Text.lifted(Basemap.Layer.File.rawOf(source.layer.file)))
      )
    )

  private def failed[A](source: BasemapService.LayerSource, url: Url, damage: String): Either[Problems, A] =
    Left(
      NonEmptyVector.one(
        Basemap.Problem.FetchFailed(
          url,
          at = Basemap.Text.lifted(Basemap.Layer.File.rawOf(source.layer.file)),
          damage = Basemap.Text.lifted(damage)
        )
      )
    )

object HttpBasemapFetch:
  type Gap = Gap.T
  object Gap extends Newtype[Long, Pure]:
    private[basemap] def rawOf(gap: Gap): Long = unwrap(gap)

  trait Wait extends SharedCapability:
    def sleep(duration: Duration): Unit

  object Wait:
    def thread: Wait = new Wait:
      def sleep(duration: Duration): Unit = Thread.sleep(duration)

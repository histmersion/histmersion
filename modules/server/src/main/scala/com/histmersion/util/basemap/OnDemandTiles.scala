package com.histmersion
package util.basemap
import com.histmersion.api.json.NewtypeCodecs.given
import com.histmersion.util.json.RawJson.*
import hearth.kindlings.jsoniterjson.Json
import com.histmersion.util.json.RawJson
import com.histmersion.util.problem.Problem
import com.histmersion.util.problem.ProblemLog
import com.histmersion.util.problem.Text.sentence

import com.histmersion.{ByteCount, ByteOffset}
import com.histmersion.config.BasemapOnDemandConfig
import com.histmersion.util.storage.{ByteSource, Store}

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.{CompletableFuture, ConcurrentHashMap, Semaphore, TimeUnit}
import com.histmersion.api.basemap.Basemap
import io.github.iltotore.iron.constraint.any.Pure
import scala.annotation.nowarn
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Global, "pending G15 (no globals; everything from config)")
@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
final class OnDemandTiles(
    val store: Store,
    cfg: () => BasemapOnDemandConfig,
    source: OnDemandTiles.Source,
    http: () => RangeHttp,
    now: () => OnDemandTiles.Instant = () => OnDemandTiles.Instant(System.currentTimeMillis()),
    sleep: BasemapFetch.Pace.GapMs => Unit = ms => Thread.sleep(ms.value),
    ext: DiskLru.Ext = DiskLru.Ext("webp"),
    transform: PmTiles.TileBytes => Either[Problem, Option[PmTiles.TileBytes]] = b => Right(Some(b))
)(using clock: java.time.Clock):

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def planetUrl(): RangeHttp.Url = source match
    case OnDemandTiles.Source.Planet(u)   => u()
    case OnDemandTiles.Source.Template(u) => RangeHttp.Url(u().value)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val cache: DiskLru =
    DiskLru(store.sub(OnDemandTiles.Tiles), () => DiskLru.MaxBytes((cfg().cacheGb.value * 1e9).toLong), ext)(using
      clock
    )
  private val remoteFiles = store.sub(OnDemandTiles.Remote)

  private def done(written: Either[Store.Error, ?]): Unit =
    written.left.foreach(e => throw IOException(e.message.sentence))

  final private case class Remote(
      url: RangeHttp.Url,
      header: PmTiles.Header,
      root: Vector[PmTiles.Entry],
      file: RemoteFile
  )

  @volatile private var remote: Option[Remote] = None
  @volatile private var offlineUntil = 0L
  private var nextStart = 0L
  private val leaves = ConcurrentHashMap[Long, Vector[PmTiles.Entry]]()
  private val inflight =
    ConcurrentHashMap[String, CompletableFuture[Either[Problem, Option[PmTiles.TileBytes]]]]()
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private lazy val gate = Semaphore(cfg().concurrency.value.max(1), true)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def status: Basemap.OnDemand =
    val c = cfg()
    Basemap.OnDemand(
      (if c.enabled.value then Basemap.OnDemand.Enabled.Enabled else Basemap.OnDemand.Enabled.Disabled),
      Basemap.OnDemand.MaxZoom(c.maxZoom.value),
      Basemap.OnDemand.Dir(store.where().value),
      Basemap.OnDemand.Tiles(cache.entries.value),
      com.histmersion.api.ByteCount(cache.bytes.value),
      Basemap.OnDemand.MaxBytes((c.cacheGb.value * 1e9).toLong),
      Option.when(offlineUntil > now().value)(
        Basemap.OnDemand.OfflineUntil(java.time.Instant.ofEpochMilli(offlineUntil).toString)
      )
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def serves(z: PmTiles.Zoom, extractMax: BasemapFetch.Plan.MaxZoom): Boolean =
    cfg().enabled.value && z.value > extractMax.value && z.value <= cfg().maxZoom.value

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def servesAt(z: PmTiles.Zoom): Boolean = cfg().enabled.value && z.value >= 0 && z.value <= cfg().maxZoom.value

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def request[A](f: => Either[Problem, A]): Either[Problem, A] =
    if !gate.tryAcquire(60, TimeUnit.SECONDS) then Left(Problem.Conflict.Busy(Problem.Conflict.Activity.TileRequests))
    else
      try
        val wait = synchronized {
          val t: Long = now().value
          val start = math.max(t, nextStart)
          nextStart = start + (1000.0 / cfg().requestsPerSecond.value.max(0.1)).toLong
          start - t
        }
        if wait > 0 then sleep(BasemapFetch.Pace.GapMs(wait))
        f
      finally gate.release()

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def remoteJson(r: Remote) = Json.obj(
    "url" -> Json.fromString(r.url.value),
    "size" -> Json.fromLong(r.file.size.value),
    "etag" -> r.file.etag.fold(Json.Null)(e => Json.fromString(e.value))
  )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def described(): Either[Problem, Remote] =
    val u = planetUrl()
    remote
      .filter(_.url == u)
      .map(Right(_))
      .getOrElse(synchronized {
        remote.filter(_.url == u).map(Right(_)).getOrElse {
          val fromDisk = scala.util
            .Try {
              val j =
                RawJson.parse(remoteFiles.get(OnDemandTiles.RemoteJson).get.text().value).toOption.get.cursor
              val head = remoteFiles.get(OnDemandTiles.Head).get.bytes().value
              (
                j.get[String]("url").toOption.get,
                j.get[Long]("size").toOption.get,
                j.get[Option[String]]("etag").toOption.flatten,
                head
              )
            }
            .toOption
            .filter(_._1 == u.value)
          val head: Either[Problem, (Array[Byte], RemoteFile)] = fromDisk match
            case Some((_, size, etag, h)) => Right((h, RemoteFile(RemoteFile.Size(size), etag.map(RemoteFile.Etag(_)))))
            case None                     =>
              val _ = remoteFiles.deleteTree(Store.Key.Root)
              leaves.clear()
              request(http().bytes(u, ByteOffset.applyUnsafe(0L), ByteCount.applyUnsafe(PmTiles.RootBytes.toLong)))
                .map { (b, f) =>
                  done(remoteFiles.write(OnDemandTiles.Head, ByteSource.Content(b.value)))
                  (b.value, f)
                }
          for
            hf <- head
            (b, f) = hf
            h <- PmTiles.parseHeader(PmTiles.HeaderBytes(b))
            _ <- Either.cond(
              h.rootOffset.value + h.rootLength.value <= b.length,
              (),
              Problem.Io.Corrupt(
                Problem.Io.Format.PmTiles,
                Problem.Where("the root directory"),
                Problem.Io.Damage.Structure(Problem.Io.Flaw.RootOutside)
              )
            )
            root <- PmTiles
              .decompress(
                PmTiles.CompressedBytes(
                  b.slice(h.rootOffset.value.toInt, (h.rootOffset.value + h.rootLength.value).toInt)
                ),
                h.internalCompression
              )
              .flatMap(PmTiles.decodeDirectory)
          yield
            val r = Remote(u, h, root, f)
            if fromDisk.isEmpty then
              done(
                remoteFiles.write(
                  OnDemandTiles.RemoteJson,
                  ByteSource.Content(remoteJson(r).noSpaces.getBytes(UTF_8))
                )
              )
            remote = Some(r)
            r
        }
      })

  private def forget(): Unit = synchronized {
    remote = None
    leaves.clear()
    val _ = remoteFiles.deleteTree(Store.Key.Root)
  }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def leaf(r: Remote, e: PmTiles.Entry): Either[Problem, Vector[PmTiles.Entry]] =
    Option(leaves.get(e.offset.value)).map(Right(_)).getOrElse {
      val f = Store.Key.applyUnsafe(s"leaf-${e.offset.value}-${e.length.value}.bin")
      val raw: Either[Problem, Array[Byte]] =
        remoteFiles.get(f).filter(_.size.value == e.length.value) match
          case Some(kept) => Right(kept.bytes().value)
          case None       =>
            PmTiles.range(r.header.leafOffset, e).flatMap { (at, n) =>
              request(http().bytes(r.url, at, n)).flatMap { (b, got) =>
                if got.etag != r.file.etag || got.size != r.file.size then Left(OnDemandTiles.Changed)
                else
                  done(remoteFiles.write(f, ByteSource.Content(b.value)))
                  Right(b.value)
              }
            }
      raw
        .flatMap(b => PmTiles.decompress(PmTiles.CompressedBytes(b), r.header.internalCompression))
        .flatMap(PmTiles.decodeDirectory)
        .map { d =>
          if leaves.size > 512 then leaves.clear()
          leaves.put(e.offset.value, d)
          d
        }
    }

  private def entry(
      r: Remote,
      z: PmTiles.Zoom,
      x: PmTiles.TileColumn,
      y: PmTiles.TileRow
  ): Either[Problem, Option[PmTiles.Entry]] =
    val id = PmTiles.tileId(z, x, y)
    def walk(d: Vector[PmTiles.Entry], depth: Int): Either[Problem, Option[PmTiles.Entry]] =
      PmTiles.find(d, id) match
        case None                  => Right(None)
        case Some(e) if !e.isLeaf  => Right(Some(e))
        case Some(_) if depth >= 3 =>
          Left(
            Problem.Io.Corrupt(
              Problem.Io.Format.PmTiles,
              Problem.Where("the leaf directories"),
              Problem.Io.Damage.Structure(Problem.Io.Flaw.TooDeep)
            )
          )
        case Some(e) => leaf(r, e).flatMap(walk(_, depth + 1))
    if z < r.header.minZoom || z > r.header.maxZoom then Right(None) else walk(r.root, 0)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def read(
      z: PmTiles.Zoom,
      x: PmTiles.TileColumn,
      y: PmTiles.TileRow
  ): Either[Problem, Option[PmTiles.TileBytes]] =
    val raw: Either[Problem, Option[PmTiles.TileBytes]] = source match
      case OnDemandTiles.Source.Planet(_)   => readPlanet(z, x, y)
      case OnDemandTiles.Source.Template(u) =>
        request(
          http().file(
            RangeHttp.Url(
              u().value
                .replace("{z}", z.value.toString)
                .replace("{x}", x.value.toString)
                .replace("{y}", y.value.toString)
            )
          )
        ).map(_.map(b => b.asTile))
    raw.flatMap(_.fold[Either[Problem, Option[PmTiles.TileBytes]]](Right(None))(transform))

  private def readPlanet(
      z: PmTiles.Zoom,
      x: PmTiles.TileColumn,
      y: PmTiles.TileRow
  ): Either[Problem, Option[PmTiles.TileBytes]] =
    def once(): Either[Problem, Option[PmTiles.TileBytes]] =
      for
        r <- described()
        e <- entry(r, z, x, y)
        b <- e.fold[Either[Problem, Option[PmTiles.TileBytes]]](Right(None)) { e =>
          PmTiles.range(r.header.dataOffset, e).flatMap { (at, n) =>
            request(http().bytes(r.url, at, n)).flatMap { (b, got) =>
              if got.etag != r.file.etag || got.size != r.file.size then Left(OnDemandTiles.Changed)
              else Right(Some(b.asTile))
            }
          }
        }
      yield b
    once() match
      case Left(OnDemandTiles.Changed) => forget(); once()
      case other                       => other

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def tile(
      z: PmTiles.Zoom,
      x: PmTiles.TileColumn,
      y: PmTiles.TileRow
  ): Either[Problem, Option[PmTiles.TileBytes]] =
    val c = cfg()
    val zoom: Int = z.value
    if !c.enabled.value || zoom > c.maxZoom.value || x.value < 0 || y.value < 0 || x.value >= (1L << zoom) || y.value >= (1L << zoom)
    then Right(None)
    else
      val key = DiskLru.Key(s"${z.value}/${x.value}/${y.value}")
      cache.get(key) match
        case Some(hit)                          => Right(hit.map(b => PmTiles.TileBytes(b.value)))
        case None if offlineUntil > now().value =>
          Left(Problem.Upstream.Offline(Problem.Upstream.Name("the provider"), Some(Problem.EpochMs(offlineUntil))))
        case None =>
          val mine = CompletableFuture[Either[Problem, Option[PmTiles.TileBytes]]]()
          Option(inflight.putIfAbsent(key.value, mine)) match
            case Some(other) =>
              scala.util
                .Try(other.get(120, TimeUnit.SECONDS))
                .toEither
                .left
                .map(e => ProblemLog.unexpected(e, Problem.Where(s"waiting for tile ${key.value}")))
                .flatten
            case None =>
              try
                val r = read(z, x, y)
                r match
                  case Right(b) => cache.put(key, b.map(t => DiskLru.Bytes(t.value)))
                  case Left(e)  =>
                    offlineUntil = now().value + c.retryAfterSeconds.value * 1000L
                    scribe.warn(
                      s"basemap: on-demand tile ${key.value} (${store.where().value}) not read: ${e.sentence}"
                    )
                mine.complete(r)
                r
              catch
                case e: (Throwable @nowarn("id=E235")) =>
                  mine.complete(
                    Left(ProblemLog.unexpected(e, Problem.Where(s"reading tile ${key.value}")))
                  )
                  throw e
              finally { val _ = inflight.remove(key.value, mine) }

object OnDemandTiles:
  type Instant = Instant.T
  object Instant extends Newtype[Long, Pure]
  type UrlTemplate = UrlTemplate.T
  object UrlTemplate extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val Tiles = Store.Key.applyUnsafe("tiles")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val Remote = Store.Key.applyUnsafe("remote")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val RemoteJson = Store.Key.applyUnsafe("remote.json")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val Head = Store.Key.applyUnsafe("head.bin")

  val Changed: Problem = Problem.Upstream.Changed(Problem.Upstream.Name("the provider"))

  enum Source:
    case Planet(url: () => RangeHttp.Url)
    case Template(url: () => UrlTemplate)

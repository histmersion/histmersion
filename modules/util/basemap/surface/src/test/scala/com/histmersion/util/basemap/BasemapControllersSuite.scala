package com.histmersion
package util.basemap

import api.basemap.{Basemap as WireBasemap, BasemapOperations}
import api.jobs.JobInfo
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import domain.kernel.problem.{Fault, Problems}
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.basemap.handlers.BasemapHandlers
import util.database.DatabaseProblem
import util.database.SharedState
import util.http.Url
import util.identity.Ids
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.runtime.Scope
import util.storage.Key

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import scala.caps.SharedCapability

final class BasemapControllersSuite extends FunSuite:
  private def present[A](answer: Option[A]): A = answer match
    case Some(found) => found
    case None        => fail("expected a value")

  private def obtained[E, A](answer: Either[E, A]): A = answer match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private def query(layer: WireBasemap.LayerWire, dryRun: WireBasemap.DryRun): WireBasemap.FetchQuery =
    WireBasemap.FetchQuery(
      layer = layer,
      maxZoom = None,
      terrainMaxZoom = None,
      bbox = None,
      dryRun = dryRun,
      keepAll = WireBasemap.KeepAll.Trim,
      focus = None
    )

  private val clock: Clock = Clock.fixed(Instant.parse("2026-12-05T10:15:30Z"), ZoneOffset.UTC)

  private val everyone = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] =
      Set(Grant.InstanceRead.name, Grant.SettingsWrite.name)

  private val authorizer = Authorizer(everyone)

  private val archive: Vector[Byte] =
    val tile00 = Vector[Byte](1, 2, 3, 4)
    val tile10 = Vector[Byte](5, 6, 7)
    val data = tile00 ++ tile10
    val entries = Vector(
      PmTiles.Entry(
        tileId = PmTiles.tileId(PmTiles.Zoom.lifted(0), PmTiles.TileColumn.lifted(0L), PmTiles.TileRow.lifted(0L)),
        offset = PmTiles.ByteOffset.lifted(0L),
        length = PmTiles.Entry.Length.lifted(tile00.length),
        runLength = PmTiles.Entry.RunLength.lifted(1)
      ),
      PmTiles.Entry(
        tileId = PmTiles.tileId(PmTiles.Zoom.lifted(1), PmTiles.TileColumn.lifted(1L), PmTiles.TileRow.lifted(0L)),
        offset = PmTiles.ByteOffset.lifted(tile00.length.toLong),
        length = PmTiles.Entry.Length.lifted(tile10.length),
        runLength = PmTiles.Entry.RunLength.lifted(1)
      )
    )
    val root = PmTiles.gzip(PmTiles.encodeDirectory(entries))
    val header = PmTiles.Header(
      rootOffset = PmTiles.ByteOffset.lifted(127L),
      rootLength = PmTiles.ByteCount.lifted(root.length.toLong),
      metadataOffset = PmTiles.ByteOffset.lifted(0L),
      metadataLength = PmTiles.ByteCount.lifted(0L),
      leafOffset = PmTiles.ByteOffset.lifted(0L),
      leafLength = PmTiles.ByteCount.lifted(0L),
      dataOffset = PmTiles.ByteOffset.lifted((127L + root.length).toLong),
      dataLength = PmTiles.ByteCount.lifted(data.length.toLong),
      addressedTiles = PmTiles.Header.AddressedTiles.lifted(2L),
      tileEntries = PmTiles.Header.TileEntries.lifted(2L),
      tileContents = PmTiles.Header.TileContents.lifted(2L),
      clustered = PmTiles.Header.Clustered.Unclustered,
      internalCompression = PmTiles.Compression.Gzip,
      tileCompression = PmTiles.Compression.Gzip,
      tileType = PmTiles.TileType.Mvt,
      minZoom = PmTiles.Zoom.lifted(0),
      maxZoom = PmTiles.Zoom.lifted(1),
      minLon = PmTiles.Header.E7.lifted(-180.0),
      minLat = PmTiles.Header.E7.lifted(-85.0),
      maxLon = PmTiles.Header.E7.lifted(180.0),
      maxLat = PmTiles.Header.E7.lifted(85.0),
      centerZoom = PmTiles.Zoom.lifted(0),
      centerLon = PmTiles.Header.E7.lifted(0.0),
      centerLat = PmTiles.Header.E7.lifted(0.0)
    )
    PmTiles.encodeHeader(header) ++ root ++ data

  private def site: BasemapService.Site = BasemapService.Site(
    dir = Basemap.Status.Dir.lifted("Basemap"),
    bbox = Basemap.Status.Bbox.lifted("world"),
    fetchCommand = Basemap.Status.FetchCommand.lifted("histmersion basemap fetch"),
    mapMaxZoom = Basemap.Status.MapMaxZoom.lifted(16),
    tileCacheSeconds = BasemapService.TileCacheSeconds.lifted(86400),
    language = Basemap.Language("en"),
    sources = Basemap.Layer.values.toVector.map(layer =>
      BasemapService.LayerSource(
        layer = layer,
        url = Url("https://pmtiles.test/vector.pmtiles"),
        attribution = Basemap.Text.lifted("test attribution")
      )
    )
  )

  final class FakeStore(freeBytes: Option[BasemapStore.Bytes] = None) extends BasemapStore:
    private val files: AtomicReference[Map[Basemap.Layer, Vector[Byte]]] = AtomicReference(Map.empty)
    def where: BasemapStore.Where = BasemapStore.Where.lifted("Basemap")
    def usable: Either[Problems, Option[BasemapStore.Bytes]] = Right(freeBytes)
    def keyOf(layer: Basemap.Layer): Key = Key.lift.parsed(layer.file).getOrElse(Key.Root)
    def list: Either[Problems, Vector[Key]] = Right(files.get().keys.toVector.map(keyOf))
    def read(layer: Basemap.Layer): Either[Problems, Option[Vector[Byte]]] = Right(files.get().get(layer))
    def range(key: Key, offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[Problems, Vector[Byte]] =
      files.get().collectFirst { case (layer, bytes) if keyOf(layer) == key => bytes } match
        case Some(bytes) => PmTiles.slice(bytes, offset, count).left.map(NonEmptyVector.one(_))
        case None        =>
          Left(
            NonEmptyVector.one(
              Basemap.Problem.UnreadablePath(Basemap.Text.lift.carried(key), Basemap.Text("missing file"))
            )
          )
    def write(layer: Basemap.Layer, bytes: Vector[Byte]): Either[Problems, Unit] =
      val _ = files.updateAndGet(current => current.updated(layer, bytes))
      Right(())
    def delete(layer: Basemap.Layer): Either[Problems, BasemapStore.Bytes] =
      val size = files.get().get(layer).fold(0L)(_.length.toLong)
      val _ = files.updateAndGet(current => current.removed(layer))
      Right(BasemapStore.Bytes.lifted(size))
    def statKey(key: Key): Either[Problems, Option[BasemapStore.Stat]] =
      Right(
        Basemap.Layer.values
          .find(layer => keyOf(layer) == key)
          .flatMap(layer =>
            files
              .get()
              .get(layer)
              .map(bytes =>
                BasemapStore.Stat(BasemapStore.Bytes.lifted(bytes.length.toLong), BasemapStore.Modified(0L))
              )
          )
      )
    def touch(key: Key, at: BasemapStore.Touched): Either[Problems, Unit] =
      val _ = (key, at)
      Right(())
    def deleteTree(key: Key): Either[Problems, BasemapStore.Bytes] =
      Basemap.Layer.values
        .find(layer => keyOf(layer) == key)
        .fold[Either[Problems, BasemapStore.Bytes]](Right(BasemapStore.Bytes(0L)))(delete)
    def at(key: Key): BasemapStore^ =
      val _ = key
      this
    def children(prefix: Key): Either[Problems, Vector[Key]] =
      val _ = prefix
      Right(Vector.empty)
    def copyTo(layer: Basemap.Layer, writer: BasemapStore.Writer^, block: PmTiles.ByteCount): Either[Problems, Unit] =
      val _ = block
      read(layer).flatMap(_.fold[Either[Problems, Unit]](Right(()))(writer.append))
    def writeStreaming(layer: Basemap.Layer, producer: BasemapStore.Producer^): Either[Problems, Unit] =
      val content = AtomicReference(Vector.empty[Byte])
      val writer = new BasemapStore.Writer:
        def append(bytes: Vector[Byte]): Either[Problems, Unit] =
          val _ = content.updateAndGet(_ ++ bytes)
          Right(())
      producer.produce(writer).flatMap(_ => write(layer, content.get()))
    def open(layer: Basemap.Layer): Either[Problems, Option[PmTiles.File]] =
      read(layer).flatMap {
        case None        => Right(None)
        case Some(bytes) =>
          PmTiles.File.open(bytes).map(Some(_)).left.map(problem => NonEmptyVector.one(problem))
      }

    def writeParts(layer: Basemap.Layer, prefix: Vector[Byte], parts: BasemapStore.Parts^): Either[Problems, Unit] =
      var content = prefix
      var result: Either[Problems, Unit] = Right(())
      var finished = false
      while !finished && result.isRight do
        parts.next() match
          case Left(problems)    => result = Left(problems)
          case Right(None)       => finished = true
          case Right(Some(next)) => content = content ++ next
      result.flatMap(_ => write(layer, content))

    def metadata(layer: Basemap.Layer): Either[Problems, Option[BasemapStore.Metadata]] =
      read(layer).map(_.map { bytes =>
        val opened = PmTiles.File.open(bytes)
        BasemapStore.Metadata(
          BasemapStore.Bytes.lifted(bytes.length.toLong),
          BasemapService.sha256(bytes),
          opened.toOption.map(_.header),
          error = opened.left.toOption.map(problem => Basemap.Text.lifted(problem.toString))
        )
      })

    def tile(
        layer: Basemap.Layer,
        zoom: Basemap.Zoom,
        x: Basemap.Tile.Column,
        y: Basemap.Tile.Row
    ): Either[Problems, Option[Basemap.TileAnswer]] =
      open(layer).flatMap {
        case None       => Right(None)
        case Some(file) =>
          file
            .tile(zoom, x, y)
            .map {
              case None        => Some(Basemap.TileAnswer.Empty(file.header.tileType.mime))
              case Some(bytes) =>
                Some(
                  Basemap.TileAnswer
                    .Found(bytes, file.header.tileType.mime, Basemap.TileAnswer.GzipEncoded.lifted(raw = false))
                )
            }
            .left
            .map(NonEmptyVector.one(_))
      }

  trait During:
    def run(owner: Job.Control^, jobs: JobService): Unit

  abstract class FakeFetch(jobs: JobService, reported: Option[Basemap.OnDemand] = None) extends Basemap.Fetch:
    def owner: Job.Control^
    def demandStatus(
        source: BasemapService.LayerSource,
        store: BasemapStore^
    ): Either[Problems, Option[Basemap.OnDemand]] =
      val _ = (source, store)
      Right(reported)

    def tile(
        source: BasemapService.LayerSource,
        store: BasemapStore^,
        zoom: Basemap.Zoom,
        x: Basemap.Tile.Column,
        y: Basemap.Tile.Row
    ): Either[Problems, Option[Basemap.TileAnswer]] =
      val _ = (source, store, zoom, x, y)
      Right(None)
    private val calls: AtomicReference[Vector[String]] = AtomicReference(Vector.empty)
    private val cancelRef: AtomicReference[Option[Id[Job]]] = AtomicReference(None)
    private val callbacks = AtomicReference(Map.empty[Basemap.Layer, During])
    def duringNext(layer: Basemap.Layer, callback: During): Unit =
      val _ = callbacks.updateAndGet(_.updated(layer, callback))
    def cancelWith(job: Id[Job]): Unit = { val _ = cancelRef.set(Some(job)) }
    def calledLayers: Vector[String] = calls.get()
    def transfer(
        source: BasemapService.LayerSource,
        store: BasemapStore^,
        dryRun: Basemap.DryRun,
        cancellation: Basemap.Cancellation^
    ): Either[Problems, Basemap.LayerFetch] =
      val _ = calls.updateAndGet(current => current :+ Basemap.Layer.Wire.rawOf(source.layer.wire))
      callbacks.getAndUpdate(_.removed(source.layer)).get(source.layer).foreach(callback => callback.run(owner, jobs))
      cancelRef.get().foreach { job =>
        val _ = jobs.transition(job = job, expected = Stage.Running, to = Stage.Cancelled)
      }
      if cancellation.state == Basemap.Cancellation.State.Cancelled then
        Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
      else if source.layer == Basemap.Layer.Vector then
        val result = Basemap.LayerFetch(
          source.layer,
          Basemap.LayerFetch.Bytes.lifted(archive.length.toLong),
          Some(BasemapService.sha256(archive)),
          Basemap.LayerFetch.Written.lifted(dryRun == Basemap.DryRun.Apply)
        )
        dryRun match
          case Basemap.DryRun.DryRun => Right(result)
          case Basemap.DryRun.Apply  => store.write(source.layer, archive).map(_ => result)
      else Left(NonEmptyVector.one(Basemap.Problem.MissingSource(source.layer.wire)))

  private enum Ending derives CanEqual:
    case Done, Failed, Paused, Cancelled

  private enum Failure derives CanEqual:
    case Disconnected, DisconnectedAfterWrite, DisconnectedAfterWriteAndReads, Moved, DisconnectedOnStart,
      CancelledOnStart

  final private class FailingJobs(
      delegate: JobService,
      ending: Option[Ending],
      failures: Int,
      failure: Failure,
      attempted: Option[CountDownLatch]
  ) extends JobService:
    val attempts = AtomicInteger(0)
    private val unreadable = AtomicInteger(0)
    export delegate.{completed, counts, create, detail, finished, interrupted, kinds, output, page, pending, progress}

    private def disconnected: Problems =
      NonEmptyVector.one(
        DatabaseProblem.Disconnected(Fault(Fault.Failure("temporary ending failure"), None, Fault.Trace.none))
      )

    def find(job: Id[Job]): Either[Problems, Job] =
      if unreadable.getAndUpdate(left => (left - 1).max(0)) > 0 then Left(disconnected)
      else delegate.find(job)

    def transition(job: Id[Job], expected: Stage, to: Stage): Either[Problems, Job] =
      val claiming = Stage.same(one = expected, other = Stage.Queued) && Stage.same(one = to, other = Stage.Running)
      if claiming && failure == Failure.DisconnectedOnStart then Left(disconnected)
      else if claiming && failure == Failure.CancelledOnStart then
        delegate
          .stop(job, expected = Stage.Queued, Job.Stop.Cancel)
          .flatMap(_ => delegate.transition(job, expected = expected, to = to))
      else delegate.transition(job, expected = expected, to = to)

    private def write(chosen: Ending, job: Id[Job])(body: => Either[Problems, Job]): Either[Problems, Job] =
      if ending.contains(chosen) && attempts.incrementAndGet() <= failures then
        attempted.foreach(_.countDown())
        failure match
          case Failure.Disconnected                   => Left(disconnected)
          case Failure.DisconnectedAfterWrite         => body.flatMap(_ => Left(disconnected))
          case Failure.DisconnectedAfterWriteAndReads =>
            body.flatMap { _ =>
              unreadable.set(4)
              Left(disconnected)
            }
          case Failure.Moved => Left(NonEmptyVector.one(Job.Problem.Moved(job)))
          case Failure.DisconnectedOnStart | Failure.CancelledOnStart => body
      else body

    def stop(job: Id[Job], expected: Stage, stop: Job.Stop): Either[Problems, Job] =
      val chosen = if stop == Job.Stop.Pause then Ending.Paused else Ending.Cancelled
      write(chosen, job)(delegate.stop(job, expected, stop))

    def done(job: Id[Job], summary: Job.Progress): Either[Problems, Job] =
      write(Ending.Done, job)(delegate.done(job, summary))

    def failed(job: Id[Job], summary: Job.Progress, problems: NonEmptyVector[Job.Entry]): Either[Problems, Job] =
      write(Ending.Failed, job)(delegate.failed(job, summary, problems))

  final private class Rig(
      sourceSite: BasemapService.Site = site,
      reported: Option[Basemap.OnDemand] = None,
      freeBytes: Option[BasemapStore.Bytes] = None,
      ending: Option[Ending] = None,
      endingFailures: Int = 1,
      endingFailure: Failure = Failure.Disconnected,
      endingAttempted: Option[CountDownLatch] = None
  ) extends SharedCapability:
    val store: FakeStore = new FakeStore(freeBytes)
    val jobs0: JobService = JobService.InMemory(
      SharedState(Map.empty[Id[Job], Job]),
      clock,
      Ids(clock, SecureRandom())
    )
    val jobs: FailingJobs = new FailingJobs(jobs0, ending, endingFailures, endingFailure, endingAttempted)
    lazy val fetch: FakeFetch = new FakeFetch(jobs, reported):
      def owner: Job.Control^ = runner
    val sampler: TerrainSampler = new TerrainSampler:
      def maximumDepth = TerrainSampler.Depth(0)
      def descendant(
          parent: Basemap.TileAnswer.Found,
          depth: TerrainSampler.Depth,
          column: Basemap.Tile.Column,
          row: Basemap.Tile.Row
      ) = fail("the vector fixture cannot sample terrain")
    lazy val basemap: BasemapService = BasemapService(store, fetch, sourceSite, sampler)
    lazy val runner: BasemapJobs = new BasemapJobs(basemap, jobs)
    lazy val controllers: BasemapControllers = new BasemapControllers(basemap, jobs, runner, sourceSite)
    lazy val handlers: BasemapHandlers = new BasemapHandlers(controllers, authorizer)
    lazy val kinds: Job.Kinds[?] = new Job.Kinds(Vector(runner), Vector.empty)

  private def bytesOf(buffer: ByteBuffer): Vector[Byte] =
    val size = buffer.remaining()
    Vector.tabulate(size)(_ => buffer.get())

  private def layerWire(layer: Basemap.Layer): WireBasemap.LayerWire =
    WireBasemap.LayerWire.lift.carried(layer.wire)

  test("status over the handler answers unavailable with every layer absent"):
    val rig = new Rig
    val answer = rig.handlers.answer(BasemapOperations.Status, (), Principal.Local)
    assert(answer.isRight, answer)
    val status = obtained(answer)
    assertEquals(status.available, WireBasemap.Status.Available.Unavailable)
    assertEquals(status.layers.size, 4)
    assert(status.layers.forall(_.present == WireBasemap.LayerInfo.Present.Absent))
    assertEquals(status.dir.shown, "Basemap")
    assertEquals(status.mapMaxZoom.shown, "16")

  test("fetch refuses an unknown layer and enqueues a basemap-fetch job that the runner drains"):
    val rig = new Rig
    val unknown = rig.handlers.answer(
      BasemapOperations.Fetch,
      query(WireBasemap.LayerWire.lift.carried(Basemap.Layer.Wire.lifted("nope")), WireBasemap.DryRun.Apply),
      Principal.Local
    )
    assert(
      unknown.left.toOption.exists(_.head match
        case _: Basemap.Problem.UnknownLayer => true
        case _                               => false),
      unknown
    )
    val fetched = rig.handlers.answer(
      BasemapOperations.Fetch,
      query(layerWire(Basemap.Layer.Vector), WireBasemap.DryRun.Apply),
      Principal.Local
    )
    assert(fetched.isRight, fetched)
    val job = obtained(fetched)
    assertEquals(job.kind.shown, "basemap-fetch")
    assertEquals(
      job.detail.flatMap(_.about).map(_.shown),
      Some("terrain base map — vector, bbox world, zoom ≤ 0 (vector)")
    )
    assertEquals(job.status.shown, "queued")
    assertEquals(job.detail.flatMap(_.basemap).isDefined, true)
    assertEquals(rig.store.read(Basemap.Layer.Vector), Right(None))
    val _ = obtained(rig.runner.drain())
    val after = obtained(rig.jobs.find(Id.of[Job](UUID.fromString(job.id.shown))))
    assertEquals(after.stage, Stage.Done)
    assertEquals(rig.fetch.calledLayers, Vector("vector"))
    assertEquals(rig.store.read(Basemap.Layer.Vector), Right(Some(archive)))
    val status = obtained(rig.handlers.answer(BasemapOperations.Status, (), Principal.Local))
    assertEquals(status.available, WireBasemap.Status.Available.Available)
    val vector = present(status.layers.find(_.layer.shown == "vector"))
    assertEquals(vector.present, WireBasemap.LayerInfo.Present.Present)
    assertEquals(vector.bytes.shown, archive.length.toString)
    assertEquals(vector.version.isDefined, true)

  test("status preserves every demand field through its handler and JSON round trip"):
    val demand = Basemap.OnDemand(
      enabled = BasemapService.Demand.Enabled.Disabled,
      maxZoom = PmTiles.Zoom(12),
      dir = Basemap.Status.Dir("Basemap/vector-cache"),
      tiles = Basemap.LayerInfo.Tiles(2L),
      bytes = BasemapStore.Bytes(3L),
      maxBytes = BasemapService.Demand.Bytes(5000000000L),
      offlineUntil = Some(Basemap.OnDemand.OfflineUntil("2026-12-05T10:16:00Z"))
    )
    val policy = BasemapService.Demand(
      BasemapService.Demand.Enabled.Disabled,
      PmTiles.Zoom(12),
      BasemapService.Demand.Bytes(5000000000L),
      BasemapService.Demand.Seconds(30L),
      BasemapService.Demand.Rate(8.0),
      BasemapService.Demand.Concurrency(2)
    )
    val setup = site
      .modify(_.sources)
      .using(
        _.map(source =>
          if source.layer == Basemap.Layer.Vector then source.modify(_.demand).setTo(Some(policy)) else source
        )
      )
    val configured = setup
      .modify(_.focusRegions)
      .setTo(
        Vector(
          obtained(Basemap.Focus.region(Basemap.Text("aegean 20,34,30,42")))
        )
      )
    val rig = new Rig(configured, Some(demand), Some(BasemapStore.Bytes(5000000000L)))
    assertEquals(rig.store.write(Basemap.Layer.Vector, archive), Right(()))
    val status = obtained(rig.handlers.answer(BasemapOperations.Status, (), Principal.Local))
    val vector = present(status.layers.find(_.layer.shown == "vector"))
    val description = present(vector.onDemand)
    assertEquals(description.enabled, WireBasemap.OnDemand.Enabled.Disabled)
    assertEquals(description.maxZoom, WireBasemap.Zoom(12))
    assertEquals(description.dir.shown, "Basemap/vector-cache")
    assertEquals(description.tiles.shown, "2")
    assertEquals(description.bytes.shown, "3")
    assertEquals(description.maxBytes.shown, "5000000000")
    assertEquals(description.offlineUntil.map(_.shown), Some("2026-12-05T10:16:00Z"))
    assertEquals(status.freeBytes.shown, "5000000000")
    assertEquals(
      status.regions,
      Vector(
        WireBasemap.Region(
          WireBasemap.FocusName("aegean"),
          WireBasemap.Status.Bbox("20.0,34.0,30.0,42.0")
        )
      )
    )
    assertEquals(status.styles.map(_.id.shown), Vector("readable", "physical"))
    assert(status.hints.nonEmpty)
    val codec = summon[KindlingsJsonValueCodec[WireBasemap.Status]]
    val json = writeToString(status)(using codec)
    assert(json.contains("\"enabled\":false"))
    assertEquals(readFromString[WireBasemap.Status](json)(using codec), status)

  test("a second fetch while one is queued or running is refused as busy"):
    val rig = new Rig
    val fetched = rig.handlers.answer(
      BasemapOperations.Fetch,
      query(layerWire(Basemap.Layer.Vector), WireBasemap.DryRun.Apply),
      Principal.Local
    )
    assert(fetched.isRight, fetched)
    val busy = rig.handlers.answer(
      BasemapOperations.Fetch,
      query(layerWire(Basemap.Layer.Vector), WireBasemap.DryRun.Apply),
      Principal.Local
    )
    assert(
      busy.left.toOption.exists(_.head match
        case _: Basemap.Problem.Busy => true
        case _                       => false),
      busy
    )
    val _ = obtained(rig.runner.drain())
    val again = rig.handlers.answer(
      BasemapOperations.Fetch,
      query(layerWire(Basemap.Layer.Vector), WireBasemap.DryRun.Apply),
      Principal.Local
    )
    assert(again.isRight, again)

  test("a cancelled job stops the runner between layers"):
    val rig = new Rig
    val fetched = rig.handlers.answer(
      BasemapOperations.Fetch,
      query(WireBasemap.LayerWire.lift.carried(Basemap.Layer.Wires.lifted("all")), WireBasemap.DryRun.Apply),
      Principal.Local
    )
    val jobId = Id.of[Job](UUID.fromString(obtained(fetched).id.shown))
    rig.fetch.cancelWith(jobId)
    val _ = obtained(rig.runner.drain())
    val after = obtained(rig.jobs.find(jobId))
    assertEquals(after.stage, Stage.Cancelled)
    assertEquals(rig.fetch.calledLayers, Vector("vector"))

  private def submitted(rig: Rig^, layer: WireBasemap.LayerWire): JobInfo =
    obtained(rig.handlers.answer(BasemapOperations.Fetch, query(layer, WireBasemap.DryRun.Apply), Principal.Local))

  private def recorded(rig: Rig^, job: JobInfo): Job =
    obtained(rig.jobs.findWritten(Job.Written.lift.carried(job.id)))

  private def controlled(rig: Rig^, job: JobInfo, action: Job.Control.Action): Either[Problems, Job] =
    rig.jobs.findWritten(Job.Written.lift.carried(job.id)).flatMap(rig.kinds.control(_, action))

  private def requested(
      owner: Job.Control^,
      jobs: JobService,
      job: JobInfo,
      action: Job.Control.Action
  ): Either[Problems, Job] =
    jobs.findWritten(Job.Written.lift.carried(job.id)).flatMap(owner.control(_, action))

  private def refusal[A](answer: Either[Problems, A]): Option[Job.Control.Refusal] =
    answer.left.toOption.flatMap(_.toVector.collectFirst { case Job.Control.Problem.Refused(_, _, reason) => reason })

  private def endingRetried(ending: Ending, failures: Int): Unit =
    val rig = new Rig(ending = Some(ending), endingFailures = failures)
    val layer = if ending == Ending.Failed then Basemap.Layer.Terrain else Basemap.Layer.Vector
    val job = submitted(rig, layerWire(layer))
    if ending == Ending.Paused || ending == Ending.Cancelled then
      val action = if ending == Ending.Paused then Job.Control.Action.Pause else Job.Control.Action.Cancel
      rig.fetch.duringNext(
        layer,
        new During:
          def run(owner: Job.Control^, jobs: JobService): Unit =
            val _ = obtained(requested(owner, jobs, job, action))
      )
    val _ = obtained(rig.runner.drain())
    val expected = ending match
      case Ending.Done      => Stage.Done
      case Ending.Failed    => Stage.Failed
      case Ending.Paused    => Stage.Paused
      case Ending.Cancelled => Stage.Cancelled
    assertEquals(recorded(rig, job).stage, expected)
    assertEquals(rig.jobs.attempts.get(), failures + 1)
    assertEquals(rig.runner.inFlight, None)
    if ending == Ending.Paused then
      val _ = obtained(controlled(rig, job, Job.Control.Action.Resume))
      val _ = obtained(rig.runner.drain())
      assertEquals(recorded(rig, job).stage, Stage.Done)
      assertEquals(rig.store.read(Basemap.Layer.Vector), Right(Some(archive)))

  test("successful work retries a transient completion write"):
    endingRetried(Ending.Done, failures = 1)

  test("failed work retries a transient failure write"):
    endingRetried(Ending.Failed, failures = 1)

  test("a pause can use the fifth ending attempt and retains its continuation"):
    endingRetried(Ending.Paused, failures = 4)

  test("cancellation retries a transient ending write"):
    endingRetried(Ending.Cancelled, failures = 1)

  test("persistent ending failure is bounded to the original five attempts"):
    val rig = new Rig(ending = Some(Ending.Done), endingFailures = 9)
    val job = submitted(rig, layerWire(Basemap.Layer.Vector))
    val outcome = rig.runner.drain()
    assert(outcome.left.toOption.exists(_.head match
      case DatabaseProblem.Disconnected(_) => true
      case _                               => false))
    assertEquals(rig.jobs.attempts.get(), 5)
    assertEquals(recorded(rig, job).stage, Stage.Running)
    assertEquals(rig.runner.inFlight, None)
    val _ = obtained(rig.runner.drain())

  test("a database failure while claiming work is reported without starting acquisition"):
    val rig = new Rig(endingFailure = Failure.DisconnectedOnStart)
    val job = submitted(rig, layerWire(Basemap.Layer.Vector))
    val outcome = rig.runner.drain()
    assert(outcome.left.toOption.exists(_.head match
      case DatabaseProblem.Disconnected(_) => true
      case _                               => false))
    assertEquals(recorded(rig, job).stage, Stage.Queued)
    assertEquals(rig.fetch.calledLayers, Vector.empty)
    assertEquals(rig.runner.inFlight, None)

  test("cancellation winning the claim race is not reported as a worker failure"):
    val rig = new Rig(endingFailure = Failure.CancelledOnStart)
    val job = submitted(rig, layerWire(Basemap.Layer.Vector))
    val _ = obtained(rig.runner.drain())
    assertEquals(recorded(rig, job).stage, Stage.Cancelled)
    assertEquals(rig.fetch.calledLayers, Vector.empty)
    assertEquals(rig.runner.inFlight, None)

  test("an expected ending race is not retried"):
    val rig = new Rig(ending = Some(Ending.Done), endingFailures = 9, endingFailure = Failure.Moved)
    val job = submitted(rig, layerWire(Basemap.Layer.Vector))
    val outcome = rig.runner.drain()
    assertEquals(outcome.left.toOption.map(_.head), Some(Job.Problem.Moved(recorded(rig, job).id)))
    assertEquals(rig.jobs.attempts.get(), 1)
    assertEquals(recorded(rig, job).stage, Stage.Running)
    assertEquals(rig.runner.inFlight, None)

  private def cancelledDuringBackoff(ending: Ending): Unit =
    val attempted = CountDownLatch(1)
    val rig = new Rig(ending = Some(ending), endingFailures = 4, endingAttempted = Some(attempted))
    val job = submitted(rig, layerWire(Basemap.Layer.Vector))
    if ending == Ending.Paused then
      rig.fetch.duringNext(
        Basemap.Layer.Vector,
        new During:
          def run(owner: Job.Control^, jobs: JobService): Unit =
            val _ = obtained(requested(owner, jobs, job, Job.Control.Action.Pause))
      )
    Scope.supervisedWith(rig) {
      val draining = Scope.fork(obtained(rig.runner.drain()))
      val failed = attempted.await(5L, TimeUnit.SECONDS)
      assert(failed)
      val cancelled = obtained(controlled(rig, job, Job.Control.Action.Cancel))
      assertEquals(cancelled.stage, Stage.Running)
      val _ = draining.join()
    }
    assertEquals(recorded(rig, job).stage, Stage.Cancelled)
    assertEquals(rig.jobs.attempts.get(), 1)
    assertEquals(rig.runner.inFlight, None)

  test("cancellation supersedes a pause while its ending write is backing off"):
    cancelledDuringBackoff(Ending.Paused)

  test("cancellation remains responsive while the completion write is backing off"):
    cancelledDuringBackoff(Ending.Done)

  private def committedPauseRecovered(failure: Failure): Unit =
    val rig = new Rig(ending = Some(Ending.Paused), endingFailure = failure)
    val job = submitted(rig, layerWire(Basemap.Layer.Vector))
    rig.fetch.duringNext(
      Basemap.Layer.Vector,
      new During:
        def run(owner: Job.Control^, jobs: JobService): Unit =
          val _ = obtained(requested(owner, jobs, job, Job.Control.Action.Pause))
    )
    val outcome = rig.runner.drain()
    if failure == Failure.DisconnectedAfterWriteAndReads then
      assert(outcome.left.toOption.exists(_.head match
        case DatabaseProblem.Disconnected(_) => true
        case _                               => false))
    else assertEquals(outcome, Right(()))
    assertEquals(recorded(rig, job).stage, Stage.Paused)
    assertEquals(rig.jobs.attempts.get(), 1)
    val _ = obtained(controlled(rig, job, Job.Control.Action.Resume))
    val _ = obtained(rig.runner.drain())
    assertEquals(recorded(rig, job).stage, Stage.Done)
    assertEquals(rig.store.read(Basemap.Layer.Vector), Right(Some(archive)))

  test("a committed pause with a lost response still retains its continuation"):
    committedPauseRecovered(Failure.DisconnectedAfterWrite)

  test("a committed pause remains resumable after its entire read retry budget fails"):
    committedPauseRecovered(Failure.DisconnectedAfterWriteAndReads)

  test("a queued cancellation removes pending work without starting a fetch"):
    val rig = new Rig
    val job = submitted(rig, layerWire(Basemap.Layer.Vector))
    assertEquals(recorded(rig, job).stage, Stage.Queued)
    assertEquals(
      refusal(controlled(rig, job, Job.Control.Action.Pause)),
      Some(Job.Control.Refusal.NotStarted)
    )
    val cancelled = obtained(controlled(rig, job, Job.Control.Action.Cancel))
    assertEquals(cancelled.stage, Stage.Cancelled)
    assertEquals(cancelled.progress, Some(Job.Progress("cancelled")))
    assertEquals(rig.runner.inFlight, None)
    val _ = obtained(rig.runner.drain())
    assertEquals(rig.fetch.calledLayers, Vector.empty)
    assertEquals(
      refusal(controlled(rig, job, Job.Control.Action.Resume)),
      Some(Job.Control.Refusal.Ended)
    )

  test("pause is acknowledged by the worker before resume is allowed and can be consumed only once"):
    val rig = new Rig
    val job = submitted(rig, layerWire(Basemap.Layer.Vector))
    rig.fetch.duringNext(
      Basemap.Layer.Vector,
      new During:
        def run(owner: Job.Control^, jobs: JobService): Unit =
          assertEquals(
            obtained(requested(owner, jobs, job, Job.Control.Action.Pause)).stage,
            Stage.Running
          )
          assertEquals(
            refusal(requested(owner, jobs, job, Job.Control.Action.Resume)),
            Some(Job.Control.Refusal.NotPaused)
          )
    )
    val _ = obtained(rig.runner.drain())
    assertEquals(recorded(rig, job).stage, Stage.Paused)
    assertEquals(recorded(rig, job).progress, Some(Job.Progress("paused after: fetch vector")))
    assertEquals(rig.store.read(Basemap.Layer.Vector), Right(None))
    val restarted = new Job.Kinds(Vector(new BasemapJobs(rig.basemap, rig.jobs)), Vector.empty)
    assertEquals(
      refusal(restarted.control(recorded(rig, job), Job.Control.Action.Resume)),
      Some(Job.Control.Refusal.PausedBeforeRestart)
    )
    assertEquals(
      obtained(controlled(rig, job, Job.Control.Action.Resume)).stage,
      Stage.Running
    )
    assertEquals(
      refusal(controlled(rig, job, Job.Control.Action.Resume)),
      Some(Job.Control.Refusal.NotPaused)
    )
    val _ = obtained(rig.runner.drain())
    assertEquals(recorded(rig, job).stage, Stage.Done)
    assertEquals(rig.fetch.calledLayers, Vector("vector", "vector"))
    assertEquals(rig.store.read(Basemap.Layer.Vector), Right(Some(archive)))

  test("resumption reruns the original requested plan and retries interrupted work"):
    val rig = new Rig
    val job = submitted(rig, WireBasemap.LayerWire("all"))
    rig.fetch.duringNext(
      Basemap.Layer.Terrain,
      new During:
        def run(owner: Job.Control^, jobs: JobService): Unit =
          val _ = obtained(requested(owner, jobs, job, Job.Control.Action.Pause))
    )
    val _ = obtained(rig.runner.drain())
    assertEquals(recorded(rig, job).stage, Stage.Paused)
    val _ = obtained(controlled(rig, job, Job.Control.Action.Resume))
    val _ = obtained(rig.runner.drain())
    val completed = recorded(rig, job)
    assertEquals(completed.stage, Stage.Failed)
    assert(completed.progress.exists(_.shown.startsWith("vector:")))
    assertEquals(completed.problems.map(_.toVector.size), Some(3))
    assertEquals(rig.fetch.calledLayers, Vector("vector", "terrain", "vector", "terrain", "labels", "bathymetry"))

  test("a busy resume keeps its continuation until the other job releases the worker"):
    val rig = new Rig
    val job = submitted(rig, layerWire(Basemap.Layer.Vector))
    rig.fetch.duringNext(
      Basemap.Layer.Vector,
      new During:
        def run(owner: Job.Control^, jobs: JobService): Unit =
          val _ = obtained(requested(owner, jobs, job, Job.Control.Action.Pause))
    )
    val _ = obtained(rig.runner.drain())
    assertEquals(recorded(rig, job).stage, Stage.Paused)
    val other = submitted(rig, layerWire(Basemap.Layer.Vector))
    assertEquals(refusal(controlled(rig, job, Job.Control.Action.Resume)), Some(Job.Control.Refusal.Busy))
    assertEquals(recorded(rig, job).stage, Stage.Paused)
    val _ = obtained(controlled(rig, other, Job.Control.Action.Cancel))
    assert(controlled(rig, job, Job.Control.Action.Resume).isRight)
    val _ = obtained(rig.runner.drain())
    assertEquals(recorded(rig, job).stage, Stage.Done)

  test("concurrent starts reserve the worker before a job can finish being created"):
    val rig = new Rig
    val entered = CountDownLatch(1)
    val release = CountDownLatch(1)
    Scope.supervisedWith(rig) {
      val first = Scope.fork {
        rig.runner.start {
          entered.countDown()
          val released = release.await(5L, TimeUnit.SECONDS)
          assert(released)
          rig.jobs.create(Basemap.jobKind.kind, Creator.unrecorded, None)
        }
      }
      try
        val workerEntered = entered.await(5L, TimeUnit.SECONDS)
        assert(workerEntered)
        assert(rig.runner.inFlight.isDefined)
        val second = Scope.fork(rig.runner.start(rig.jobs.create(Basemap.jobKind.kind, Creator.unrecorded, None)))
        release.countDown()
        val started = first.join()
        val refused = second.join()
        assert(started.isRight)
        assert(refused.isLeft)
      finally release.countDown()
    }
    assertEquals(rig.jobs.counts.map(_.queued), Right(Job.Count(1)))

  test("a concurrent worker must acknowledge a stop and duplicate drains cannot start a second producer"):
    val rig = new Rig
    val job = submitted(rig, layerWire(Basemap.Layer.Vector))
    val entered = CountDownLatch(1)
    val release = CountDownLatch(1)
    rig.fetch.duringNext(
      Basemap.Layer.Vector,
      new During:
        def run(owner: Job.Control^, jobs: JobService): Unit =
          val _ = (owner, jobs)
          entered.countDown()
          val released = release.await(5L, TimeUnit.SECONDS)
          assert(released)
    )
    Scope.supervisedWith(rig) {
      val worker = Scope.fork(obtained(rig.runner.drain()))
      try
        val workerEntered = entered.await(5L, TimeUnit.SECONDS)
        assert(workerEntered)
        val _ = obtained(controlled(rig, job, Job.Control.Action.Cancel))
        assertEquals(recorded(rig, job).stage, Stage.Running)
        assertEquals(
          refusal(controlled(rig, job, Job.Control.Action.Pause)),
          Some(Job.Control.Refusal.Stopping)
        )
        val _ = obtained(rig.runner.drain())
        assertEquals(rig.fetch.calledLayers, Vector("vector"))
      finally release.countDown()
      worker.join()
    }
    assertEquals(recorded(rig, job).stage, Stage.Cancelled)
    assertEquals(rig.runner.running, None)
    assertEquals(rig.store.read(Basemap.Layer.Vector), Right(None))

  test("only registered stoppable kinds can be controlled"):
    val rig = new Rig
    val other =
      obtained(rig.jobs.create(Job.Kind("ingest"), Creator.unrecorded, None))
    assertEquals(
      refusal(
        rig.kinds.control(other, Job.Control.Action.Cancel)
      ),
      Some(Job.Control.Refusal.NotStoppable)
    )

  test("the tile answers a stored tile with its headers, empty for a missing one, and refuses the unknown"):
    val rig = new Rig
    val fetched = rig.handlers.answer(
      BasemapOperations.Fetch,
      query(layerWire(Basemap.Layer.Vector), WireBasemap.DryRun.Apply),
      Principal.Local
    )
    assert(fetched.isRight, fetched)
    val _ = obtained(rig.runner.drain())
    val found = rig.handlers.answer(
      BasemapOperations.Tile,
      (
        layerWire(Basemap.Layer.Vector),
        WireBasemap.Zoom.lift.carried(PmTiles.Zoom.lifted(0)),
        WireBasemap.Tile.Column.lift.carried(PmTiles.TileColumn.lifted(0L)),
        WireBasemap.Tile.Row.lift.carried(PmTiles.TileRow.lifted(0L)),
        None,
        None,
        None
      ),
      Principal.Local
    )
    assert(found.isRight, found)
    val (buffer, contentType, encoding, cacheControl, code) = obtained(found)
    assertEquals(bytesOf(buffer), Vector[Byte](1, 2, 3, 4))
    assertEquals(contentType.shown, "application/vnd.mapbox-vector-tile")
    assertEquals(encoding, None)
    assertEquals(cacheControl.shown, "public, max-age=86400")
    assertEquals(code.code, 200)
    val second = rig.handlers
      .answer(
        BasemapOperations.Tile,
        (
          layerWire(Basemap.Layer.Vector),
          WireBasemap.Zoom.lift.carried(PmTiles.Zoom.lifted(1)),
          WireBasemap.Tile.Column.lift.carried(PmTiles.TileColumn.lifted(1L)),
          WireBasemap.Tile.Row.lift.carried(PmTiles.TileRow.lifted(0L)),
          None,
          None,
          None
        ),
        Principal.Local
      )
      .fold(problem => fail(problem.toString), identity)
    assertEquals(bytesOf(second._1), Vector[Byte](5, 6, 7))
    val missing = rig.handlers
      .answer(
        BasemapOperations.Tile,
        (
          layerWire(Basemap.Layer.Vector),
          WireBasemap.Zoom.lift.carried(PmTiles.Zoom.lifted(0)),
          WireBasemap.Tile.Column.lift.carried(PmTiles.TileColumn.lifted(1L)),
          WireBasemap.Tile.Row.lift.carried(PmTiles.TileRow.lifted(1L)),
          None,
          None,
          None
        ),
        Principal.Local
      )
      .fold(problem => fail(problem.toString), identity)
    assertEquals(missing._1.remaining(), 0)
    assertEquals(missing._5.code, 204)
    val unknown = rig.handlers.answer(
      BasemapOperations.Tile,
      (
        WireBasemap.LayerWire.lift.carried(Basemap.Layer.Wire.lifted("nope")),
        WireBasemap.Zoom.lift.carried(PmTiles.Zoom.lifted(0)),
        WireBasemap.Tile.Column.lift.carried(PmTiles.TileColumn.lifted(0L)),
        WireBasemap.Tile.Row.lift.carried(PmTiles.TileRow.lifted(0L)),
        None,
        None,
        None
      ),
      Principal.Local
    )
    assert(
      unknown.left.toOption.exists(_.head match
        case _: Basemap.Problem.UnknownLayer => true
        case _                               => false),
      unknown
    )
    val undownloaded = rig.handlers.answer(
      BasemapOperations.Tile,
      (
        layerWire(Basemap.Layer.Terrain),
        WireBasemap.Zoom.lift.carried(PmTiles.Zoom.lifted(0)),
        WireBasemap.Tile.Column.lift.carried(PmTiles.TileColumn.lifted(0L)),
        WireBasemap.Tile.Row.lift.carried(PmTiles.TileRow.lifted(0L)),
        None,
        None,
        None
      ),
      Principal.Local
    )
    assert(
      undownloaded.left.toOption.exists(_.head match
        case _: Basemap.Problem.Undownloaded => true
        case _                               => false),
      undownloaded
    )

  test("remove over the handler deletes the layer's file and answers the wire record"):
    val rig = new Rig
    val fetched = rig.handlers.answer(
      BasemapOperations.Fetch,
      query(layerWire(Basemap.Layer.Vector), WireBasemap.DryRun.Apply),
      Principal.Local
    )
    assert(fetched.isRight, fetched)
    val _ = obtained(rig.runner.drain())
    val removed = rig.handlers.answer(
      BasemapOperations.Remove,
      WireBasemap.RemoveQuery(layerWire(Basemap.Layer.Vector), None, WireBasemap.Cache.Keep),
      Principal.Local
    )
    assert(removed.isRight, removed)
    val found = obtained(removed)
    assertEquals(found.removed.map(_.shown), Vector("Basemap/vector.pmtiles"))
    assertEquals(found.bytes.shown, archive.length.toString)
    assertEquals(rig.store.read(Basemap.Layer.Vector), Right(None))

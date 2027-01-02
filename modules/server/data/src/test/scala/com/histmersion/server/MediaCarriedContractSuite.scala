package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.database.ReadTx
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.LibraryState
import domain.library.sources.{PostgresSourceFacts, PostgresSourceRepository, Samples, Source, SourceService}
import domain.media.{MediaExchange, PostgresMediaExchange}
import domain.media.assets.{
  Asset,
  AssetPlan,
  AssetRepo,
  AssetService,
  Bytes,
  LicenceCheck,
  Mime,
  Name,
  NewFigure,
  PictureService,
  PictureTarget,
  PostgresLicenceCheck,
  ProviderAsset,
  Rights,
  TargetFacts
}
import domain.media.data.{MediaCarried, MediaProtocol}
import domain.media.links.{AssetLink, AssetLinkPlan, AssetLinkRepo, AssetLinkService, LinkAliases, MediaReferences}
import domain.media.stored.exchange.{AssetLine, AssetLinkLine}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  Carried,
  Entry,
  Kind,
  ManifestEncoding,
  PairQuestions,
  PlanMerge,
  PlanQuestions,
  PlanRuns,
  SourceFate,
  SourcePair
}
import util.database.{Instance, SharedMemory, TestDatabase}
import util.identity.Record

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

final class MediaCarriedContractSuite extends FunSuite:
  private enum Twin:
    case Memory, Postgres

  final private case class World(
      sources: SourceService,
      assets: AssetService,
      links: AssetLinkService,
      carried: MediaCarried^,
      checks: LicenceCheck,
      pictures: PictureService
  )
  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private val creator = Creator.Unattributed(Creator.Surface.Rest)
  private val sourceUid = Id.of[Record](UUID(0L, 11L))
  private val largeUid = Id.of[Record](UUID(0L, 21L))
  private val smallUid = Id.of[Record](UUID(0L, 22L))
  private val linkUid = Id.of[Record](UUID(0L, 31L))
  private val large: Vector[Byte] = Vector.tabulate(300)(index => (index % 251).toByte)

  private def loaded[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def raw(value: Bundle.Payload): String = readFromString[String](writeToString(value))

  private def withWorld[A](
      twin: Twin,
      clock: Clock,
      ids: IdSource,
      references: MediaReferences.Exchange
  )(
      use: World^ => A
  ): A =
    val origin = TestLibraryDefaults.origin
    val site = AssetService.Site(clock, ids, origin)
    val sourceSite = Samples.site.modify(_.ids).setTo(ids).modify(_.origin).setTo(origin)
    val target = PictureTarget.Place(PictureTarget.Id("fixture"))
    val locations = Map(target -> TargetFacts.Location(Asset.Period.open, None))
    twin match
      case Twin.Memory =>
        val shared = SharedMemory()
        val state = shared.cell(LibraryState.empty)
        val memory = Source.Media()
        val reader = new MediaCarried.Reader:
          def snapshot[B](work: ReadTx ?=> Either[Problems, B]): Either[Problems, B] =
            shared.readOnly(work(using new ReadTx {}))
        use(
          World(
            SourceService.InMemory(state, sourceSite),
            AssetService.InMemory(state, memory, site),
            AssetLinkService.InMemory(state, memory, LinkAliases.Known[LibraryState](Map.empty, Map.empty), site),
            MediaCarried(
              reader,
              MediaExchange.InMemory(state, memory),
              references,
              Bundle.PageSize(1),
              Bundle.Chunk(113),
              codec
            ),
            LicenceCheck.InMemory(state, memory),
            PictureService.InMemory(state, memory, TargetFacts.Known[LibraryState](locations), site)
          )
        )
      case Twin.Postgres =>
        TestDatabase.scratch("media_carried_contract", collation = TestDatabase.Collation.Linguistic) { settings =>
          TestDatabase.opened(settings, Instance.Holder("media-carried-contract")) { database =>
            val _ = loaded(database.migrate())
            val facts = PostgresSourceFacts(PostgresSourceRepository())
            use(
              World(
                SourceService(
                  database.transactor,
                  PostgresSourceRepository(),
                  sourceSite,
                  Source.Referrer.Registry.none
                ),
                AssetService(database.transactor, AssetRepo(), facts, site),
                AssetLinkService(
                  database.transactor,
                  AssetLinkRepo(),
                  facts,
                  LinkAliases.Known[Unit](Map.empty, Map.empty),
                  site
                ),
                MediaCarried(
                  MediaCarried.Database(database.transactor, database.transactor),
                  MediaExchange(PostgresMediaExchange()),
                  references,
                  Bundle.PageSize(1),
                  Bundle.Chunk(113),
                  codec
                ),
                LicenceCheck(database.transactor, PostgresLicenceCheck()),
                PictureService(database.transactor, AssetRepo(), facts, TargetFacts.Known[Unit](locations), site)
              )
            )
          }
        }

  private def rows(carried: Carried, entry: Entry.Name, scope: Bundle.Scope = Bundle.Scope(None)): Vector[Bundle.Row] =
    val found = Vector.newBuilder[Bundle.Row]
    var after = Option.empty[Bundle.Cursor]
    var ended = false
    var calls = 0
    while !ended && calls < 100 do
      val page = loaded(carried.page(entry, scope, after, Bundle.PageSize(1)))
      found ++= page.rows
      after = page.next
      ended = after.isEmpty
      calls += 1
    assert(ended)
    found.result()

  private def collect(input: Bundle.Input^): Either[Problems, Vector[Byte]] =
    val found = Vector.newBuilder[Byte]
    var ended = false
    while !ended do
      loaded(input.next()) match
        case None        => ended = true
        case Some(bytes) =>
          assert(Bundle.Part.content(bytes).size <= 113)
          found ++= Bundle.Part.vector(bytes)
    Right(found.result())

  private def figureLine(row: Bundle.Row): AssetLine = readFromString[AssetLine](raw(row.payload))

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: carried figures and links page in cursor order with bounded blobs, scopes and folds"):
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val key = AssetServiceContract.key
      val source = AssetServiceContract.source
      val offered = AtomicReference(Vector.empty[UUID])
      val ids = new IdSource:
        def next[E](): Id[E] = offered
          .getAndUpdate(_.drop(1))
          .headOption
          .map(Id.of[E])
          .getOrElse(fail("the media fixture exhausted its identities"))
      val references = new MediaReferences.Exchange:
        def source(key: Asset.Source): Either[Problems, Option[Id[Record]]] =
          Right(Option.when(key == AssetServiceContract.source)(sourceUid))
        def target(target: AssetLink.Target): Either[Problems, Option[Id[Record]]] = Right(None)
      val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
      val clock = new Clock:
        def instant(): Instant = moment.get()
        def getZone(): ZoneId = ZoneOffset.UTC
        override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
      withWorld(twin, clock, ids, references) { world =>
        offered.set(Vector(UUID.fromString(sourceUid.toString)))
        assertEquals(loaded(world.sources.put(key, AssetServiceContract.written, creator)).uid, sourceUid)
        def added(name: Name, uid: Id[Record], bytes: Vector[Byte]): Unit =
          offered.set(Vector(UUID.fromString(uid.toString)))
          val _ = loaded(
            world.assets.addFigures(
              source,
              Vector(NewFigure(name, Mime("image/png"), Bytes.from(bytes), None, None)),
              creator
            )
          )
        added(Name("b.png"), largeUid, large)
        added(Name("a.png"), smallUid, Vector[Byte](7, 42))
        val small = loaded(world.assets.detail(source, Name("a.png")))
        val _ = loaded(world.assets.patch(source, Name("a.png"), AssetServiceContract.patch(small), creator))
        offered.set(Vector(UUID.fromString(linkUid.toString)))
        val _ = loaded(world.links.create(AssetLinkServiceContract.input(AssetLink.Kind.Place), creator))
        assertEquals(world.carried.entries, MediaProtocol.contribution.carried)
        world.carried.entries.foreach { entry =>
          val actual = rows(world.carried, entry.name)
          assertEquals(actual.map(_.cursor), actual.map(_.cursor).sorted(using Bundle.Cursor.codepoint))
          actual.foreach { row =>
            val refs = loaded(world.carried.checked(entry, row.payload, Bundle.File.Lines(1)))
            assertEquals(refs.blobs, row.blobs.map(_.sha256))
            row.blobs.foreach { blob =>
              val bytes: Vector[Byte] =
                loaded(world.carried.blob(blob)(collect)).fold(fail("missing media blob"))(identity)
              assertEquals(codec.sha256(bytes), blob.sha256)
              assertEquals(
                world.carried.blob(blob.modify(_.bytes).setTo(Bundle.Bytes(1L)))(collect).left.map(_.head),
                Left(Bundle.Refused.ConcurrentSnapshot)
              )
            }
          }
          assertEquals(
            world.carried
              .page(entry.name, Bundle.Scope(None), Some(Bundle.Cursor("broken")), Bundle.PageSize(1))
              .left
              .map(_.head),
            Left(Bundle.Refused.InvalidPage)
          )
        }
        val before = rows(world.carried, Kind.Asset.entry)
        val figures = before.map(figureLine)
        assertEquals(figures.map(_.uid).toSet, Set(largeUid, smallUid))
        assert(figures.forall(_.sourceUid == sourceUid), figures.toString)
        assertEquals(
          figures.map(line => line.uid -> line.license.nonEmpty).toMap,
          Map(largeUid -> false, smallUid -> true)
        )
        val largeRow = before.find(row => figureLine(row).uid == largeUid).getOrElse(fail("no large figure row"))
        assertEquals(
          largeRow.blobs.map(blob => loaded(world.carried.blob(blob)(collect))),
          Vector(Some(large))
        )
        val links =
          rows(world.carried, Kind.AssetLink.entry).map(row => readFromString[AssetLinkLine](raw(row.payload)))
        assertEquals(links.map(line => line.uid -> line.assetUid), Vector(linkUid -> smallUid))
        assertEquals(
          loaded(
            world.carried.blob(
              Bundle.Blob(
                Bundle.Digest("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
                Bundle.Bytes(1L)
              )
            )(collect)
          ),
          None
        )
        val latest = loaded(world.carried.metadata(Bundle.Scope(None))).asOf.get
        assertEquals(rows(world.carried, Kind.Asset.entry, Bundle.Scope(Some(latest))), Vector.empty)
        assertEquals(rows(world.carried, Kind.AssetLink.entry, Bundle.Scope(Some(latest))), Vector.empty)
        val saved = loaded(world.assets.detail(source, Name("b.png")))
        val _ = moment.updateAndGet(_.plusSeconds(1L))
        val _ = loaded(
          world.assets.patch(
            source,
            Name("b.png"),
            Asset.Patch(
              saved.revision,
              None,
              Some(Some(Asset.Caption("Changed caption"))),
              None,
              None,
              start = None,
              end = None
            ),
            creator
          )
        )
        val after = rows(world.carried, Kind.Asset.entry)
        assertEquals(after.flatMap(_.blobs), before.flatMap(_.blobs))
        assert(after != before)
        assertEquals(
          rows(world.carried, Kind.Asset.entry, Bundle.Scope(Some(latest))).map(figureLine(_).uid),
          Vector(largeUid)
        )
        val figure = after.map(figureLine).find(_.uid == smallUid).getOrElse(fail("no small figure"))
        val incomingSource = Id.of[Record](UUID(0L, 100L))
        val equalHash = Id.of[Record](UUID(0L, 101L))
        val collision = Id.of[Record](UUID(0L, 102L))
        val incomingLink = Id.of[Record](UUID(0L, 103L))
        val local =
          AssetPlan.Figure(
            uid = figure.uid,
            source = figure.sourceUid,
            figure.name,
            Bytes.Digest.lift.carried(figure.sha256)
          )
        val folded = AssetPlan.reconcile(
          local = Vector(local),
          incoming = Vector(
            AssetPlan.Figure(uid = equalHash, source = incomingSource, Name("same.png"), local.sha256),
            AssetPlan.Figure(
              uid = collision,
              source = incomingSource,
              local.name,
              Bytes.sha256(Bytes.from(Vector(99.toByte)))
            )
          ),
          Vector(AssetPlan.Pair(local = local.source, incoming = incomingSource, AssetPlan.Body.Incoming)),
          Name("incoming")
        )
        assertEquals(folded.folded, Map(equalHash -> local.uid))
        val renamed = Name.free(name = local.name, Name("incoming"), Set(local.name))
        assertEquals(folded.renamed, Vector(AssetPlan.Renamed(collision, renamed)))
        assertEquals(folded.bodies, Vector(AssetPlan.BodyRename(local.source, from = local.name, to = renamed)))
        val linked = links.head
        val target = linked.targetUid.fold[AssetLinkPlan.Target](AssetLinkPlan.Target.Label(linked.targetId))(
          AssetLinkPlan.Target.Referable(_)
        )
        val semantic = AssetLinkPlan.Link(
          uid = linked.uid,
          asset = linked.assetUid,
          AssetLink.Relation.from(linked.relation).get,
          AssetLink.Kind.from(linked.targetType).get,
          target
        )
        val duplicate = semantic.modify(_.uid).setTo(incomingLink).modify(_.asset).setTo(equalHash)
        assertEquals(
          AssetLinkPlan.reconcile(local = Vector(semantic), incoming = Vector(duplicate), folded.folded).folded,
          folded.folded.updated(incomingLink, semantic.uid)
        )
        val fixture = MergeOracleFixture()
        val frame = fixture.Frame()
        val empty = fixture.request(frame)
        val offeredFigure = figure
          .modify(_.uid)
          .setTo(equalHash)
          .modify(_.sourceUid)
          .setTo(incomingSource)
          .modify(_.caption)
          .setTo(Some(Asset.Caption("Incoming metadata")))
        val offeredLink = linked.modify(_.uid).setTo(incomingLink).modify(_.assetUid).setTo(equalHash)
        val incomingEntries = Vector(
          PlanMerge.Entry(Kind.Asset.entry, Bundle.Payload.lift.carried(JsonText.of(writeToString(offeredFigure)))),
          PlanMerge.Entry(Kind.AssetLink.entry, Bundle.Payload.lift.carried(JsonText.of(writeToString(offeredLink))))
        ).map(entry =>
          entry
            .modify(_.payload)
            .setTo(
              loaded(
                codec
                  .stamped(world.carried.entries.find(_.name == entry.name).get, entry.payload, Bundle.File.Lines(1))
              )
            )
        )
        val request = empty.modify(_.entries).setTo(incomingEntries)
        val snapshot = loaded(world.carried.detached(request))
        val run = loaded(world.carried.materialized(request, snapshot))
        val pair = SourcePair(
          right = incomingSource,
          left = figure.sourceUid,
          None,
          PlanQuestions.Text("same source"),
          SourcePair.Method.StrongKey
        )
        val context = PairQuestions(
          fixture.input(empty, incoming = frame, here = frame).modify(_.runs).setTo(PlanRuns(Vector(run))),
          Vector.empty,
          Map(incomingSource -> SourceFate.Auto(pair)),
          Vector(pair),
          Vector.empty
        )
        val changed = loaded(run.first(context, PlanQuestions(Vector.empty).resolved(Vector.empty, Map.empty, None)))
        assertEquals(
          changed.merge.folds.map(value => value.from -> value.to).toMap,
          Map(equalHash -> figure.uid, incomingLink -> linked.uid)
        )
        assertEquals(changed.next.foreign.find(_.foreign == equalHash).map(_.uid), Some(figure.uid))
        val kept = readFromString[AssetLine](raw(changed.next.foreign.find(_.foreign == equalHash).get.payload))
        assertEquals(kept.caption, figure.caption)
        assertNotEquals(kept.caption, offeredFigure.caption)
        assertEquals(loaded(world.carried.materialized(request, snapshot)).foreign, run.foreign)
        assertEquals(rows(world.carried, Kind.Asset.entry), after)
        val sourceGaps = Vector(
          LicenceCheck.Gap(LicenceCheck.Item("zqfig2001_tell/b.png"), LicenceCheck.Detail("no licence · image/png"))
        )
        assertEquals(loaded(world.checks.gaps), sourceGaps)
        Vector(Asset.Provider("calibre"), Asset.Provider("open-library"), Asset.Provider("wikidata")).zipWithIndex
          .foreach { (provider, number) =>
            offered.set(Vector(UUID(0L, 200L + number)))
            val picture = ProviderAsset(
              provider,
              Asset.Key("cover"),
              NewFigure(
                Name("provider.png"),
                saved.figure.mime,
                Bytes.from(Vector(1.toByte, 2.toByte, number.toByte)),
                None,
                None
              ),
              Some(saved.figure),
              Rights.empty,
              Asset.Url("https://example.test/picture"),
              None,
              None
            )
            val _ =
              loaded(world.pictures.save(picture, PictureTarget.Place(PictureTarget.Id("fixture")), None, creator))
          }
        assertEquals(rows(world.carried, Kind.Asset.entry), after)
        assertEquals(
          loaded(world.checks.gaps).map(_.detail),
          Vector(
            LicenceCheck.Detail("no credit line · calibre cover"),
            LicenceCheck.Detail("no credit line · open-library cover"),
            LicenceCheck.Detail("no licence · no credit line · wikidata cover")
          ) ++ sourceGaps.map(_.detail)
        )
      }
  }

  private object JsonText extends Newtype[String, Pure]:
    def of(value: String): T = carry(value)

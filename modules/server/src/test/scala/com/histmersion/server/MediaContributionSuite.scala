package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.database.ReadTx
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.sources.{PostgresSourceFacts, PostgresSourceRepository, Samples, Source, SourceService}
import domain.media.{MediaExchange, PostgresMediaExchange}
import domain.media.assets.{
  Asset,
  AssetPlan,
  AssetRepo,
  AssetService,
  Bytes,
  LicenceCheck,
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
import util.identity.{Origin, Record}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPInputStream

final class MediaContributionSuite extends FunSuite:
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
  private val requests = DataReplay.requests("MediaOracleSuite")
  private val creator = Creator.Unattributed(Creator.Surface.Rest)

  private def loaded[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def raw(value: Bundle.Payload): String = readFromString[String](writeToString(value))

  private def checkProjections(check: LicenceCheck): Unit =
    val gaps = loaded(check.gaps)
    val report = Json.obj(
      "rules" -> Json.arr(
        Json.obj(
          "rule" -> DataOracle.json(writeToString(LicenceCheck.rule)),
          "description" -> DataOracle.json(writeToString(LicenceCheck.description)),
          "count" -> Json.fromInt(gaps.size),
          "items" -> Json.fromValues(
            gaps.map(gap =>
              Json.obj(
                "citekey" -> DataOracle.json(writeToString(gap.item)),
                "detail" -> DataOracle.json(writeToString(gap.detail))
              )
            )
          )
        )
      ),
      "fixed" -> Json.arr()
    )
    val original = MediaOracle.captures.find(_.request.path == "/api/lint?rule=media-licence").get
    val expected = DataOracle.json(String(MediaOracle.checked(original.response.body).toArray, UTF_8))
    assertEquals(OracleAnswer.sorted(report), OracleAnswer.sorted(expected))
    val tool = MediaOracle.captures
      .find(capture =>
        capture.request.path == "/mcp" &&
          String(MediaOracle.checked(capture.request.body).toArray, UTF_8).contains("\"name\":\"lint\"")
      )
      .get
    val response = DataOracle.json(String(MediaOracle.checked(tool.response.body).toArray, UTF_8))
    val text = DataOracle.array(DataOracle.field(response, "result"), "content").map(DataOracle.text(_, "text"))
    assert(gaps.isEmpty)
    assertEquals(text, Vector("### Lint: clean (1 rule(s) checked)\n\n_clean: media-licence_"))

  private def archive(index: Int): Map[String, Vector[Byte]] =
    val input = GZIPInputStream(ByteArrayInputStream(DataReplay.expected(requests(index)).body.toArray))
    try
      val found = Map.newBuilder[String, Vector[Byte]]
      var ended = false
      while !ended do
        val header = input.readNBytes(512)
        assertEquals(header.length, 512)
        if header.forall(_ == 0.toByte) then ended = true
        else
          val name = String(header.take(100).takeWhile(_ != 0.toByte), UTF_8)
          val size = Integer.parseInt(String(header.slice(124, 136).takeWhile(_ != 0.toByte), UTF_8).trim, 8)
          assert(size >= 0 && size <= 1048576)
          val bytes = input.readNBytes(size)
          assertEquals(bytes.length, size)
          val _ = found.addOne(name -> bytes.toVector)
          val padding = (512 - size % 512) % 512
          assertEquals(input.readNBytes(padding).length, padding)
      found.result()
    finally input.close()

  private def lines(files: Map[String, Vector[Byte]], entry: Entry.Name): Vector[String] =
    String(files(entry.toString).toArray, UTF_8).linesIterator.toVector

  private def withWorld[A](twin: Twin, origin: Id[Origin], ids: IdSource, references: MediaReferences.Exchange)(
      use: World^ => A
  ): A =
    val site = AssetService.Site(TestComposition.clock, ids, origin)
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
        TestDatabase.scratch("m7_media_contribution", collation = TestDatabase.Collation.Linguistic) { settings =>
          TestDatabase.opened(settings, Instance.Holder("media-contribution")) { database =>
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
          assert(bytes.size <= 113)
          found ++= bytes
    Right(found.result())

  Twin.values.foreach { twin =>
    Vector(34, 45).foreach { index =>
      test(s"${twin.toString}: original media archive $index projects metadata, links and bounded original blobs"):
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
        val files = archive(index)
        val figures = lines(files, Kind.Asset.entry).map(readFromString[AssetLine](_))
        val links = lines(files, Kind.AssetLink.entry).map(readFromString[AssetLinkLine](_))
        val sourceRows = lines(files, Kind.Source.entry).map(DataOracle.json)
        val sourceIds = sourceRows
          .map(value =>
            Asset.Source.lift
              .carried(Citekey.lift.parsed(JsonText.of(DataOracle.text(value, "citekey"))).toOption.get) ->
              Id.of[Record](UUID.fromString(DataOracle.text(value, "uid")))
          )
          .toMap
        val offered = AtomicReference(Vector.empty[UUID])
        val ids = new IdSource:
          def next[E](): Id[E] = offered
            .getAndUpdate(_.drop(1))
            .headOption
            .map(Id.of[E])
            .getOrElse(fail("the media projection fixture exhausted its identities"))
        val references = new MediaReferences.Exchange:
          def source(key: Asset.Source): Either[Problems, Option[Id[Record]]] = Right(sourceIds.get(key))
          def target(target: AssetLink.Target): Either[Problems, Option[Id[Record]]] =
            Right(
              links
                .find(value => value.targetType == target.kind.word && value.targetId == target.key)
                .flatMap(_.targetUid)
            )
        withWorld(twin, figures.head.origin, ids, references) { world =>
          sourceIds.toVector.sortBy(_._2.toString).foreach { (key, uid) =>
            offered.set(Vector(UUID.fromString(uid.toString)))
            val source =
              loaded(world.sources.put(Citekey.lift.parsed(key).toOption.get, AssetServiceContract.written, creator))
            assertEquals(source.uid, uid)
          }
          figures.foreach { figure =>
            val key = sourceIds.find(_._2 == figure.sourceUid).map(_._1).getOrElse(fail("missing figure source"))
            val bytes = files(codec.blobPath(figure.sha256).toString)
            offered.set(Vector(UUID.fromString(figure.uid.toString)))
            val _ = loaded(
              world.assets.addFigures(
                key,
                Vector(NewFigure(figure.name, figure.mime, Bytes.from(bytes), figure.width, figure.height)),
                figure.creator.flatMap(_.creator).getOrElse(creator)
              )
            )
            val saved = loaded(world.assets.detail(key, figure.name))
            val _ = loaded(
              world.assets.patch(
                key,
                figure.name,
                Asset.Patch(
                  saved.revision,
                  Some(figure.kind.flatMap(_.model)),
                  Some(figure.caption),
                  Some(figure.license),
                  Some(figure.geom.map(value => loaded(AssetLine.Geometry.geometry(value)))),
                  start = figure.period.map(_.start),
                  end = figure.period.map(_.end)
                ),
                creator
              )
            )
          }
          links.foreach { link =>
            val figure = figures.find(_.uid == link.assetUid).getOrElse(fail("missing linked figure"))
            val key = sourceIds.find(_._2 == figure.sourceUid).map(_._1).getOrElse(fail("missing linked source"))
            offered.set(Vector(UUID.fromString(link.uid.toString)))
            val _ = loaded(
              world.links.create(
                AssetLink.Input(
                  key,
                  figure.name,
                  AssetLink.Relation.from(link.relation).get,
                  AssetLink.Target(AssetLink.Kind.from(link.targetType).get, link.targetId),
                  link.xywh,
                  link.notes
                ),
                link.creator.flatMap(_.creator).getOrElse(creator)
              )
            )
          }
          assertEquals(world.carried.entries, MediaProtocol.contribution.carried)
          world.carried.entries.foreach { entry =>
            val actual = rows(world.carried, entry.name)
            assertEquals(actual.map(_.cursor), actual.map(_.cursor).sorted(using Bundle.Cursor.codepoint))
            val expected =
              lines(files, entry.name).map(DataOracle.json).map(value => DataOracle.text(value, "uid") -> value).toMap
            actual.foreach { row =>
              val json = DataOracle.json(raw(loaded(codec.stamped(entry, row.payload, Bundle.File.Lines(1)))))
              val original = expected(DataOracle.text(json, "uid"))
              def stable(value: Json): String =
                val fields = value.asObject
                  .getOrElse(fail("no media record"))
                  .fields
                  .filterNot((name, _) => Set("updatedAt", "rev")(name))
                writeToString(OracleAnswer.sorted(Json.Obj(JsonObject(fields))))
              assertNoDiff(stable(json), stable(original))
              val refs = loaded(world.carried.checked(entry, row.payload, Bundle.File.Lines(1)))
              assertEquals(refs.blobs, row.blobs.map(_.sha256))
              row.blobs.foreach { blob =>
                val bytes = loaded(world.carried.blob(blob)(collect)).getOrElse(fail("missing media blob"))
                assertEquals(bytes, files(codec.blobPath(blob.sha256).toString))
                assertEquals(codec.sha256(bytes), blob.sha256)
                assertEquals(loaded(world.carried.blob(blob)(collect)), Some(bytes))
                assertEquals(
                  world.carried.blob(blob.modify(_.bytes).setTo(Bundle.Bytes(1L)))(collect).left.map(_.head),
                  Left(Bundle.Refused.ConcurrentSnapshot)
                )
              }
            }
            assertEquals(actual.size, expected.size)
            assertEquals(
              world.carried
                .page(entry.name, Bundle.Scope(None), Some(Bundle.Cursor("broken")), Bundle.PageSize(1))
                .left
                .map(_.head),
              Left(Bundle.Refused.InvalidPage)
            )
          }
          val latest = loaded(world.carried.metadata(Bundle.Scope(None))).asOf.get
          assertEquals(rows(world.carried, Kind.Asset.entry, Bundle.Scope(Some(latest))), Vector.empty)
          assertEquals(rows(world.carried, Kind.AssetLink.entry, Bundle.Scope(Some(latest))), Vector.empty)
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
          val before = rows(world.carried, Kind.Asset.entry)
          val figure = figures.head
          val key = sourceIds.find(_._2 == figure.sourceUid).map(_._1).get
          val saved = loaded(world.assets.detail(key, figure.name))
          val _ = loaded(
            world.assets.patch(
              key,
              figure.name,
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
            rows(world.carried, Kind.Asset.entry, Bundle.Scope(Some(latest))).map(row =>
              readFromString[AssetLine](raw(row.payload)).uid
            ),
            Vector(figure.uid)
          )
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
          val linked = links.find(_.assetUid == figure.uid).get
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
          val offeredFigure = readFromString[AssetLine](
            raw(after.find(row => readFromString[AssetLine](raw(row.payload)).uid == figure.uid).get.payload)
          )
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
          val original = run.local.find(_.uid == figure.uid).get
          assertEquals(kept.caption, readFromString[AssetLine](raw(original.payload)).caption)
          assertNotEquals(kept.caption, offeredFigure.caption)
          assertEquals(loaded(world.carried.materialized(request, snapshot)).foreign, run.foreign)
          assertEquals(rows(world.carried, Kind.Asset.entry), after)
          val sourceGaps = figures
            .filter(_.license.isEmpty)
            .sortBy(value => Bundle.Cursor.lift.carried(value.name))(using Bundle.Cursor.codepoint)
            .map(value =>
              LicenceCheck.Gap(
                LicenceCheck.Item.lift.carried(JsonText.of(key.toString + "/" + value.name.toString)),
                LicenceCheck.Detail.lift.carried(JsonText.of("no licence · " + value.mime.toString))
              )
            )
          assertEquals(loaded(world.checks.gaps), sourceGaps)
          if index == 34 then checkProjections(world.checks)
          val beforeProviders = rows(world.carried, Kind.Asset.entry)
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
          assertEquals(rows(world.carried, Kind.Asset.entry), beforeProviders)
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
  }

  private object JsonText extends Newtype[String, Pure]:
    def of(value: String): T = carry(value)

package com.histmersion
package server

import api.data.exchange.{Bundle as WireBundle, Merge as WireMerge}
import api.library.sources.Put as WirePut
import api.media.assets.Asset as WireAsset
import domain.kernel.creator.Creator
import domain.kernel.database.ReadTx
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryControllers, LibraryState, WritingControllers}
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.citations.exchange.{CitationExchange, PostgresCitationExchange}
import domain.library.data.LibraryProtocol
import domain.library.exchange.LibraryExchange
import domain.library.findings.Finding
import domain.library.findings.exchange.{FindingExchange, PostgresFindingExchange}
import domain.library.sources.{
  PostgresFigureSources,
  PostgresSourceFacts,
  PostgresSourceRepository,
  Samples,
  Source,
  SourceService
}
import domain.library.sources.exchange.{PostgresSourceExchange, SourceExchange}
import domain.media.{MediaExchange, PostgresMediaExchange}
import domain.media.assets.{
  Asset,
  AssetRepo,
  AssetService,
  Bytes,
  FigureControllers,
  FigureHeader,
  MediaRepo,
  Mime,
  Name,
  NewFigure,
  ReadService
}
import domain.media.data.{MediaCarried, MediaProtocol}
import domain.media.figures.{FigureService, FigureStore}
import domain.media.links.{AssetLink, AssetLinkRepo, AssetLinkService, LinkAliases, MediaReferences}
import domain.media.stored.exchange.{AssetLine, AssetLinkLine}
import kernel.Like
import kernel.boundary.json.Base64
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import server.data.{IdentityContribution, IdentityProtocol}
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundlePlan,
  BundleService,
  ContributedBundles,
  Kind,
  ManifestEncoding,
  MergeControllers,
  MergeEncoding,
  MergePlanner,
  MergePlans,
  MergeRule,
  PlanQuestions,
  Resolution,
  Session,
  StoredBundles,
  YamlResolution
}
import util.data.maintenance.Permit
import util.data.registry.Registry
import util.database.{Instance, Schema, SharedMemory, TestDatabase}
import util.identity.{IdentityExchange, Origin, OriginService, PostgresIdentityExchange, Record, Tombstone}
import util.runtime.Live
import util.storage.{Files, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration
import java.util.UUID
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import java.util.zip.GZIPInputStream

import scala.caps.SharedCapability

final class MediaDomainPlanSuite extends FunSuite:
  private enum Twin:
    case Memory, Postgres
  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private val registry = Registry
    .from(Vector(LibraryProtocol.contribution, MediaProtocol.contribution, IdentityProtocol.contribution))
    .fold(problem => fail(problem.toString), identity)
  private val requests = DataReplay.requests("MediaOracleSuite")
  private val decisions = MergeOracleFixture().settings
  private val creator = Creator.Unattributed(Creator.Surface.Rest)
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def response(index: Int): Json =
    DataOracle.json(String(DataReplay.expected(requests(index)).body.toArray, UTF_8))
  private def input(index: Int): String = String(requests(index).input.toArray, UTF_8)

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

  private trait World extends SharedCapability:
    val sources: SourceService
    def assets(origin: Id[Origin]): AssetService
    def links(origin: Id[Origin]): AssetLinkService
    val media: MediaCarried
    val library: LibraryExchange
    val identities: IdentityExchange
    val reads: ReadService
    val figures: FigureService
    def planner(snapshots: MergePlanner.Snapshots): MergePlanner

  private def references(sources: SourceService): MediaReferences.Exchange = new MediaReferences.Exchange:
    def source(key: Asset.Source): Either[Problems, Option[Id[Record]]] =
      sources.known(Set(Citekey.lift.parsed(key).toOption.get), Set.empty).map(_.sources.headOption.map(_.uid))
    def target(target: AssetLink.Target): Either[Problems, Option[Id[Record]]] = target.kind match
      case AssetLink.Kind.Source  => source(Asset.Source.lift.carried(target.key))
      case AssetLink.Kind.Finding =>
        val id = Finding.Id.lift.carried(target.key)
        Finding.Id.source(id) match
          case None      => Right(None)
          case Some(key) => sources.findings(key).map(_.find(_.id == id).map(_.uid))
      case AssetLink.Kind.Place | AssetLink.Kind.Event | AssetLink.Kind.Article => Right(None)

  private def fixture[A](twin: Twin, name: String, site: SourceService.Site)(use: World => A): A = twin match
    case Twin.Memory =>
      val shared = SharedMemory()
      val state = shared.cell(LibraryState.empty)
      val memory = Source.Media()
      val source = SourceService.InMemory(state, site)
      val reader = new MediaCarried.Reader:
        def snapshot[B](work: ReadTx ?=> Either[Problems, B]): Either[Problems, B] =
          shared.readOnly(work(using new ReadTx {}))
      val contribution = MediaCarried(
        reader,
        MediaExchange.InMemory(state, memory),
        references(source),
        Bundle.PageSize(2),
        Bundle.Chunk(4096),
        codec
      )
      val contributedLibrary = LibraryExchange.inMemory(
        state,
        AssessmentService.InMemory(shared.cell(AssessmentService.State.empty), source, site.clock),
        Files.inMemory(Location.IngestOriginals),
        codec,
        Bundle.PageSize(2),
        Bundle.Chunk(4096),
        site.chunk
      )
      val identity = IdentityExchange.InMemory(shared.cell(IdentityExchange.State.empty))
      val planning = shared.cell(())
      use(new World:
        val sources: SourceService = source
        def assets(origin: Id[Origin]): AssetService =
          AssetService.InMemory(state, memory, AssetService.Site(site.clock, site.ids, origin))
        def links(origin: Id[Origin]): AssetLinkService = AssetLinkService.InMemory(
          state,
          memory,
          LinkAliases.Known[LibraryState](Map.empty, Map.empty),
          AssetService.Site(site.clock, site.ids, origin)
        )
        val media: MediaCarried = contribution
        val library: LibraryExchange = contributedLibrary
        val identities: IdentityExchange = identity
        val reads: ReadService = ReadService.InMemory(state, memory, Like.Folding.Unicode)
        val figures: FigureService = FigureService.InMemory(state, memory, site.clock)
        def planner(snapshots: MergePlanner.Snapshots): MergePlanner = MergePlanner.InMemory(planning, snapshots))
    case Twin.Postgres =>
      TestDatabase.scratch(name, collation = TestDatabase.Collation.Linguistic) { settings =>
        TestDatabase.opened(settings, Instance.Holder("media-domain-plan")) { database =>
          val _ = accepted(database.migrate())
          val source =
            SourceService(database.transactor, PostgresSourceRepository(), site, Source.Referrer.Registry.none)
          val facts = PostgresSourceFacts(PostgresSourceRepository())
          val contribution = MediaCarried(
            MediaCarried.Database(database.transactor, database.transactor),
            MediaExchange(PostgresMediaExchange()),
            references(source),
            Bundle.PageSize(2),
            Bundle.Chunk(4096),
            codec
          )
          val contributedLibrary = LibraryExchange(
            database.transactor,
            SourceExchange(PostgresSourceExchange()),
            FindingExchange(PostgresFindingExchange()),
            CitationExchange(PostgresCitationExchange()),
            AssessmentService(database.transactor, PostgresAssessmentRepository(), site.clock),
            Files.inMemory(Location.IngestOriginals),
            codec,
            Bundle.PageSize(2),
            Bundle.Chunk(4096),
            site.chunk
          )
          val identity = IdentityExchange(database.transactor, PostgresIdentityExchange())
          use(new World:
            val sources: SourceService = source
            def assets(origin: Id[Origin]): AssetService =
              AssetService(database.transactor, AssetRepo(), facts, AssetService.Site(site.clock, site.ids, origin))
            def links(origin: Id[Origin]): AssetLinkService = AssetLinkService(
              database.transactor,
              AssetLinkRepo(),
              facts,
              LinkAliases.Known[Unit](Map.empty, Map.empty),
              AssetService.Site(site.clock, site.ids, origin)
            )
            val media: MediaCarried = contribution
            val library: LibraryExchange = contributedLibrary
            val identities: IdentityExchange = identity
            val reads: ReadService = ReadService(database.transactor, MediaRepo(), facts)
            val figures: FigureService = FigureStore(database.transactor, PostgresFigureSources(), site.clock)
            def planner(snapshots: MergePlanner.Snapshots): MergePlanner = MergePlanner(database.transactor, snapshots))
        }
      }

  private def archives(world: World, instance: Bundle.Instance): StoredBundles =
    val source = ContributedBundles(
      registry,
      Vector(world.library, world.media, IdentityContribution(world.identities, codec)),
      OriginService.InMemory(
        Some(Origin(instance.id, instance.label, Record.Time.lift.carried(Source.Time.of(TestComposition.clock))))
      ),
      Schema.Version("116"),
      codec,
      Bundle.PageSize(2)
    )
    StoredBundles(
      Files.inMemory(Location.Bundles),
      source,
      Bundle.Settings(
        Root("bundles"),
        Duration.ofDays(1),
        Bundle.PageSize(2),
        Bundle.Chunk(4096),
        upload = Bundle.Bytes(10485760L),
        record = Bundle.Bytes(1048576L),
        manifest = Bundle.Bytes(1048576L)
      ),
      Schema.Version("116"),
      codec,
      TestComposition.clock
    )
  private def exported(archives: StoredBundles): Vector[Byte] =
    val found = Vector.newBuilder[Byte]
    val output = new Bundle.Output:
      def write(bytes: Bundle.Part): Either[Problems, Unit] =
        found ++= Bundle.Part.vector(bytes)
        Right(())
    val _ = accepted(archives.write(Bundle.Scope(None), output))
    found.result()
  final private class Input(bytes: Vector[Byte]) extends Bundle.Input:
    private val at = AtomicInteger(0)
    def next(): Either[Problems, Option[Bundle.Part]] =
      val start = at.getAndAdd(4096)
      Right(Option.when(start < bytes.size)(Bundle.Part.from(bytes.slice(start, start + 4096))))
  private def request(reader: StoredBundles, bytes: Vector[Byte]): MergePlanner.Request = accepted(
    reader.read(Input(bytes))(opened =>
      Right(
        MergePlanner.Request(opened.manifest, opened.entries, Vector.empty, None, decisions, problems = opened.problems)
      )
    )
  )

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: both media plan rounds use native owner snapshots and bundles without writes") {
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
      given Creator = creator
      val shared = archive(34)
      val later = archive(45)
      def figures(files: Map[String, Vector[Byte]]): Vector[AssetLine] =
        String(files(Kind.Asset.entry.toString).toArray, UTF_8).linesIterator.map(readFromString[AssetLine](_)).toVector
      val initial = figures(shared)
      val finalFigures = figures(later)
      val from = initial.head.origin
      val into = Id.of[Origin](UUID.fromString(DataOracle.text(DataOracle.field(response(48), "into"), "id")))
      val offered = AtomicReference(Vector.empty[UUID])
      val ids = new IdSource:
        def next[E](): Id[E] =
          Id.of[E](offered.getAndUpdate(_.drop(1)).headOption.getOrElse(fail("no media identity input")))
      val site = Samples.site.modify(_.ids).setTo(ids).modify(_.origin).setTo(from)
      val key = Asset.Source("zqfig2001_tell")
      fixture(twin, "m8_media_work", site) { work =>
        fixture(twin, "m8_media_home", site) { home =>
          def source(index: Int, world: World): Unit =
            val result = response(index)
            val row = DataOracle.field(result, "source")
            offered.set(
              (Vector(DataOracle.text(row, "uid")) ++ DataOracle
                .array(result, "findings")
                .map(DataOracle.text(_, "uid"))).map(UUID.fromString)
            )
            val citekey = readFromString[Citekey](writeToString(DataOracle.field(row, "citekey")))
            val _ = accepted(
              world.sources
                .put(citekey, accepted(WritingControllers.domain(readFromString[WirePut](input(index)))), creator)
            )
          def upload(index: Int, world: World, origin: Id[Origin]): Unit =
            val inputs = DataOracle
              .json(input(index))
              .asArray
              .get
              .toVector
              .map(value => readFromString[WireAsset.Input](writeToString(value)))
            val selected = if index < 34 then initial else finalFigures
            val added = NewFigure.dedupe(inputs.map { value =>
              val name = Name.lift.carried(value.name)
              val bytes = Bytes.from(
                accepted(
                  Base64.decoded(Base64.lift.carried(value.base64)).left.map(problem => fail(problem.toString))
                ).toVector
              )
              val measured = FigureHeader.file(name, bytes)
              NewFigure(
                name,
                Mime.lift.carried(value.mime),
                bytes,
                value.width.map(NewFigure.Width.lift.carried(_)).orElse(measured.width),
                value.height.map(NewFigure.Height.lift.carried(_)).orElse(measured.height)
              )
            })
            offered.set(
              added.map(value =>
                if index == 40 then UUID.nameUUIDFromBytes("media-home-figure-d".getBytes(UTF_8))
                else UUID.fromString(selected.find(_.name == value.name).get.uid.toString)
              )
            )
            val _ = accepted(world.assets(origin).addFigures(key, added, creator))
          def patch(index: Int, world: World): Unit =
            val name =
              Name.lift.carried(readFromString[WireAsset.Name](writeToString(requests(index).path.split('/').last)))
            val saved = accepted(world.assets(from).detail(key, name))
            val asked = DataOracle.json(input(index))
            val body: Json = Json.Obj(
              JsonObject(asked.asObject.get.fields :+ ("revision" -> DataOracle.json(writeToString(saved.revision))))
            )
            val _ = accepted(
              FigureControllers(world.reads, world.assets(from), LibraryControllers.wire).patch(
                WireAsset.Source.lift.carried(key),
                WireAsset.Name.lift.carried(name),
                readFromString[WireAsset.Patch](writeToString(body))
              )
            )
          def link(index: Int, world: World, origin: Id[Origin]): Unit =
            val value = DataOracle.json(input(index))
            val files = if index < 34 then shared else later
            val rows = String(files(Kind.AssetLink.entry.toString).toArray, UTF_8).linesIterator
              .map(readFromString[AssetLinkLine](_))
              .toVector
            val identity = if index == 43 then UUID.nameUUIDFromBytes("media-home-link".getBytes(UTF_8))
            else
              UUID.fromString(
                rows
                  .find(row =>
                    row.relation.toString == DataOracle.text(value, "relation") && row.targetType.toString == DataOracle
                      .text(value, "targetType") && row.targetId.toString == DataOracle.text(value, "targetId")
                  )
                  .get
                  .uid
                  .toString
              )
            offered.set(Vector(identity))
            val row = AssetLink.Input(
              key,
              readFromString[Name](writeToString(DataOracle.field(value, "assetName"))),
              AssetLink.Relation
                .from(readFromString[AssetLink.Relation.Word](writeToString(DataOracle.field(value, "relation"))))
                .get,
              AssetLink.Target(
                AssetLink.Kind
                  .from(readFromString[AssetLink.Kind.Word](writeToString(DataOracle.field(value, "targetType"))))
                  .get,
                readFromString[AssetLink.Key](writeToString(DataOracle.field(value, "targetId")))
              ),
              value.asObject.flatMap(_("xywh")).map(value => readFromString[AssetLink.Region](writeToString(value))),
              value.asObject.flatMap(_("notes")).map(value => readFromString[AssetLink.Notes](writeToString(value)))
            )
            val _ = accepted(world.links(origin).create(row, creator))
          Vector(work, home).foreach { world =>
            Vector(1, 2).foreach(source(_, world))
            val _ = accepted(world.sources.licensed(Citekey.lift.parsed(key).toOption.get, Source.Licence("CC-BY-4.0")))
            Vector(4, 5).foreach(upload(_, world, from))
            Vector(8, 9, 10).foreach(patch(_, world))
            (13 to 17).foreach(link(_, world, from))
            val _ = accepted(world.figures.fillLicences(FigureService.Mode.Apply, creator))
          }
          val reader = archives(work, Bundle.Instance(from, None))
          val base = request(reader, exported(reader))
          val local = accepted(home.media.materialized(base, accepted(home.media.detached(base)))).local ++ accepted(
            home.library.materialized(base, accepted(home.library.detached(base)))
          ).local
          val ledger = local
            .map(line => line.uid -> MergePlanner.LedgerEntry(line.uid, BundlePlan.Ledger(line.rev, Some(line.rev))))
            .toMap
          patch(37, work)
          patch(38, home)
          Vector(39, 41).foreach(upload(_, work, from))
          upload(40, home, into)
          link(42, work, from)
          link(43, home, into)
          val deleted = accepted(work.links(from).list(AssetLink.Query(None, None, None, None)))
            .find(_.number == AssetLink.Number(1L))
            .get
          val _ = accepted(work.links(from).delete(deleted.number, creator))
          accepted(
            work.identities.bury(
              Tombstone(
                Id.lift[Record].carried(deleted.prepared.uid),
                Kind.AssetLink.record,
                from,
                Record.Time.lift.carried(Asset.Time.of(site.clock))
              )
            )
          )
          val foundation = new MergeRule.Set.Foundation:
            def detached: Either[Problems, MergeRule.Set.Base] = Right(
              MergeRule.Set
                .Base(Bundle.Instance(into, None), Map.empty, ledger, Set.empty, Set.empty, Map.empty, Vector.empty)
            )
          val snapshots = accepted(
            MergeRule.Set
              .of(registry, Vector(home.library, home.media, IdentityContribution(home.identities, codec)), foundation)
          )
          val plans = MergePlans(home.planner(snapshots), snapshots, reader)
          val bundle = exported(reader)
          val permit = Permit()
          val kept = BundleService(reader, permit)
          val uploaded = accepted(kept.upload(Input(bundle))(using Granted.SettingsWrite(Principal.Local)))
          assertEquals(uploaded.problems, Vector.empty)
          val memory = SharedMemory()
          val controller = MergeControllers(
            kept,
            plans,
            Session.Service.InMemory(memory.cell(Map.empty), TestComposition.clock, permit),
            YamlResolution(),
            Live.fixed(decisions),
            ServerAnswers()
          )
          def publicPlan(answers: Vector[PlanQuestions.Answer]): WireMerge.Plan = accepted(
            controller.plan(
              WireMerge.Plan.Request(
                WireBundle.Digest.lift.carried(uploaded.sha256),
                Some(MergeEncoding(ServerAnswers()).resolution(Resolution(answers, None, None))),
                None,
                None,
                None,
                None
              )
            )
          )
          def plan(answers: Vector[PlanQuestions.Answer]): MergePlanner.Result =
            accepted(plans.planFile(Input(bundle), MergePlans.Resolutions(answers, None), decisions))
          val before = exported(reader) -> exported(archives(home, Bundle.Instance(into, None)))
          val first = plan(Vector.empty)
          assertEquals(
            first.issues.issues.map(_.issue.id.shown),
            DataOracle.array(response(48), "issues").map(DataOracle.text(_, "id"))
          )
          val answers = first.issues.issues.map(value =>
            PlanQuestions.Answer(value.issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None), None)
          )
          val second = plan(answers)
          val names = (initial ++ finalFigures)
            .map(row => row.uid.shown -> s"asset:zqfig2001_tell/${row.name.shown}")
            .toMap ++ Map(from.shown -> "instance:xsrc", into.shown -> "instance:xhome")
          Vector(
            ("# the plan, round 1", first, Vector.empty[PlanQuestions.Answer]),
            ("# the plan, round 2", second, answers)
          ).foreach { (heading, result, answers) =>
            val lines = DataOracle.resource("media/exchange.txt").linesIterator.toVector
            val golden = lines.drop(lines.indexOf(heading) + 1).takeWhile(!_.startsWith("# ")).mkString("\n")
            val published = publicPlan(answers)
            assertEquals(published.planHash.shown, result.hash.shown)
            val actual = DomainPlanOracle(names, titleInIds = true)
              .wire(published, DataOracle.json(golden))
              .replace("-" + from.shown.take(8) + ".", "-LABEL.")
            assertEquals(
              actual,
              "200 " + golden.stripSuffix("\n"),
              heading + "\n" + MergeOracleView.rows(result).mkString("\n")
            )
            val block = s"$heading\n${actual.drop(4)}\n"
            assertEquals(
              DataOracle.replaySection(answer = "media/exchange.txt", heading = heading, actual = block),
              Right(block)
            )
            assertEquals(plan(answers).hash, result.hash)
            assertEquals(publicPlan(answers).planHash, published.planHash)
          }
          assertEquals(exported(reader) -> exported(archives(home, Bundle.Instance(into, None))), before)
        }
      }
    }

    test(s"${twin.toString}: folded finding targets deduplicate figure links after owner localization") {
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
      val offered = AtomicReference(Vector.empty[UUID])
      val ids = new IdSource:
        def next[E](): Id[E] =
          Id.of[E](offered.getAndUpdate(_.drop(1)).headOption.getOrElse(fail("no folded media identity")))
      val from = Id.of[Origin](UUID(0L, 900L))
      val into = Id.of[Origin](UUID(0L, 901L))
      val site = Samples.site.modify(_.ids).setTo(ids).modify(_.origin).setTo(from)
      fixture(twin, "m8_media_fold_work", site) { work =>
        fixture(twin, "m8_media_fold_home", site.modify(_.origin).setTo(into)) { home =>
          def prepare(
              world: World,
              key: Asset.Source,
              origin: Id[Origin],
              base: Long
          ): (Id[Record], Id[Record], Id[Record]) =
            val put = accepted(WritingControllers.domain(readFromString[WirePut](input(1))))
              .modify(_.doi)
              .setTo(Some(Source.Doi("10.1234/figures")))
            offered.set(
              Vector.tabulate(1 + DataOracle.array(response(1), "findings").size)(index => UUID(0L, base + index))
            )
            val _ = accepted(world.sources.put(Citekey.lift.parsed(key).toOption.get, put, creator))
            val finding = accepted(world.sources.findings(Citekey.lift.parsed(key).toOption.get)).head
            offered.set(Vector(UUID(0L, base + 10L)))
            val _ = accepted(
              world
                .assets(origin)
                .addFigures(
                  key,
                  Vector(
                    NewFigure(
                      Name("fold.png"),
                      Mime("image/png"),
                      Bytes.from(Vector(1.toByte, 2.toByte, 3.toByte)),
                      None,
                      None
                    )
                  ),
                  creator
                )
            )
            val figure = accepted(world.assets(origin).detail(key, Name("fold.png")))
            offered.set(Vector(UUID(0L, base + 11L)))
            val link = accepted(
              world
                .links(origin)
                .create(
                  AssetLink.Input(
                    key,
                    Name("fold.png"),
                    AssetLink.Relation.Illustrates,
                    AssetLink.Target(AssetLink.Kind.Finding, AssetLink.Key.lift.carried(finding.id)),
                    None,
                    None
                  ),
                  creator
                )
            )
            (Id.lift[Record].carried(figure.uid), Id.lift[Record].carried(link.prepared.uid), finding.uid)
          val incoming = prepare(work, Asset.Source("fold_work"), from, 100L)
          val local = prepare(home, Asset.Source("fold_home"), into, 200L)
          val reader = archives(work, Bundle.Instance(from, Some(Origin.Label("work"))))
          val foundation = new MergeRule.Set.Foundation:
            def detached: Either[Problems, MergeRule.Set.Base] = Right(
              MergeRule.Set
                .Base(Bundle.Instance(into, None), Map.empty, Map.empty, Set.empty, Set.empty, Map.empty, Vector.empty)
            )
          val snapshots = accepted(
            MergeRule.Set
              .of(registry, Vector(home.library, home.media, IdentityContribution(home.identities, codec)), foundation)
          )
          val plans = MergePlans(home.planner(snapshots), snapshots, reader)
          val result =
            accepted(plans.planFile(Input(exported(reader)), MergePlans.Resolutions(Vector.empty, None), decisions))
          val folds = result.merge.folds.map(value => value.from -> value.to).toMap
          assertEquals(folds.get(incoming._1), Some(local._1))
          assertEquals(folds.get(incoming._3), Some(local._3))
          assertEquals(folds.get(incoming._2), Some(local._2))
          assertEquals(result.rows.find(_.line.foreign == incoming._2).map(_.line.uid), Some(local._2))
          assertEquals(result.problems, Vector.empty)
        }
      }
    }
  }

package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import config.catalogue.PlacesConfig
import config.data.{BundlesConfig, MergeConfig}
import config.settings.Layers
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.stored.exchange.EventLine
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.sources.Body
import domain.library.stored.exchange.SourceLine
import domain.media.assets.Bytes
import domain.media.stored.exchange.AssetLine
import domain.research.articles.{ArticleService, PostgresArticleRepository}
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  Carried,
  Entry,
  ImportedBundles,
  Kind,
  ManifestEncoding,
  MergePlans,
  Report,
  Resolution,
  StoredBundles
}
import util.data.maintenance.Permit
import util.data.registry.Contribution
import util.database.{Instance, Schema, TestDatabase}
import util.identity.{Ids, Origin, OriginService, PostgresOriginRepository}
import util.nonempty.NonEmptyVector
import util.runtime.Live
import util.storage.{Files, Key, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import scribe.Logger

import java.lang.management.{ManagementFactory, MemoryType}
import java.security.MessageDigest
import java.util.{HexFormat, Random, UUID}
import java.util.concurrent.atomic.AtomicLong

import scala.collection.immutable.ArraySeq
import scala.concurrent.duration.FiniteDuration
import scala.jdk.CollectionConverters.*
import scala.math.min

final class BundleImportVolumeSuite extends FunSuite:
  override val munitTimeout: FiniteDuration = FiniteDuration(30, "min")

  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  test("a bundle whose pictures add up to several times the heap imports while holding one picture at a time"):
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    val heap = Runtime.getRuntime.maxMemory
    assume(
      heap <= BundleImportVolumeSuite.smallHeap,
      s"runs only in its own small-heap fork (a *VolumeSuite fork of at most ${BundleImportVolumeSuite.smallHeap.toString} " +
        s"bytes); this JVM's heap is ${heap.toString} bytes"
    )
    val generated =
      BundleImportVolumeSuite.Generated(pictures = (3 * heap / 1048576L).toInt + 1, sources = 16, strays = 0)
    assert(
      generated.pictureBytes > 3 * heap,
      s"the pictures (${generated.pictureBytes.toString} bytes) must exceed three heaps (${heap.toString} each)"
    )
    val landed = imported(generated, "bundle_volume", Instance.Holder("bundle-volume"))
    val result = accepted(landed.result)
    assertEquals(result.applied, Report.Status.Applied, result.plan.problems.toString)
    assertEquals(landed.assets, Vector(s"${generated.pictures.toString} ${generated.pictureBytes.toString}"))
    assertEquals(landed.sources, Vector(generated.sources.toString))
    assertEquals(landed.originals, generated.sources)
    val peak = ManagementFactory.getMemoryPoolMXBeans.asScala
      .filter(pool => MemoryType.HEAP.equals(pool.getType))
      .map(_.getPeakUsage.getUsed)
      .sum
    Logger.root.info(
      s"bundle volume: ${generated.pictures.toString} pictures, ${generated.pictureBytes.toString} bytes, " +
        s"heap limit ${heap.toString}, peak heap pools ${peak.toString}"
    )

  test("a bundle whose events point at a place neither carried nor held here is refused, in words, before writing"):
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    val generated = BundleImportVolumeSuite.Generated(pictures = 2, sources = 1, strays = 3)
    val landed = imported(generated, "bundle_stray_place", Instance.Holder("bundle-stray-place"))
    val refusal = Bundle.Refused.MissingReference(Kind.Event.entry, Bundle.Reference.Count(1))
    assertEquals(landed.result.left.map(_.toVector), Left(Vector(refusal)))
    assertEquals(landed.assets, Vector("0 0"))
    assertEquals(landed.sources, Vector("0"))
    assertEquals(landed.events, Vector("0"))
    assertEquals(landed.originals, 0)
    val answered = ResearchAnswers().wire(refusal)
    assertEquals(answered.`case`, WireProblem.Case("MissingReference"))
    assert(answered.text.toString.contains("1 places"), answered.text.toString)

  private def imported(generated: BundleImportVolumeSuite.Generated, suite: String, holder: Instance.Holder)(using
      Granted.SettingsWrite
  ): BundleImportVolumeSuite.Landed =
    TestDatabase.scratch(suite) { database =>
      TestDatabase.opened(database, holder) { opened =>
        val schema = accepted(opened.migrate())
        val config = Layers
          .of(TestDataDefaults.bundled, Layers.UserFile.none, Map.empty)
          .fold(error => fail(error.toString), identity)
          .resolved
        val bundles = BundlesConfig.read(config).fold(error => fail(error.toString), identity)
        val merge = MergeConfig.read(config).fold(error => fail(error.toString), identity)
        val places = PlacesConfig.settings(config).fold(error => fail(error.toString), identity)
        val origins = OriginService(opened.transactor, PostgresOriginRepository())
        val here = accepted(origins.here())
        val sources = LibraryStores.stored(opened, origin = here.id)
        val articles = ArticleService(opened.transactor, PostgresArticleRepository())
        val assessments = AssessmentService(opened.transactor, PostgresAssessmentRepository(), TestDataDefaults.clock)
        val originals = Files.inMemory(Location.IngestOriginals)
        val site = Carried.Site(TestDataDefaults.clock, Ids(TestDataDefaults.clock, Random(83)), here.id)
        val result =
          Files
            .temporary(Location.Bundles) {
              val files = summon[Files]
              val settings = bundles.modify(_.directory).setTo(files.path(Key.Root))
              val wiring = BundleWiring.live(
                Live.fixed(settings),
                Live.fixed(merge),
                DataComposition.dataRegistry,
                Vector(
                  BundleWiring.automation(opened.transactor, opened.transactor, sources, articles, site),
                  BundleWiring.catalogue(
                    opened.transactor,
                    opened.transactor,
                    sources,
                    settings.page,
                    GazetteerService.ToleranceKm.lift.carried(places.pointToleranceKm)
                  ),
                  BundleWiring.library(opened.transactor, assessments, originals, settings, Body.Length(4096)),
                  BundleWiring.research(opened.transactor, opened.transactor, settings.chunk),
                  BundleWiring.media(opened.transactor, opened.transactor, sources, articles, settings),
                  BundleWiring.personal(opened.transactor, opened.transactor),
                  BundleWiring.identity(opened.transactor)
                ),
                origins,
                opened.transactor,
                opened.transactor,
                schema,
                Permit(),
                TestDataDefaults.clock,
                sources,
                assessments,
                originals,
                Body.Length(4096),
                Bytes.Limit(2097152),
                GazetteerService.ToleranceKm.lift.carried(places.pointToleranceKm),
                site
              )
              val exporter = StoredBundles(
                files,
                generated.source(schema),
                settings,
                schema,
                BundleEncoding.withManifests(ManifestEncoding()),
                TestDataDefaults.clock
              )
              exporter
                .create(Bundle.Scope(None))
                .flatMap(exported =>
                  exporter.download(exported.sha256)(input =>
                    wiring.imports.importFile(
                      input,
                      MergePlans
                        .Resolutions(Resolution.empty.resolve, Resolution.empty.editions, Resolution.empty.bundle),
                      merge,
                      Report.Preview.Apply,
                      Creator.unrecorded
                    )
                  )
                )
            }
            .flatten
        BundleImportVolumeSuite.Landed(
          result,
          assets = TestDatabase.answer(
            database,
            "SELECT count(*)::text || ' ' || coalesce(sum(octet_length(bytes)), 0)::text FROM assets"
          ),
          sources = TestDatabase.answer(database, "SELECT count(*)::text FROM sources WHERE sha256 IS NOT NULL"),
          events = TestDatabase.answer(database, "SELECT count(*)::text FROM events"),
          originals = accepted(originals.list(Key.Root)).size
        )
      }
    }

object BundleImportVolumeSuite:
  private val smallHeap = 1073741824L
  private val pictureSize = 1048576
  private val originalSize = 1048576
  private val stamp = "2026-12-13T16:43:36.011899Z"
  private val creator = """{"kind":"manual","surface":"internal"}"""

  final private case class Content(seed: Long, size: Int, text: Boolean):
    def chunk(offset: Int, length: Int): Bundle.Part =
      Bundle.Part.of(
        ArraySeq.tabulate(length)(at =>
          val position = offset + at
          if position < 8 then (97 + ((seed >> (position * 3)) & 15)).toByte
          else if text then (97 + ((seed + position) % 26)).toByte
          else ((seed * 131 + position / 61) % 251).toByte
        )
      )
    def digest: Bundle.Digest =
      val hash = MessageDigest.getInstance("SHA-256")
      Range(0, size, 65536).foreach(offset =>
        hash.update(Bundle.Part.buffer(chunk(offset = offset, length = min(65536, size - offset))))
      )
      Text.digest(HexFormat.of().formatHex(hash.digest()))

  final case class Landed(
      result: Either[Problems, ImportedBundles.Result],
      assets: Vector[String],
      sources: Vector[String],
      events: Vector[String],
      originals: Int
  )

  final class Generated(val pictures: Int, val sources: Int, val strays: Int):
    private val origin = UUID(0x01a27049be1f7496L, 0xaac4440754c795dbL)
    private val pictureContent: Vector[Content] =
      Vector.tabulate(pictures)(index => Content(1000000L + index, pictureSize, text = false))
    private val originalContent: Vector[Content] =
      Vector.tabulate(sources)(index => Content(2000000L + index, originalSize, text = false))
    private val bodyContent: Vector[Content] =
      Vector.tabulate(sources)(index => Content(3000000L + index, 8192, text = true))
    private val blobs: Map[Bundle.Digest, Content] =
      (pictureContent ++ originalContent ++ bodyContent).map(content => content.digest -> content).toMap
    private val digests: Map[Content, Bundle.Digest] = blobs.map((digest, content) => content -> digest)

    def pictureBytes: Long = pictures.toLong * pictureSize

    private def uid(space: Long, index: Int): UUID = UUID(0x01a27049c3a5705dL + space, 0xacbb000000000000L + index)

    private def blob(content: Content): Bundle.Blob =
      Bundle.Blob(digests(content), Text.size(content.size.toLong))

    private def sourceRow(index: Int): Bundle.Row =
      val body = bodyContent(index)
      val original = originalContent(index)
      val json =
        "{\"addedDate\":\"2026-12-13\",\"authors\":[\"Doe, Jane\"],\"bodySha256\":\"" + Text.hex(digests(body)) +
          "\",\"citekey\":\"zzvolume" + index.toString + "_storm\",\"creator\":" + creator + ",\"origin\":\"" +
          origin.toString + "\",\"originalExt\":\"pdf\",\"originalSha256\":\"" + Text.hex(digests(original)) +
          "\",\"regions\":[],\"status\":\"current\",\"tags\":[],\"title\":\"Volume " + index.toString +
          "\",\"topics\":[],\"uid\":\"" + uid(0L, index).toString + "\",\"updatedAt\":\"" + stamp + "\",\"year\":2001}"
      Bundle.Row(Text.cursor(index), Text.payload(json), Vector(blob(body), blob(original)))

    private def pictureRow(index: Int): Bundle.Row =
      val content = pictureContent(index)
      val json = "{\"creator\":" + creator + ",\"mime\":\"image/png\",\"name\":\"fig" + index.toString +
        ".png\",\"origin\":\"" + origin.toString + "\",\"sha256\":\"" + Text.hex(digests(content)) +
        "\",\"sourceUid\":\"" + uid(0L, index % sources).toString + "\",\"uid\":\"" + uid(1L, index).toString +
        "\",\"updatedAt\":\"" + stamp + "\"}"
      Bundle.Row(Text.cursor(index), Text.payload(json), Vector(blob(content)))

    private def strayRow(index: Int): Bundle.Row =
      val json =
        "{\"creator\":" + creator + ",\"datings\":[],\"edges\":[],\"historicity\":\"attested\",\"id\":\"zz_stray_" +
          index.toString + "\",\"kind\":\"battle\",\"label\":\"A stray " + index.toString +
          "\",\"notAfter\":-1290,\"notBefore\":-1300,\"origin\":\"" + origin.toString +
          "\",\"participants\":[],\"placeId\":\"pleiades_599971\",\"uid\":\"" + uid(2L, index).toString +
          "\",\"updatedAt\":\"" + stamp + "\"}"
      Bundle.Row(Text.cursor(index), Text.payload(json), Vector.empty)

    def source(schema: Schema.Version): Bundle.Source = new Bundle.Source:
      def entries: Vector[(Contribution.Owner, Entry)] = DataComposition.dataRegistry.carried
      def metadata(scope: Bundle.Scope): Either[Problems, Bundle.Metadata] =
        val _ = scope
        Right(
          Bundle.Metadata(
            schema,
            Bundle.Instance(Id.of[Origin](origin), None),
            None,
            Bundle.Reference(
              places = Bundle.Reference.Count(0),
              placesDigest = None,
              periods = Bundle.Reference.Count(0),
              periodsDigest = None
            )
          )
        )
      def page(
          entry: Entry.Name,
          scope: Bundle.Scope,
          after: Option[Bundle.Cursor],
          size: Bundle.PageSize
      ): Either[Problems, Bundle.Page] =
        val _ = scope
        val (total, row) =
          if entry == Kind.Source.entry then (sources, sourceRow)
          else if entry == Kind.Asset.entry then (pictures, pictureRow)
          else if entry == Kind.Event.entry then (strays, strayRow)
          else (0, sourceRow)
        val start = after.fold(0)(cursor => Text.index(cursor) + 1)
        val rows = Bundle.PageSize.first(size, Vector.range(start, total)).map(row)
        val last = start + rows.size
        Right(Bundle.Page(rows, Option.when(last < total)(rows.lastOption.map(_.cursor)).flatten))
      def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
        if entry.name == Kind.Asset.entry then
          val value = readFromString[AssetLine](Text.raw(payload))
          Right(
            Bundle.References(
              Some(Bundle.Uid.lift.carried(value.uid)),
              Vector(Bundle.Uid.lift.carried(value.sourceUid)),
              Vector(value.sha256)
            )
          )
        else if entry.name == Kind.Source.entry then
          val value = readFromString[SourceLine](Text.raw(payload))
          Right(
            Bundle.References(
              Some(Bundle.Uid.lift.carried(value.uid)),
              Vector.empty,
              value.bodySha256.toVector ++ value.originalSha256
            )
          )
        else if entry.name == Kind.Event.entry then
          val value = readFromString[EventLine](Text.raw(payload))
          Right(Bundle.References(Some(Bundle.Uid.lift.carried(value.uid)), Vector.empty, Vector.empty))
        else Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))
      def consistent(
          scope: Bundle.Scope,
          metadata: Bundle.Metadata,
          files: Vector[Bundle.File]
      ): Either[Problems, Unit] =
        val _ = (scope, metadata, files)
        Right(())
      def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
        blobs.get(blob.sha256) match
          case None          => Left(NonEmptyVector.one(Bundle.Refused.MissingBlob(blob.sha256)))
          case Some(content) =>
            val at = AtomicLong(0L)
            work(new Bundle.Input:
              def next(): Either[Problems, Option[Bundle.Part]] =
                val offset = at.getAndAdd(65536L).toInt
                Right(
                  Option.when(offset < content.size)(
                    content.chunk(offset = offset, length = min(65536, content.size - offset))
                  )
                ))

  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def hex(value: Bundle.Digest): String = unwrap(lift.carried(value))
    def digest(hex: String): Bundle.Digest =
      Bundle.Digest.lift.parsed(carry(hex)).fold(refusal => throw AssertionError(refusal.toString), identity)
    def payload(json: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(json))
    def cursor(index: Int): Bundle.Cursor =
      Bundle.Cursor.lift.carried(carry(index.toString.reverse.padTo(9, '0').reverse))
    def index(cursor: Bundle.Cursor): Int = unwrap(lift.carried(cursor)).toInt
    def size(bytes: Long): Bundle.Bytes = Number.bytes(bytes)

  private object Number extends Newtype[Long, Pure]:
    def bytes(value: Long): Bundle.Bytes =
      Bundle.Bytes.lift.parsed(carry(value)).fold(refusal => throw AssertionError(refusal.toString), identity)

package com.histmersion
package server

import config.data.MergeConfig
import domain.automation.data.{AutomationExchange, AutomationProtocol}
import domain.automation.goals.StoredGoal
import domain.automation.stored.{GoalLine, QueueLine}
import domain.catalogue.data.CatalogueProtocol
import domain.catalogue.exchange.CatalogueExchange
import domain.catalogue.stored.exchange.{AttestationLine, EventLine, PeriodLine, PlaceLine}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.data.LibraryProtocol
import domain.library.exchange.LibraryExchange
import domain.library.sources.{Body, Source}
import domain.library.stored.exchange.{FindingLine, LibraryLine, SourceLine}
import domain.research.data.{ResearchData, ResearchExchange}
import domain.research.stored.ResearchLine
import kernel.Newtype
import server.data.{Contributions, IdentityContribution, IdentityProtocol}
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundlePlan,
  Diff3,
  Entry,
  Kind,
  ManifestEncoding,
  MergePlanner,
  MergeRule,
  MergeSettings,
  PlanMerge,
  PlanRules,
  PlanRun
}
import util.data.registry.Contribution
import util.database.Schema
import util.identity.{Origin, Record}
import util.identity.stored.TombstoneLine

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonValueCodec}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.Assertions
import org.ekrich.config.ConfigFactory

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant
import java.util.{Locale, UUID}

import scala.util.Random

final class MergeOracleFixture extends Assertions:
  val codec: Bundle.Codec = BundleEncoding.withManifests(ManifestEncoding())
  val work: Id[Origin] = Id.of[Origin](UUID.fromString("0191a2f0-0000-7000-8000-000000000001"))
  val home: Id[Origin] = Id.of[Origin](UUID.fromString("0193c0f0-0000-7000-8000-000000000002"))
  private val at = "2026-10-01T09:00:00.000000Z"
  private val registry = Contributions.registry.fold(problem => fail(problem.toString), identity)
  val settings: MergeSettings = MergeConfig
    .read(
      ConfigFactory
        .parseResources("reference.conf")
        .getConfig("histmersion.merge")
        .resolve()
        .atPath("histmersion.merge")
    )
    .fold(problem => fail(problem.toString), identity)

  def uid(name: String): Id[Record] = Id.of[Record](UUID.nameUUIDFromBytes(name.getBytes(UTF_8)))
  def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def text(value: String): Json = Json.fromString(value)
  private def optional(value: Option[String]): Json = value.fold[Json](Json.Null)(text)
  private def strings(values: Vector[String]): Json = Json.fromValues(values.map(text))
  private def decoded[A: JsonValueCodec](value: Json): A = readFromString[A](writeToString(value))

  final case class SourceSeed(
      name: String,
      key: String,
      title: String,
      authors: Vector[String],
      year: Option[Long],
      doi: Option[String] = None,
      original: Option[String] = None,
      body: Option[String] = None,
      status: String = "current",
      summary: Option[String] = None,
      notes: Option[String] = None,
      venue: Option[String] = None,
      origin: Id[Origin] = work
  )

  def source(value: SourceSeed): SourceLine = decoded(
    Json.obj(
      "uid" -> text(uid(value.name).toString),
      "origin" -> text(value.origin.toString),
      "citekey" -> text(value.key),
      "title" -> text(value.title),
      "authors" -> strings(value.authors),
      "year" -> value.year.fold[Json](Json.Null)(Json.fromLong),
      "doi" -> optional(value.doi),
      "venue" -> optional(value.venue),
      "status" -> text(value.status),
      "topics" -> strings(Vector.empty),
      "regions" -> strings(Vector.empty),
      "tags" -> strings(Vector.empty),
      "period" -> Json.Null,
      "summary" -> optional(value.summary),
      "notes" -> optional(value.notes),
      "provenance" -> Json.Null,
      "citedByCount" -> Json.Null,
      "influentialCitations" -> Json.Null,
      "addedDate" -> text("2026-01-01"),
      "bodySha256" -> value.body.fold[Json](Json.Null)(body =>
        text(Text.digest(codec.sha256(body.getBytes(UTF_8).toVector)))
      ),
      "originalSha256" -> optional(value.original),
      "originalExt" -> Json.Null,
      "updatedAt" -> text(at)
    )
  )

  def article(name: String, slug: String, body: String, origin: Id[Origin] = work): ResearchLine.Article = decoded(
    Json.obj(
      "uid" -> text(uid(name).toString),
      "origin" -> text(origin.toString),
      "slug" -> text(slug),
      "title" -> text(slug.replace('_', ' ')),
      "kind" -> text("concept"),
      "body" -> text(body),
      "summary" -> Json.Null,
      "tags" -> strings(Vector.empty),
      "regions" -> strings(Vector.empty),
      "period" -> Json.Null,
      "updatedAt" -> text(at)
    )
  )

  def event(
      name: String,
      id: String,
      label: String,
      origin: Id[Origin] = work,
      from: Long = -1200L,
      to: Long = -1190L
  ): EventLine = decoded(
    Json.obj(
      "uid" -> text(uid(name).toString),
      "origin" -> text(origin.toString),
      "id" -> text(id),
      "label" -> text(label),
      "kind" -> text("battle"),
      "notBefore" -> Json.fromLong(from),
      "beginBy" -> Json.Null,
      "endFrom" -> Json.Null,
      "notAfter" -> Json.fromLong(to),
      "historicity" -> text("historical"),
      "geom" -> Json.Null,
      "placeId" -> Json.Null,
      "parentUid" -> Json.Null,
      "description" -> Json.Null,
      "citekey" -> Json.Null,
      "sourceUid" -> Json.Null,
      "datings" -> Json.arr(),
      "edges" -> Json.arr(),
      "participants" -> Json.arr(),
      "updatedAt" -> text(at)
    )
  )

  def goal(
      name: String,
      slug: String,
      title: String,
      origin: Id[Origin] = work,
      notes: Option[String] = None
  ): GoalLine = decoded(
    Json.obj(
      "uid" -> text(uid(name).toString),
      "origin" -> text(origin.toString),
      "slug" -> text(slug),
      "title" -> text(title),
      "status" -> text("planned"),
      "notes" -> optional(notes),
      "tags" -> Json.arr(),
      "regions" -> Json.arr(),
      "period" -> Json.Null,
      "parentUid" -> Json.Null,
      "createdAt" -> text(at),
      "updatedAt" -> text(at)
    )
  )

  def alias(name: String, target: String): LibraryLine.Alias = decoded(
    Json.obj(
      "alias" -> text(name),
      "sourceUid" -> text(uid(target).toString),
      "createdAt" -> text(at)
    )
  )

  final case class Frame(
      sources: Vector[SourceLine] = Vector.empty,
      aliases: Vector[LibraryLine.Alias] = Vector.empty,
      findings: Vector[FindingLine] = Vector.empty,
      articles: Vector[ResearchLine.Article] = Vector.empty,
      versions: Vector[ResearchLine.Version] = Vector.empty,
      articleAliases: Vector[ResearchLine.Alias] = Vector.empty,
      events: Vector[EventLine] = Vector.empty,
      places: Vector[PlaceLine] = Vector.empty,
      periods: Vector[PeriodLine] = Vector.empty,
      attestations: Vector[AttestationLine] = Vector.empty,
      goals: Vector[GoalLine] = Vector.empty,
      queue: Vector[QueueLine] = Vector.empty,
      goalAliases: Vector[GoalLine.Alias] = Vector.empty,
      tombstones: Vector[TombstoneLine] = Vector.empty,
      bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty
  ):
    def entries: Vector[PlanMerge.Entry] =
      def carried[A: JsonValueCodec](name: Entry.Name, rows: Vector[A]): Vector[PlanMerge.Entry] =
        val definition = registry.carried.find(_._2.name == name).map(_._2).get
        rows.map(row =>
          PlanMerge.Entry(
            name,
            accepted(codec.stamped(definition, Text.payload(writeToString(row)), Bundle.File.Lines(1)))
          )
        )
      carried(Kind.Source.entry, sources) ++ carried(Entry.Name("entities/aliases.ndjson"), aliases) ++
        carried(Kind.Finding.entry, findings) ++ carried(Kind.Article.entry, articles) ++
        carried(Kind.ArticleVersion.entry, versions) ++ carried(
          Entry.Name("entities/article-aliases.ndjson"),
          articleAliases
        ) ++
        carried(Kind.Event.entry, events) ++ carried(Kind.Place.entry, places) ++ carried(Kind.Period.entry, periods) ++
        carried(Kind.Attestation.entry, attestations) ++ carried(Kind.Goal.entry, goals) ++
        carried(Kind.QueueItem.entry, queue) ++ carried(Entry.Name("entities/goal-aliases.ndjson"), goalAliases) ++
        carried(IdentityProtocol.tombstones.name, tombstones)

  val olsen: String =
    val random = Random(2015)
    Vector
      .fill(3000) {
        val length = random.nextInt(7) + 3
        random.alphanumeric.take(length).mkString
      }
      .mkString(" ")
  val olsenAgain: String = olsen
    .split(' ')
    .zipWithIndex
    .map { (word, index) =>
      if index % 50 == 0 then word.toUpperCase(Locale.ROOT).reverse else word
    }
    .mkString(" ")
  private val original = "9f2e" + "0" * 60
  val sharedOriginal: SourceLine = source(
    SourceSeed(
      name = "shared",
      key = "zzshared2001_alpha",
      title = "Alpha",
      Vector("Doe, John"),
      Some(2001L),
      summary = Some("as imported")
    )
  )
  val goalOriginal: GoalLine = goal(name = "goal-shared", slug = "zz_shared_goal", title = "Shared goal")
  private val bodies = Vector(olsen, olsenAgain, "Kuhrt body, work's OCR", "Kuhrt body, home's OCR")
    .map(body => codec.sha256(body.getBytes(UTF_8).toVector) -> Diff3.Text.lift.carried(Text.of(body)))
    .toMap

  val foreign: Frame = Frame(
    sources = Vector(
      SourceSeed(
        name = "w-guterbock",
        key = "guterbock1997_perspectives",
        title = "Perspectives on Hittite Civilization: Selected Writings",
        Vector("H. G. Güterbock", "Harry A. Hoffner"),
        Some(1997L),
        doi = Some("10.5555/oip26"),
        venue = Some("Oriental Institute"),
        notes = Some("work's notes")
      ),
      SourceSeed(
        name = "w-kuhrt",
        key = "kuhrt1995_near",
        title = "The Ancient Near East c. 3000-330 BC",
        Vector("Amélie Kuhrt"),
        Some(1995L),
        doi = Some("10.4324/9780203431566"),
        original = Some(original),
        body = Some("Kuhrt body, work's OCR")
      ),
      SourceSeed(
        name = "w-bryce",
        key = "bryce2005_kingdom",
        title = "The Kingdom of the Hittites",
        Vector("Trevor Bryce"),
        Some(2006L),
        doi = Some("10.1093/acprof:oso/9780199279081.001.0001"),
        status = "contested"
      ),
      SourceSeed(
        name = "w-page",
        key = "page2024_history",
        title = "History and the Homeric Iliad",
        Vector("Denys Page"),
        Some(2024L),
        venue = Some("Sather Classical Lectures")
      ),
      SourceSeed(
        name = "w-smith",
        key = "smith2019_ritual",
        title = "Ritual and Kingship in Early Mesopotamia",
        Vector("M. Smith"),
        Some(2019L)
      ),
      SourceSeed(
        name = "w-latacz",
        key = "latacz2023_troy",
        title = "Troy and Homer: Towards a Solution of an Old Mystery",
        Vector("Latacz, Joachim"),
        Some(2004L)
      ),
      SourceSeed(
        name = "w-harrison",
        key = "harrison1903_prolegomena",
        title = "Prolegomena to the Study of Greek Religion",
        Vector("Harrison, Jane Ellen, 1850-1928"),
        Some(1903L)
      ),
      SourceSeed(
        name = "w-olsen",
        key = "olsen2015_penelope",
        title = "Penelope's Weaving",
        Vector("Barbara Olsen"),
        Some(2015L),
        body = Some(olsen)
      )
    ).map(source) ++ Vector(
      sharedOriginal.modify(_.summary).setTo(Some(Source.Summary("edited at work"))),
      source(
        SourceSeed(
          name = "w-new",
          key = "zznew2020_only",
          title = "A Book Only Work Has",
          Vector("Roe, Richard"),
          Some(2020L)
        )
      )
    ),
    aliases = Vector(alias(name = "harrison1903_old", target = "w-harrison")),
    articles = Vector(
      article(
        name = "w-bac",
        slug = "bronze_age_collapse",
        body = "Work's account of the collapse, citing [[kuhrt1995_near]]."
      ),
      article(name = "w-same", slug = "zz_same_text", body = "Identical on both sides.")
    ),
    events = Vector(event(name = "w-siege", id = "zz_siege", label = "Siege of Troy (work)")),
    goals = Vector(goal(name = "w-goal", slug = "zz_goal_both", title = "Goal created at work")),
    tombstones = Vector(
      decoded[TombstoneLine](
        Json.obj(
          "uid" -> text(uid("goal-shared").toString),
          "kind" -> text("goal"),
          "origin" -> text(work.toString),
          "deletedAt" -> text(at)
        )
      )
    ),
    bodies = bodies
  )

  val local: Frame = Frame(
    sources = Vector(
      SourceSeed(
        name = "h-guterbock",
        key = "guterbock1997_hittite",
        title = "Perspectives on Hittite civilization",
        Vector("Hoffner, Harry A.", "Güterbock, Hans G."),
        Some(1997L),
        venue = Some("Oriental Institute"),
        notes = Some("home's notes"),
        origin = home
      ),
      SourceSeed(
        name = "h-kuhrt",
        key = "kuhrt1995_ancient",
        title = "The Ancient Near East, c. 3000–330 BC",
        Vector("Kuhrt, Amelie"),
        Some(1995L),
        doi = Some("10.4324/9781315682334"),
        original = Some(original),
        body = Some("Kuhrt body, home's OCR"),
        origin = home
      ),
      SourceSeed(
        name = "h-bryce",
        key = "bryce2005_kingdom_hittites",
        title = "The kingdom of the Hittites",
        Vector("Bryce, Trevor"),
        Some(2005L),
        doi = Some("https://doi.org/10.1093/acprof:oso/9780199279081.001.0001"),
        origin = home
      ),
      SourceSeed(
        name = "h-page",
        key = "page1959_history",
        title = "History and the Homeric Iliad",
        Vector("Page, Denys"),
        Some(1959L),
        venue = Some("Sather Classical Lectures"),
        origin = home
      ),
      SourceSeed(
        name = "h-smith",
        key = "smith2019_ritual",
        title = "Ritual Economies of the Aegean",
        Vector("Smith, J."),
        Some(2019L),
        origin = home
      ),
      SourceSeed(
        name = "h-latacz",
        key = "latacz2004_troy",
        title = "Troy and Homer: Towards a Solution of an Old Mystery",
        Vector("Joachim Latacz"),
        Some(2004L),
        origin = home
      ),
      SourceSeed(
        name = "h-harrison",
        key = "harrison1903_prolegomena_greek",
        title = "Prolegomena to the study of Greek religion",
        Vector("Jane Harrison"),
        Some(1903L),
        origin = home
      ),
      SourceSeed(
        name = "h-themis",
        key = "harrison1912_themis",
        title = "Themis: A Study of the Social Origins of Greek Religion",
        Vector("Jane Harrison"),
        Some(1912L),
        origin = home
      ),
      SourceSeed(
        name = "h-olsen",
        key = "olsen2015_penelope_weaving",
        title = "Penelope’s weaving",
        Vector("Olsen, Barbara"),
        Some(2015L),
        body = Some(olsenAgain),
        origin = home
      )
    ).map(source) :+ sharedOriginal.modify(_.summary).setTo(Some(Source.Summary("edited at home"))),
    aliases = Vector(
      alias(name = "latacz2023_troy", target = "h-latacz"),
      alias(name = "harrison1903_old", target = "h-themis")
    ),
    articles = Vector(
      article(name = "h-bac", slug = "bronze_age_collapse", body = "Home's account of the collapse.", origin = home),
      article(name = "h-same", slug = "zz_same_text", body = "Identical on both sides.", origin = home)
    ),
    events = Vector(
      event(
        name = "h-siege",
        id = "zz_siege",
        label = "Siege of Troy (home)",
        origin = home,
        from = -1210L,
        to = -1180L
      )
    ),
    goals = Vector(
      goalOriginal.modify(_.notes).setTo(Some(StoredGoal.Notes("edited at home"))),
      goal(name = "h-goal", slug = "zz_goal_both", title = "Goal created at home", origin = home)
    ),
    bodies = bodies
  )

  private def revision[A: JsonValueCodec](kind: Kind, value: A): BundlePlan.Rev =
    val definition = registry.carried.find(_._2.record.contains(kind)).map(_._2).get
    val payload = accepted(codec.stamped(definition, Text.payload(writeToString(value)), Bundle.File.Lines(1)))
    val digest = DataOracle.field(DataOracle.json(Text.raw(payload)), "rev").asString.get
    BundlePlan.Rev.lift.carried(Text.of(digest))
  val ledger: Map[Id[Record], MergePlanner.LedgerEntry] = Vector(
    sharedOriginal.uid -> revision(Kind.Source, sharedOriginal),
    goalOriginal.uid -> revision(Kind.Goal, goalOriginal)
  ).map((id, revision) => id -> MergePlanner.LedgerEntry(id, BundlePlan.Ledger(revision, Some(revision)))).toMap

  def request(frame: Frame): MergePlanner.Request = MergePlanner.Request(
    Bundle.Manifest(
      Bundle.Format.current,
      Bundle.Version.current,
      Schema.Version("36"),
      Id.of[Bundle](UUID.nameUUIDFromBytes("bundle".getBytes(UTF_8))),
      Bundle.Instance(work, Some(Origin.Label("work"))),
      since = None,
      asOf = Some(Moment.at(at)),
      Vector.empty,
      Bundle.Blobs(Bundle.Blobs.Count(0), Bundle.Bytes(0L)),
      Bundle.Reference(
        places = Bundle.Reference.Count(0),
        placesDigest = None,
        periods = Bundle.Reference.Count(0),
        periodsDigest = None
      )
    ),
    frame.entries,
    Vector.empty,
    None,
    settings,
    frame.bodies
  )

  def input(request: MergePlanner.Request, incoming: Frame, here: Frame): MergePlanner.Input =
    val library = accepted(
      LibraryExchange.planned(
        request,
        LibraryExchange.Snapshot(here.sources, here.findings, here.aliases, here.bodies),
        codec,
        Body.Length(100000)
      )
    )
    val research = accepted(
      ResearchExchange.planned(
        local = ResearchExchange.Snapshot(here.articles, here.versions, here.articleAliases, Map.empty),
        incoming = ResearchExchange.Snapshot(incoming.articles, incoming.versions, incoming.articleAliases, Map.empty),
        codec
      )
    )
    val automation = accepted(
      AutomationExchange.planned(
        local = AutomationExchange.Snapshot(here.goals, here.queue, here.goalAliases),
        incoming = AutomationExchange.Snapshot(incoming.goals, incoming.queue, incoming.goalAliases),
        codec
      )
    )
    val catalogueNames = CatalogueProtocol.contribution.carried.map(_.name).toSet
    val catalogue = accepted(
      CatalogueExchange.planned(
        request,
        CatalogueExchange
          .Snapshot(here.entries.filter(entry => catalogueNames(entry.name)), Vector.empty, Vector.empty),
        codec
      )
    )
    val identity = accepted(IdentityContribution.planned(request, codec))
    val bindings = Vector(
      FixtureRules(LibraryProtocol.contribution, library),
      FixtureRules(ResearchData.contribution, research),
      FixtureRules(AutomationProtocol.contribution, automation),
      FixtureRules(CatalogueProtocol.contribution, catalogue),
      FixtureRules(IdentityProtocol.contribution, identity)
    )
    val foundation = new MergeRule.Set.Foundation:
      def detached: Either[Problems, MergeRule.Set.Base] = Right(
        MergeRule.Set.Base(
          Bundle.Instance(home, Some(Origin.Label("home"))),
          Map.empty,
          ledger,
          Set.empty,
          Set.empty,
          Map.empty,
          Vector.empty
        )
      )
    val snapshots = accepted(MergeRule.Set.of(registry, bindings, foundation))
    accepted(snapshots.materialized(request, accepted(snapshots.detached(request))))

  final private case class FixtureSnapshot(run: PlanRun) extends PlanRules.Detached
  final private case class FixtureRules(contribution: Contribution, run: PlanRun) extends PlanRules:
    def owner: Contribution.Owner = contribution.owner
    def entries: Vector[Entry] = contribution.carried
    def detached(request: MergePlanner.Request): Either[Problems, PlanRules.Detached] = Right(FixtureSnapshot(run))
    def materialized(request: MergePlanner.Request, snapshot: PlanRules.Detached): Either[Problems, PlanRun] =
      snapshot match
        case FixtureSnapshot(value) => Right(value)
        case _                      => fail("unexpected fixture snapshot")

  private object Moment extends Newtype[Instant, Pure]:
    def at(value: String): Bundle.Time = Bundle.Time.lift.carried(carry(Instant.parse(value)))

  private object Text extends Newtype[String, Pure]:
    def of(value: String): T = carry(value)
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def digest(value: Bundle.Digest): String = unwrap(lift.carried(value))

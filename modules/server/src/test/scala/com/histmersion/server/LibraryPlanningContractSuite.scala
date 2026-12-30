package com.histmersion
package server

import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.{Citekey, LibraryState}
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.citations.Edge
import domain.library.citations.exchange.{CitationExchange, PostgresCitationExchange}
import domain.library.citations.stored.KindWord
import domain.library.data.LibraryProtocol
import domain.library.exchange.LibraryExchange
import domain.library.findings.Finding
import domain.library.findings.exchange.{FindingExchange, PostgresFindingExchange}
import domain.library.sources.{Body, PostgresSourceRepository, Put, Samples, Source, SourceService}
import domain.library.sources.exchange.{PostgresSourceExchange, SourceExchange}
import domain.library.stored.exchange.{FindingLine, LibraryLine, SourceLine}
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundlePlan,
  ContributedBundles,
  Diff3,
  Entry,
  Fingerprint,
  Kind,
  ManifestEncoding,
  MatchWeights,
  MergePlanner,
  MergePlans,
  MergeRule,
  MergeSettings,
  MinHash,
  PlanMerge,
  PlanQuestions,
  PlanRelabels,
  SourceFate,
  StoredBundles
}
import util.data.registry.Registry
import util.database.{DatabaseProblem, Instance, Schema, SharedMemory, SharedTransactor, TestDatabase}
import util.identity.{Ids, Origin, OriginService, Record}
import util.nonempty.NonEmptyVector
import util.storage.{Files, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, ZoneOffset}
import java.util.{SplittableRandom, UUID}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import scala.caps.SharedCapability

final class LibraryPlanningContractSuite extends FunSuite:
  private enum Twin:
    case Memory, Database

  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private def readGrant: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
  private def writeGrant: Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private def refused: Problems = NonEmptyVector.one(DatabaseProblem.Quiescing)
  private def result[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def site(seed: Long): SourceService.Site = Samples.site
    .modify(_.ids)
    .setTo(
      Ids(Samples.site.clock, SplittableRandom(seed))
    )

  private def settings: MergeSettings = MergeSettings(
    autoMerge = MatchWeights.Weight(14d),
    newAtMost = MatchWeights.Weight(4d),
    MinHash.Size(64),
    Fingerprint.Similarity(0.6d),
    findingWithinKm = MergeSettings.Km(50d),
    MatchWeights(
      titleFingerprint = MatchWeights.Weight(9d),
      titleMain = MatchWeights.Weight(7d),
      titleSimilar = MatchWeights.Weight(5d),
      titleSimilarAtLeast = Fingerprint.Similarity(0.92d),
      titleTokens = MatchWeights.Weight(2d),
      titleTokensAtLeast = Fingerprint.Similarity(0.7d),
      titleDiffers = MatchWeights.Weight(-6d),
      authorsSame = MatchWeights.Weight(6d),
      authorsFirst = MatchWeights.Weight(4d),
      authorsOverlap = MatchWeights.Weight(2d),
      authorsDisjoint = MatchWeights.Weight(-5d),
      yearEqual = MatchWeights.Weight(3d),
      yearNear = MatchWeights.Weight(1.5d),
      yearReprint = MatchWeights.Weight(0.5d),
      yearFar = MatchWeights.Weight(-2d),
      venueEqual = MatchWeights.Weight(1d),
      venueDiffers = MatchWeights.Weight(-0.5d),
      bodySame = MatchWeights.Weight(8d),
      bodySameAtLeast = Fingerprint.Similarity(0.8d),
      bodyEdition = MatchWeights.Weight(2d),
      bodyEditionAtLeast = Fingerprint.Similarity(0.3d),
      bodyDiffers = MatchWeights.Weight(-4d),
      bodyDiffersBelow = Fingerprint.Similarity(0.1d),
      alias = MatchWeights.Weight(8d)
    ),
    placeWithinKm = MergeSettings.Km(5d),
    Fingerprint.Similarity(0.8d),
    minhashSeed = MinHash.Seed(0x9e3779b9)
  )

  private def put: Put = Put(
    title = Source.Title("The walls of Ḫattuša 𐎀"),
    authors = Vector(Source.Author("Żółć, Ann")),
    doi = Some(Source.Doi("10.1234/planning")),
    year = Some(Year(1995L)),
    venue = None,
    status = None,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    summary = None,
    body = Some(Body.Text("Walls stood beside the river.")),
    notes = None,
    citedBy = None,
    influential = None,
    provenance = None,
    calibre = None,
    findings = Vector(
      Finding.Input(Finding.Claim("The walls stood beside the river"), None, None, None, None, Vector.empty, None, None)
    ),
    edges = Vector.empty
  )

  private trait World extends SharedCapability:
    def sources: SourceService
    val exchange: LibraryExchange
    def shared: SharedTransactor
    def planner(snapshots: MergePlanner.Snapshots): MergePlanner

  final private class MemoryWorld(memory: SharedMemory, seed: Long, first: Option[Id[Record]] = None) extends World:
    private val state = memory.cell(LibraryState.empty)
    private val planning = memory.cell(())
    private val offered = AtomicReference(first)
    private val fallback = site(seed)
    private val assigned = new IdSource:
      def next[E](): Id[E] =
        offered.getAndSet(None).fold(fallback.ids.next[E]())(value => Id.of[E](UUID.fromString(value.toString)))
    private val location = fallback.modify(_.ids).setTo(assigned)
    val sources: SourceService = SourceService.InMemory(state, location)
    private val assessments =
      AssessmentService.InMemory(memory.cell(AssessmentService.State.empty), sources, location.clock)
    val exchange: LibraryExchange = LibraryExchange.inMemory(
      state,
      assessments,
      Files.inMemory(Location.IngestOriginals),
      codec,
      Bundle.PageSize(2),
      Bundle.Chunk(128),
      location.chunk
    )
    def shared: SharedTransactor = memory
    def planner(snapshots: MergePlanner.Snapshots): MergePlanner = MergePlanner.InMemory(planning, snapshots)

  private def fixture(twin: Twin)(work: World => Unit): Unit = twin match
    case Twin.Memory   => work(MemoryWorld(SharedMemory(), 7L))
    case Twin.Database =>
      TestDatabase.scratch("library-planning") { settings =>
        TestDatabase.opened(settings, Instance.Holder("library-planning")) { database =>
          val _ = result(database.migrate())
          val location = site(7L)
          val service =
            SourceService(database.transactor, PostgresSourceRepository(), location, Source.Referrer.Registry.none)
          val assessments = AssessmentService(database.transactor, PostgresAssessmentRepository(), location.clock)
          val contribution = LibraryExchange(
            database.transactor,
            SourceExchange(PostgresSourceExchange()),
            FindingExchange(PostgresFindingExchange()),
            CitationExchange(PostgresCitationExchange()),
            assessments,
            Files.inMemory(Location.IngestOriginals),
            codec,
            Bundle.PageSize(2),
            Bundle.Chunk(128),
            location.chunk
          )
          work(new World:
            def sources: SourceService = service
            val exchange: LibraryExchange = contribution
            def shared: SharedTransactor = database.transactor
            def planner(snapshots: MergePlanner.Snapshots): MergePlanner = MergePlanner(database.transactor, snapshots))
        }
      }

  private def entries(world: World): Vector[PlanMerge.Entry] = world.exchange.entries.flatMap { entry =>
    var after = Option.empty[Bundle.Cursor]
    var ended = false
    var found = Vector.empty[PlanMerge.Entry]
    while !ended do
      val next = result(world.exchange.page(entry.name, Bundle.Scope(None), after, Bundle.PageSize(2)))
      found ++= next.rows.map(row =>
        PlanMerge.Entry(entry.name, result(codec.stamped(entry, row.payload, Bundle.File.Lines(1))))
      )
      after = next.next
      ended = after.isEmpty
    found
  }

  private def request(world: World): MergePlanner.Request =
    val foreign = entries(world)
    MergePlanner.Request(
      Bundle.Manifest(
        Bundle.Format.current,
        Bundle.Version.current,
        Schema.Version("116"),
        Id.of[Bundle](new UUID(0L, 77L)),
        Bundle.Instance(Id.of[Origin](new UUID(0L, 88L)), None),
        since = None,
        asOf = None,
        Vector.empty,
        Bundle.Blobs(Bundle.Blobs.Count(0), Bundle.Bytes(0L)),
        Bundle.Reference(
          places = Bundle.Reference.Count(0),
          placesDigest = None,
          periods = Bundle.Reference.Count(0),
          periodsDigest = None
        )
      ),
      foreign,
      Vector.empty,
      None,
      settings,
      result(world.sources.citekeys)
        .flatMap(key => result(world.sources.scan(key)))
        .map(body => codec.sha256(Text.bytes(body)) -> Diff3.Text.lift.carried(body))
        .toMap
    )

  private def snapshots(
      world: World,
      removedAliases: Map[PlanRelabels.Label, Bundle.Time] = Map.empty,
      redirects: Map[Id[Record], Id[Record]] = Map.empty
  ): MergePlanner.Snapshots =
    val registry = Registry.from(Vector(LibraryProtocol.contribution)).fold(problem => fail(problem.toString), identity)
    val foundation = new MergeRule.Set.Foundation:
      def detached: Either[Problems, MergeRule.Set.Base] = Right(
        MergeRule.Set.Base(
          Bundle.Instance(Id.of[Origin](new UUID(0L, 99L)), None),
          redirects,
          Map.empty,
          Set.empty,
          Set.empty,
          Map.empty,
          Vector.empty,
          removedAliases = removedAliases
        )
      )
    result(MergeRule.Set.of(registry, Vector(world.exchange), foundation))

  private def planner(
      world: World,
      removedAliases: Map[PlanRelabels.Label, Bundle.Time] = Map.empty,
      redirects: Map[Id[Record], Id[Record]] = Map.empty
  ): MergePlanner = world.planner(snapshots(world, removedAliases, redirects))

  final private class Input(bytes: Vector[Byte]) extends Bundle.Input:
    private val at = AtomicInteger(0)
    def next(): Either[Problems, Option[Bundle.Part]] =
      val offset = at.getAndAdd(4096)
      val part = bytes.slice(offset, offset + 4096)
      Right(Option.when(part.nonEmpty)(Bundle.Part.from(part)))

  private def insert(world: World, key: Citekey, value: Put): Source =
    result(world.sources.put(key, value, Samples.bare.creator)(using writeGrant))

  Twin.values.foreach { twin =>
    val label = twin match
      case Twin.Memory   => "memory"
      case Twin.Database => "database"

    test(s"$label: source folds retain local citations, write growing edge sets and drop self loops") {
      fixture(twin) { home =>
        val peer = insert(
          home,
          Citekey("zzpeer2000_other"),
          put
            .modify(_.doi)
            .setTo(None)
            .modify(_.title)
            .setTo(Source.Title("An unrelated peer"))
            .modify(_.body)
            .setTo(None)
            .modify(_.findings)
            .setTo(Vector.empty)
        )
        val local = insert(
          home,
          Citekey("zzhome1995_walls"),
          put
            .modify(_.edges)
            .setTo(
              Vector(
                Edge.Input(Edge.Name.of(peer.citekey), Edge.Kind.References, None),
                Edge.Input(Edge.Name("missing2000_work"), Edge.Kind.Cites, None)
              )
            )
        )
        val work = MemoryWorld(SharedMemory(), 77L)
        val foreign = insert(work, Citekey("zzwork1995_walls"), put)
        val definition = home.exchange.entries.find(_.name == Entry.Name("entities/edges.ndjson")).get
        def edge(target: Id[Record], kind: Edge.Kind): PlanMerge.Entry = PlanMerge.Entry(
          definition.name,
          result(
            codec.stamped(
              definition,
              Text.payload(
                writeToString(LibraryLine.Resolved(srcUid = foreign.uid, dstUid = target, KindWord.of(kind)))
              ),
              Bundle.File.Lines(1)
            )
          )
        )
        val asked = request(work)
          .modify(_.entries)
          .using(_ ++ Vector(edge(peer.uid, Edge.Kind.Challenges), edge(local.uid, Edge.Kind.Cites)))
        val before = result(home.sources.edges(local.citekey)) -> entries(work)
        val planned = result(planner(home).plan(asked)(using readGrant))
        assertEquals(planned.problems, Vector.empty)
        assertEquals(
          planned.rows.find(_.line.kind == Kind.Source).map(_.decision),
          Some(BundlePlan.Decision.FastForward)
        )
        val resolved = planned.merge.entries
          .filter(_.name == definition.name)
          .map(row => readFromString[LibraryLine.Resolved](Text.raw(row.payload)))
        assertEquals(
          resolved.map(row => (row.srcUid, row.dstUid, row.kind)).toSet,
          Set(
            (local.uid, peer.uid, KindWord.of(Edge.Kind.References)),
            (local.uid, peer.uid, KindWord.of(Edge.Kind.Challenges))
          )
        )
        val parked = planned.merge.entries
          .filter(_.name == Entry.Name("entities/unresolved-edges.ndjson"))
          .map(row => readFromString[LibraryLine.Unresolved](Text.raw(row.payload)))
        assertEquals(parked.map(_.dst), Vector(Edge.Name("missing2000_work")))
        assertEquals(planned.merge.effects.tally.count(_ == PlanMerge.Count.SelfLoopsDropped), 1)
        val reversed = result(planner(home).plan(asked.modify(_.entries).using(_.reverse))(using readGrant))
        assertEquals(reversed.hash, planned.hash)
        assertEquals(reversed.merge.entries, planned.merge.entries)
        assertEquals(
          planned.merge.information.map(Text.message),
          Vector("edge cites from a source to itself (both ends merged into one) — left out")
        )
        assertEquals(result(home.sources.edges(local.citekey)) -> entries(work), before)
      }
    }

    test(s"$label: an edge to a source neither here nor in the bundle is left out and said in the notes") {
      fixture(twin) { home =>
        val work = MemoryWorld(SharedMemory(), 77L)
        val foreign = insert(work, Citekey("zzwork1995_walls"), put)
        val definition = home.exchange.entries.find(_.name == Entry.Name("entities/edges.ndjson")).get
        val absent = Id.of[Record](new UUID(0L, 999L))
        val edge = PlanMerge.Entry(
          definition.name,
          result(
            codec.stamped(
              definition,
              Text.payload(
                writeToString(
                  LibraryLine.Resolved(srcUid = foreign.uid, dstUid = absent, KindWord.of(Edge.Kind.Cites))
                )
              ),
              Bundle.File.Lines(1)
            )
          )
        )
        val planned = result(planner(home).plan(request(work).modify(_.entries).using(_ :+ edge))(using readGrant))
        assertEquals(planned.problems, Vector.empty)
        val notes = planned.merge.notes.map(Text.message)
        assert(
          notes.exists(note =>
            note.startsWith("edge cites from ") &&
              note.endsWith(
                s"to record ${absent.toString} is left out, as that source is neither here nor in the bundle"
              )
          ),
          notes.toString
        )
      }
    }

    test(s"$label: file planning streams native exports through temporary storage without publishing or writes") {
      fixture(twin) { home =>
        val work = MemoryWorld(SharedMemory(), 77L)
        val left = insert(home, Citekey("zzhome1995_walls"), put)
        val right = insert(work, Citekey("zzwork1995_walls"), put)
        result(
          Files
            .temporary(Location.Scratch) {
              val files = summon[Files]
              val registry =
                Registry.from(Vector(LibraryProtocol.contribution)).fold(problem => fail(problem.toString), identity)
              val origins =
                OriginService.InMemory(Some(Origin(right.origin, None, Record.Time.lift.carried(right.updated))))
              val source = ContributedBundles(
                registry,
                Vector(work.exchange),
                origins,
                Schema.Version("116"),
                codec,
                Bundle.PageSize(1)
              )
              val archives = StoredBundles(
                files,
                source,
                Bundle.Settings(
                  Root("bundles"),
                  Duration.ofDays(1),
                  Bundle.PageSize(1),
                  Bundle.Chunk(4096),
                  upload = Bundle.Bytes(10485760L),
                  record = Bundle.Bytes(1048576L),
                  manifest = Bundle.Bytes(1048576L)
                ),
                Schema.Version("116"),
                codec,
                Samples.site.clock
              )
              val bytes = Vector.newBuilder[Byte]
              val output = new Bundle.Output:
                def write(part: Bundle.Part): Either[Problems, Unit] =
                  bytes ++= Bundle.Part.vector(part)
                  Right(())
              val _ = result(archives.write(Bundle.Scope(None), output))
              val archive = bytes.result()
              val captured = snapshots(home)
              val service = twin match
                case Twin.Memory   => MergePlans.InMemory(home.planner(captured), captured, archives)
                case Twin.Database => MergePlans(home.planner(captured), captured, archives)
              val before = entries(home) -> entries(work)
              val first = result(
                service.planFile(Input(archive), MergePlans.Resolutions(Vector.empty, None), settings)(using readGrant)
              )
              val second = result(
                service.planFile(Input(archive), MergePlans.Resolutions(Vector.empty, None), settings)(using readGrant)
              )
              assertEquals(first.hash, second.hash)
              assertEquals(first.problems, Vector.empty)
              assert(first.merge.folds.exists(fold => fold.from == right.uid && fold.to == left.uid))
              assertEquals(entries(home) -> entries(work), before)
              assert(
                service
                  .planFile(Input(Vector.empty), MergePlans.Resolutions(Vector.empty, None), settings)(using readGrant)
                  .isLeft
              )
              assertEquals(entries(home) -> entries(work), before)
              Right(())
            }
            .flatten
        )
      }
    }

    test(s"$label: an alias-only input localizes its target through remembered identity") {
      fixture(twin) { home =>
        val work = MemoryWorld(SharedMemory(), 77L)
        val left = insert(home, Citekey("zzhome1995_walls"), put)
        val right = insert(work, Citekey("zzformer1995_walls"), put)
        val _ = result(
          work.sources.rename(citekey = right.citekey, Citekey("zzwork1995_walls"), Samples.bare.creator)(using
            writeGrant
          )
        )
        val asked = request(work).modify(_.entries).using(_.filter(_.name == Entry.Name("entities/aliases.ndjson")))
        val before = entries(home) -> entries(work)
        val plan = result(planner(home, redirects = Map(right.uid -> left.uid)).plan(asked)(using readGrant))
        assertEquals(plan.rows, Vector.empty)
        assertEquals(plan.problems, Vector.empty)
        val aliases = plan.merge.entries.map(row => readFromString[LibraryLine.Alias](Text.raw(row.payload)))
        assertEquals(aliases.map(_.sourceUid), Vector(left.uid))
        assertEquals(aliases.map(_.alias), Vector(right.citekey))
        assertEquals(entries(home) -> entries(work), before)
      }
    }

    test(s"$label: a known source keeps an incoming rename and its finding prefix when that side is taken") {
      fixture(twin) { home =>
        val left = insert(home, Citekey("zzhome1995_walls"), put)
        val work = MemoryWorld(SharedMemory(), 77L, Some(left.uid))
        val right = insert(work, Citekey("zzwork1995_history"), put)
        assertEquals(right.uid, left.uid)
        val service = planner(home)
        val asked = request(work)
        val open = result(service.plan(asked)(using readGrant))
        val issue = open.issues.issues.find(_.issue.kind == PlanQuestions.Kind.ChangedBothSides).get.issue
        val answered = asked
          .modify(_.answers)
          .setTo(
            Vector(
              PlanQuestions.Answer(issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None), None)
            )
          )
        val before = entries(home) -> entries(work)
        val plan = result(service.plan(answered)(using readGrant))
        val source = plan.rows.find(_.line.kind == Kind.Source).get.line
        assertEquals(readFromString[SourceLine](Text.raw(source.payload)).citekey, right.citekey)
        val finding = plan.rows.find(_.line.kind == Kind.Finding).get.line
        assertEquals(Finding.Id.source(readFromString[FindingLine](Text.raw(finding.payload)).id), Some(right.citekey))
        assertEquals(entries(home) -> entries(work), before)
      }
    }

    test(s"$label: native source and owned finding folds keep payload references and leave both stores unchanged") {
      fixture(twin) { home =>
        val work = MemoryWorld(SharedMemory(), 77L)
        val left = insert(home, Citekey("zzhome1995_walls"), put)
        val right = insert(
          work,
          Citekey("zzwork1995_walls"),
          put.modify(_.summary).setTo(Some(Source.Summary("From the bundle")))
        )
        val _ = result(
          work.sources.rename(citekey = right.citekey, Citekey("zzwork1995_history"), Samples.bare.creator)(using
            writeGrant
          )
        )
        val before = entries(home) -> entries(work)
        val service = planner(home)
        val asked = request(work)
        val plan = result(service.plan(asked)(using readGrant))
        val run = result(home.exchange.materialized(asked, result(home.exchange.detached(asked))))
        assertEquals(plan.wanted.sketches, Set.empty)
        assertEquals(run.fragments.values.toVector.flatten, Vector(Diff3.Text("Walls stood beside the river.")))
        val paired = plan.fates(right.uid) match
          case SourceFate.Auto(pair)                                                               => pair
          case SourceFate.Same(_, _) | SourceFate.Gate(_, _) | SourceFate.Deleted | SourceFate.New =>
            fail("automatic source pair")
        assertEquals(paired.leftSide.map(_.label), Some(PlanRelabels.Label.lift.carried(left.citekey)))
        assertEquals(paired.rightSide.map(_.label), Some(PlanRelabels.Label("zzwork1995_history")))
        assertEquals(paired.score, Some(MatchWeights.Weight(26d)))
        assertEquals(
          paired.rationale,
          Vector(
            PlanQuestions.Text("DOI equal (strong key)"),
            PlanQuestions.Text("title the same (+9)"),
            PlanQuestions.Text("authors the same (+6)"),
            PlanQuestions.Text("year the same (+3)"),
            PlanQuestions.Text("the same OCR body (+8)")
          )
        )
        assertEquals(plan.problems, Vector.empty)
        assertEquals(
          plan.merge.folds.map(_.from).toSet,
          (Vector(right.uid) ++ result(work.sources.findings(right.citekey)).map(_.uid)).toSet
        )
        val source = plan.rows.find(_.line.kind == Kind.Source).getOrElse(fail("source row"))
        val sourcePayload = readFromString[SourceLine](Text.raw(source.line.payload))
        assertEquals(sourcePayload.uid, left.uid)
        assertEquals(sourcePayload.citekey, left.citekey)
        assertEquals(sourcePayload.summary, Some(Source.Summary("From the bundle")))
        val finding = plan.rows.find(_.line.kind == Kind.Finding).getOrElse(fail("finding row"))
        val payload = readFromString[FindingLine](Text.raw(finding.line.payload))
        assertEquals(payload.sourceUid, left.uid)
        assertEquals(payload.uid, result(home.sources.findings(left.citekey)).head.uid)
        assertEquals(finding.line.source, Some(payload.sourceUid))
        val aliases = plan.merge.entries
          .filter(_.name == Entry.Name("entities/aliases.ndjson"))
          .map(entry => readFromString[LibraryLine.Alias](Text.raw(entry.payload)))
        assertEquals(aliases.map(_.sourceUid), Vector(left.uid, left.uid))
        assertEquals(aliases.map(_.alias), Vector(right.citekey, Citekey("zzwork1995_history")))
        assertEquals(result(service.plan(asked)(using readGrant)).hash, plan.hash)
        assertEquals(entries(home) -> entries(work), before)
      }
    }

    test(s"$label: new findings become inserts when their source folds") {
      fixture(twin) { home =>
        val work = MemoryWorld(SharedMemory(), 77L)
        val left = insert(home, Citekey("zzhome1995_walls"), put)
        val added = Finding.Input(
          Finding.Claim("Merchants carried copper across the sea"),
          None,
          None,
          None,
          None,
          Vector.empty,
          None,
          None
        )
        val _ = insert(work, Citekey("zzwork1995_walls"), put.modify(_.findings).using(_ :+ added))
        val before = entries(home) -> entries(work)
        val asked = request(work)
        val plan = result(planner(home).plan(asked)(using readGrant))
        val child = plan.rows
          .filter(_.line.kind == Kind.Finding)
          .find(row => readFromString[FindingLine](Text.raw(row.line.payload)).claim == added.claim)
          .get
        assertEquals(child.decision, BundlePlan.Decision.Insert)
        assertEquals(readFromString[FindingLine](Text.raw(child.line.payload)).sourceUid, left.uid)
        assertEquals(plan.problems, Vector.empty)
        assertEquals(entries(home) -> entries(work), before)
      }
    }

    test(s"$label: an unrelated source's finding keeps its identity and gets a free local label") {
      fixture(twin) { home =>
        val work = MemoryWorld(SharedMemory(), 77L)
        val left = insert(home, Citekey("zzhome1995_walls"), put)
        val local = result(home.sources.findings(left.citekey)).head.id
        assertEquals(local, Finding.Id("zzhome1995_walls#0"))
        val _ = insert(
          work,
          Citekey("zzunknown2000_trade"),
          put
            .modify(_.doi)
            .setTo(None)
            .modify(_.title)
            .setTo(Source.Title("Trade in the late republic"))
            .modify(_.authors)
            .setTo(Vector(Source.Author("Other, Writer")))
            .modify(_.year)
            .setTo(Some(Year(30L)))
            .modify(_.body)
            .setTo(None)
        )
        val definition = LibraryProtocol.contribution.carried.find(_.record.contains(Kind.Finding)).get
        val asked = request(work)
          .modify(_.entries)
          .using(_.map { entry =>
            if entry.name != Kind.Finding.entry then entry
            else
              val row = readFromString[FindingLine](Text.raw(entry.payload)).modify(_.id).setTo(local)
              entry
                .modify(_.payload)
                .setTo(result(codec.stamped(definition, Text.payload(writeToString(row)), Bundle.File.Lines(1))))
          })
        val before = entries(home) -> entries(work)
        val service = planner(home)
        val plan = result(service.plan(asked)(using readGrant))
        val child = plan.rows.find(_.line.kind == Kind.Finding).get
        val incoming =
          readFromString[FindingLine](Text.raw(asked.entries.find(_.name == Kind.Finding.entry).get.payload))
        assertEquals(child.line.foreign, incoming.uid)
        assertEquals(child.line.uid, incoming.uid)
        assertEquals(child.decision, BundlePlan.Decision.Insert)
        assertEquals(readFromString[FindingLine](Text.raw(child.line.payload)).id, Finding.Id("zzhome1995_walls#1"))
        assertEquals(
          plan.merge.requirements,
          Vector(
            PlanMerge.Requirement.Renumber(
              Kind.Finding,
              from = PlanRelabels.Label("zzhome1995_walls#0"),
              to = PlanRelabels.Label("zzhome1995_walls#1")
            )
          )
        )
        assertEquals(plan.problems, Vector.empty)
        assertEquals(result(service.plan(asked)(using readGrant)).hash, plan.hash)
        assertEquals(entries(home) -> entries(work), before)
      }
    }

    test(s"$label: a score gate exposes its near finding question and explicit both removes that branch") {
      fixture(twin) { home =>
        val work = MemoryWorld(SharedMemory(), 77L)
        val plain = put
          .modify(_.doi)
          .setTo(None)
          .modify(_.findings)
          .using(_.map(_.modify(_.period).setTo(Samples.lateBronze)))
        val _ = insert(home, Citekey("zzhome1995_walls"), plain)
        val _ = insert(
          work,
          Citekey("zzwork2024_walls"),
          plain
            .modify(_.year)
            .setTo(Some(Year(2024L)))
            .modify(_.findings)
            .setTo(
              Vector(
                Finding.Input(
                  Finding.Claim("The walls stood beside the great river"),
                  None,
                  None,
                  Samples.lateBronze,
                  None,
                  Vector.empty,
                  None,
                  None
                )
              )
            )
        )
        val service = planner(home)
        val asked = request(work)
        val first = result(service.plan(asked)(using readGrant))
        val gate = first.issues.issues.find(_.issue.kind == PlanQuestions.Kind.SameWork).getOrElse(fail("gate"))
        val near =
          first.issues.issues.find(_.issue.kind == PlanQuestions.Kind.FindingNearDuplicate).getOrElse(fail("near"))
        assertEquals(near.condition, Some(PlanQuestions.Condition(gate.issue.id, PlanQuestions.Alternative.Map)))
        val both = asked
          .modify(_.answers)
          .setTo(
            Vector(
              PlanQuestions.Answer(gate.issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.Both, None), None)
            )
          )
        val separate = result(service.plan(both)(using readGrant))
        assert(!separate.issues.issues.exists(_.issue.id == near.issue.id))
        assertEquals(separate.merge.folds, Vector.empty)
        val mapped = asked
          .modify(_.answers)
          .setTo(
            Vector(
              PlanQuestions.Answer(
                gate.issue.id,
                PlanQuestions.Choice(PlanQuestions.Alternative.Map, gate.issue.left.map(_.label)),
                None
              ),
              PlanQuestions.Answer(near.issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.Merge, None), None)
            )
          )
        val joined = result(service.plan(mapped)(using readGrant))
        assertEquals(joined.issues.errors, Vector.empty)
        assertEquals(joined.merge.folds.size, 2)
        assert(joined.issues.issues.forall(_.condition.isEmpty))
        assert(joined.issues.issues.forall(issue => first.issues.issues.exists(_.issue.id == issue.issue.id)))
      }
    }

    test(s"$label: an incoming citekey owned by another source stays with that owner after a strong fold") {
      fixture(twin) { home =>
        val work = MemoryWorld(SharedMemory(), 77L)
        val left = insert(home, Citekey("zzhome1995_walls"), put)
        val taken = Citekey("zztaken1995_port")
        val _ = insert(
          home,
          taken,
          put
            .modify(_.doi)
            .setTo(Some(Source.Doi("10.9/port")))
            .modify(_.title)
            .setTo(Source.Title("A distant harbour"))
        )
        val _ = insert(work, taken, put)
        val plan = result(planner(home).plan(request(work))(using readGrant))
        assertEquals(plan.rows.find(_.line.kind == Kind.Source).map(_.line.uid), Some(left.uid))
        assert(!plan.merge.entries.exists(_.name == Entry.Name("entities/aliases.ndjson")))
        assertEquals(
          plan.merge.information.map(_.toString),
          Vector(
            "source zztaken1995_port: merged into zzhome1995_walls, its citekey stays with zztaken1995_port here (not kept as an old citekey)"
          )
        )
      }
    }

    test(s"$label: unresolved citation text is retained while its source UID is localized") {
      fixture(twin) { home =>
        val work = MemoryWorld(SharedMemory(), 77L)
        val left = insert(home, Citekey("zzhome1995_walls"), put)
        val right = insert(work, Citekey("zzwork1995_walls"), put)
        val name = Entry.Name("entities/unresolved-edges.ndjson")
        val unresolved =
          LibraryLine.Unresolved(right.uid, Edge.Name.lift.carried(right.citekey), KindWord.of(Edge.Kind.Cites))
        val carried = PlanMerge.Entry(name, Text.payload(writeToString(unresolved)))
        val asked = request(work).modify(_.entries).using(_ :+ carried)
        val plan = result(planner(home).plan(asked)(using readGrant))
        val entry = plan.merge.entries.find(_.name == name).getOrElse(fail("unresolved entry"))
        val found = readFromString[LibraryLine.Unresolved](Text.raw(entry.payload))
        assertEquals(found.srcUid, left.uid)
        assertEquals(found.dst, unresolved.dst)
      }
    }

    test(s"$label: an alias conflict kept here removes only the offered alias") {
      fixture(twin) { home =>
        val work = MemoryWorld(SharedMemory(), 77L)
        val old = Citekey("zzold1995_walls")
        val _ = insert(home, old, put)
        val _ = result(
          home.sources.rename(citekey = old, Citekey("zzhome1995_walls"), Samples.bare.creator)(using writeGrant)
        )
        val right = insert(
          work,
          old,
          put
            .modify(_.doi)
            .setTo(Some(Source.Doi("10.9/another")))
            .modify(_.title)
            .setTo(Source.Title("A distant harbour"))
            .modify(_.authors)
            .setTo(Vector.empty)
            .modify(_.year)
            .setTo(None)
            .modify(_.body)
            .setTo(None)
        )
        val _ = result(
          work.sources.rename(citekey = old, Citekey("zzwork1995_harbour"), Samples.bare.creator)(using writeGrant)
        )
        val asked = request(work)
        val service = planner(home)
        val first = result(service.plan(asked)(using readGrant))
        val issue =
          first.issues.issues.find(_.issue.kind == PlanQuestions.Kind.AliasConflict).getOrElse(fail("alias issue"))
        val resolved = asked
          .modify(_.answers)
          .setTo(
            Vector(
              PlanQuestions.Answer(issue.issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.KeepLeft, None), None)
            )
          )
        val kept = result(service.plan(resolved)(using readGrant))
        assertEquals(kept.issues.errors, Vector.empty)
        assert(!kept.merge.entries.exists(_.name == Entry.Name("entities/aliases.ndjson")))
        assertEquals(kept.skippedAliases, Set(PlanRelabels.Label.lift.carried(old)))
        assertEquals(
          kept.preview
            .filter(_.name == Entry.Name("entities/aliases.ndjson"))
            .map(entry => readFromString[LibraryLine.Alias](Text.raw(entry.payload)).alias),
          Vector(old)
        )
        assert(kept.rows.exists(_.line.foreign == right.uid))
        assertEquals(result(home.sources.current(old)), Some(Citekey("zzhome1995_walls")))
      }
    }

    test(s"$label: native capture joins an ambient write and the outer refusal rolls it back") {
      fixture(twin) { home =>
        val work = MemoryWorld(SharedMemory(), 77L)
        val key = Citekey("zzwork1995_walls")
        val _ = insert(work, key, put)
        val asked = request(work)
        val service = planner(home)
        val before = entries(home)
        val aborted = home.shared.atomically {
          for
            _ <- home.sources.put(key, put, Samples.bare.creator)(using writeGrant)
            plan <- service.plan(asked)(using readGrant)
            _ = assertEquals(plan.merge.folds.size, 2)
            rejected <- Left(refused)
          yield rejected
        }
        assertEquals(aborted, Left(refused))
        assertEquals(entries(home), before)
      }
    }

    test(s"$label: a dropped old citekey stays out until a newer alias is offered") {
      fixture(twin) { home =>
        val work = MemoryWorld(SharedMemory(), 77L)
        val former = Citekey("zzformer1995_walls")
        val _ = insert(home, Citekey("zzhome1995_walls"), put)
        val _ = insert(work, former, put)
        val _ = result(
          work.sources.rename(citekey = former, Citekey("zzwork1995_walls"), Samples.bare.creator)(using writeGrant)
        )
        val at = Bundle.Time.now(Samples.site.clock)
        val service = planner(home, Map(PlanRelabels.Label.lift.carried(former) -> at))
        val plan = result(service.plan(request(work))(using readGrant))
        val aliases = plan.merge.entries
          .filter(_.name == Entry.Name("entities/aliases.ndjson"))
          .map(entry => readFromString[LibraryLine.Alias](Text.raw(entry.payload)))
        assertEquals(aliases.map(_.alias), Vector(Citekey("zzwork1995_walls")))
        assertEquals(plan.skippedAliases, Set(PlanRelabels.Label.lift.carried(former)))
        assert(
          plan.preview
            .filter(_.name == Entry.Name("entities/aliases.ndjson"))
            .exists(entry => readFromString[LibraryLine.Alias](Text.raw(entry.payload)).alias == former)
        )
        assertEquals(plan.merge.notes.size, 1)
        assert(plan.issues.issues.forall(_.issue.kind != PlanQuestions.Kind.AliasConflict))
        val earlier = Bundle.Time.now(Clock.fixed(Samples.site.clock.instant().minusSeconds(1L), ZoneOffset.UTC))
        val newer = planner(home, Map(PlanRelabels.Label.lift.carried(former) -> earlier))
        val offered = result(newer.plan(request(work))(using readGrant)).merge.entries
          .filter(_.name == Entry.Name("entities/aliases.ndjson"))
          .map(entry => readFromString[LibraryLine.Alias](Text.raw(entry.payload)))
        assert(offered.exists(_.alias == former))
      }
    }

    test(s"$label: either side of a collision receives a verified fresh citekey and replay has the same result") {
      fixture(twin) { home =>
        val work = MemoryWorld(SharedMemory(), 77L)
        val key = Citekey("zzsame1995_walls")
        val left = insert(home, key, put)
        val right = insert(
          work,
          key,
          put
            .modify(_.doi)
            .setTo(Some(Source.Doi("10.9/elsewhere")))
            .modify(_.title)
            .setTo(Source.Title("A distant harbour"))
            .modify(_.authors)
            .setTo(Vector.empty)
            .modify(_.year)
            .setTo(None)
            .modify(_.body)
            .setTo(None)
        )
        val asked = request(work)
        val service = planner(home)
        val first = result(service.plan(asked)(using readGrant))
        val collision = first.issues.issues
          .find(_.issue.kind == PlanQuestions.Kind.CitekeyCollision)
          .getOrElse(fail("collision"))
        val fresh = PlanRelabels.Label("zzfresh1995_walls")
        Vector(PlanQuestions.Alternative.RenameLeft, PlanQuestions.Alternative.RenameRight).foreach { alternative =>
          val resolved = asked
            .modify(_.answers)
            .setTo(
              Vector(PlanQuestions.Answer(collision.issue.id, PlanQuestions.Choice(alternative, Some(fresh)), None))
            )
          val planned = result(service.plan(resolved)(using readGrant))
          val actor = if alternative == PlanQuestions.Alternative.RenameLeft then left.uid else right.uid
          assertEquals(planned.issues.errors, Vector.empty)
          assertEquals(planned.merge.renames.map(_.uid), Vector(actor))
          assertEquals(planned.merge.renames.map(_.to), Vector(fresh))
          val source = planned.rows.find(_.line.kind == Kind.Source).getOrElse(fail("source"))
          val target = if alternative == PlanQuestions.Alternative.RenameRight then
            Citekey.lift.parsed(fresh).toOption.get
          else key
          assertEquals(readFromString[SourceLine](Text.raw(source.line.payload)).citekey, target)
          assertEquals(
            result(service.plan(resolved.modify(_.entries).using(_.reverse))(using readGrant)).hash,
            planned.hash
          )
        }
        val invalid = asked
          .modify(_.answers)
          .setTo(
            Vector(
              PlanQuestions.Answer(
                collision.issue.id,
                PlanQuestions.Choice(PlanQuestions.Alternative.RenameRight, Some(PlanRelabels.Label.lift.carried(key))),
                None
              )
            )
          )
        assert(result(service.plan(invalid)(using readGrant)).issues.errors.nonEmpty)
      }
    }
  }

  private object Text extends Newtype[String, Pure]:
    def message(value: PlanQuestions.Text): String = unwrap(lift.carried(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def bytes(value: Body.Text): Vector[Byte] =
      unwrap(lift.carried(value)).getBytes(UTF_8).toVector

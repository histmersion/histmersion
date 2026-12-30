package com.histmersion
package server

import config.data.MergeConfig
import domain.automation.data.{AutomationExchange, AutomationImports, AutomationProtocol, AutomationReferences}
import domain.automation.goals.{GoalService, PostgresGoalRepository, StoredGoal}
import domain.automation.stored.{GoalLine, GoalWatch, QueueLine}
import domain.automation.subjects.{Goal, OpenWork, Subject}
import domain.automation.worklists.{MergeFollowUps, PostgresQueueRepository, QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import server.data.{IdentityContribution, IdentityProtocol}
import util.data.backup.Backup
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundlePlan,
  Carried,
  Diff3,
  Entry,
  ImportBindings,
  Kind,
  ManifestEncoding,
  MergePlanner,
  MergeRule,
  PlanMerge,
  PlanQuestions,
  PlanRelabels,
  Span
}
import util.data.registry.Registry
import util.database.{DatabaseProblem, Instance, Schema, SharedMemory, SharedState, SharedTransactor, TestDatabase}
import util.identity.{IdentityExchange, Origin, PostgresIdentityExchange, Record}
import util.identity.stored.TombstoneLine
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}

import scala.util.Random

final class AutomationContributionSuite extends FunSuite:
  private enum Twin(val label: String):
    case Memory extends Twin("memory")
    case Postgres extends Twin("postgres")

  final private case class World(
      goals: GoalService,
      queue: QueueService,
      identity: IdentityExchange,
      shared: SharedTransactor,
      site: Carried.Site,
      moment: AtomicReference[Instant],
      planning: Option[SharedState[Unit]]
  ):
    def exchange: AutomationExchange = AutomationExchange(
      goals,
      queue,
      new AutomationReferences:
        def uids(kind: Goal.Link.Kind, refs: Set[Subject]): Either[Problems, Map[Subject, Id[Record]]] =
          kind match
            case Goal.Link.Kind.QueueItem =>
              queue.snapshot.map(items =>
                refs.toVector
                  .flatMap(ref =>
                    items
                      .find(row => QueueItem.Id.fromReference(QueueItem.Text.lift.carried(ref)).contains(row.id))
                      .map(row => ref -> row.mark.uid)
                  )
                  .toMap
              )
            case Goal.Link.Kind.Source | Goal.Link.Kind.Article | Goal.Link.Kind.Query => Right(Map.empty)
      ,
      shared,
      BundleEncoding.withManifests(ManifestEncoding())
    )

  private def withWorld[A](twin: Twin, start: Long = 0L)(use: World => A): A =
    val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
    val clock = new Clock:
      def instant(): Instant = moment.get()
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    val sequence = AtomicLong(start)
    val ids = new IdSource:
      def next[E](): Id[E] =
        Id.v7[E](clock.instant().plusMillis(sequence.incrementAndGet()), Id.Random(high = 1L, low = 2L))
    val site = Carried.Site(clock, ids, Id.of[Origin](UUID(1L, start + 1L)))
    twin match
      case Twin.Memory =>
        val shared = SharedMemory()
        val identity = IdentityExchange.InMemory(shared.cell(IdentityExchange.State.empty))
        use(
          World(
            GoalService.InMemory(shared.cell(GoalService.State.empty), identity, site),
            QueueService.InMemory(shared.cell(Vector.empty), site),
            identity,
            shared,
            site,
            moment,
            Some(shared.cell(()))
          )
        )
      case Twin.Postgres =>
        TestDatabase.scratch("m8_automation_exchange", collation = TestDatabase.Collation.Linguistic) { settings =>
          TestDatabase.opened(settings, Instance.Holder("automation-exchange")) { database =>
            val _ = value(database.migrate())
            use(
              World(
                GoalService(database.transactor, PostgresGoalRepository()),
                QueueService(database.transactor, PostgresQueueRepository(), site),
                IdentityExchange(database.transactor, PostgresIdentityExchange()),
                database.transactor,
                site,
                moment,
                None
              )
            )
          }
        }

  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)
  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private val internal = Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))
  private val rest = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))

  private def goal(world: World, slug: Goal.Slug, title: Goal.Title): StoredGoal =
    val mark = world.site.fresh(internal)
    StoredGoal(
      Goal(slug, title, Goal.Status.Planned),
      mark,
      mark.updated,
      None,
      Vector.empty,
      Vector.empty,
      None,
      None,
      None,
      None,
      None,
      Vector.empty,
      Vector.empty
    )

  private def add(world: World, list: QueueItem.List, text: QueueItem.Text): QueueItem =
    value(world.queue.add(QueueItem.Add(list, text, Some(QueueItem.Topic("oracle")), None))(using rest))

  private def rows(carried: Carried, entry: Entry.Name, scope: Bundle.Scope): Vector[Bundle.Row] =
    val out = Vector.newBuilder[Bundle.Row]
    var cursor = Option.empty[Bundle.Cursor]
    var done = false
    while !done do
      val page = value(carried.page(entry, scope, cursor, Bundle.PageSize(2)))
      out ++= page.rows
      cursor = page.next
      done = cursor.isEmpty
    out.result()

  private def expected(entry: Entry.Name, since: Boolean): Vector[String] =
    val blocks =
      OracleAnswer.blocks(DataOracle.resource("data/bundle.txt")).filter(_.name.startsWith(entry.toString + " ("))
    blocks(if since then 1 else 0).answer.linesIterator.filter(_.startsWith("{")).toVector

  private def normalized(document: String, names: Map[String, String]): String =
    OracleAnswer(names).of(200, document).replaceAll("[0-9a-f]{64}", "DIGEST")

  private def asMasterWroteIt(document: String): String =
    readFromString[Json](document)(using jsonValueCodec) match
      case Json.Obj(fields) =>
        writeToString[Json](Json.Obj(JsonObject(fields.fields.filterNot(_._1 == "assignment"))))(using jsonValueCodec)
      case _ => document

  private def carried(world: World): Vector[PlanMerge.Entry] =
    carried(world.exchange) ++ carried(IdentityContribution(world.identity, codec))

  private def carried(exchange: Carried): Vector[PlanMerge.Entry] = exchange.entries.flatMap(entry =>
    rows(exchange, entry.name, Bundle.Scope(None)).map(row =>
      PlanMerge.Entry(entry.name, value(codec.stamped(entry, row.payload, Bundle.File.Lines(1))))
    )
  )

  private def request(work: World): MergePlanner.Request = MergePlanner.Request(
    Bundle.Manifest(
      Bundle.Format.current,
      Bundle.Version.current,
      Schema.Version("116"),
      Id.of[Bundle](UUID(0L, 77L)),
      Bundle.Instance(work.site.origin, Some(Origin.Label("work"))),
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
    carried(work),
    Vector.empty,
    None,
    MergeConfig
      .read(
        ConfigFactory
          .parseResources("reference.conf")
          .getConfig("histmersion.merge")
          .resolve()
          .atPath("histmersion.merge")
      )
      .fold(error => fail(error.toString), identity)
  )

  private def registry: Registry = Registry
    .from(Vector(AutomationProtocol.contribution, IdentityProtocol.contribution))
    .fold(error => fail(error.toString), identity)

  private def applied(home: World, result: MergePlanner.Result): Either[Problems, Unit] =
    val blobs = new ImportBindings.Blobs:
      def texts(digests: Set[Bundle.Digest]): Either[Problems, Map[Bundle.Digest, Diff3.Text]] =
        val _ = digests
        Right(Map.empty)
      def describe(digest: Bundle.Digest): Either[Problems, Bundle.Blob] =
        Left(NonEmptyVector.one(Bundle.Refused.MissingBlob(digest)))
      def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
        val _ = work
        Left(NonEmptyVector.one(Bundle.Refused.MissingBlob(blob.sha256)))
    val writer = AutomationImports.Writer(home.goals, home.queue, home.identity)
    val steps = registry.importSteps.filter(_.owner == AutomationProtocol.contribution.owner)
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    home.shared.atomically {
      given WriteTx = new WriteTx {}
      AutomationImports.Preparation(home.goals, home.queue, home.site).prepare(result, internal, blobs).flatMap { batch =>
        steps.foldLeft[Either[Problems, Unit]](Right(())) { (done, step) =>
          done.flatMap(_ => writer.write(batch, step, internal, blobs))
        }
      }
    }

  private def planner(home: World, ledger: Map[Id[Record], MergePlanner.LedgerEntry] = Map.empty): MergePlanner =
    val foundation = new MergeRule.Set.Foundation:
      def detached: Either[Problems, MergeRule.Set.Base] = home.identity
        .snapshot(None)
        .map(state =>
          MergeRule.Set.Base(
            Bundle.Instance(home.site.origin, Some(Origin.Label("home"))),
            state.redirects.map(row => row.retired -> row.current).toMap,
            ledger,
            state.tombstones.map(_.record).toSet,
            Set.empty,
            Map.empty,
            Vector.empty
          )
        )
    val snapshots = value(
      MergeRule.Set.of(registry, Vector(home.exchange, IdentityContribution(home.identity, codec)), foundation)
    )
    home.planning match
      case Some(state) => MergePlanner.InMemory(state, snapshots)
      case None        => MergePlanner(home.shared, snapshots)

  private def readGrant: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)

  Twin.values.foreach { twin =>
    test(s"${twin.label}: incoming worklist timestamp spelling retains its captured revision") {
      withWorld(twin) { home =>
        withWorld(Twin.Memory, 1000L) { work =>
          val _ = add(work, QueueItem.List.Tasks, QueueItem.Text("inspect walls"))
          val original = request(work)
          val entry = AutomationProtocol.contribution.carried.find(_.name == Kind.QueueItem.entry).get
          val incoming = original.entries.map { row =>
            if row.name != entry.name then row
            else
              val payload =
                Text.payload(Text.raw(row.payload).replace("2026-01-02T03:04:05Z", "2026-01-02T03:04:05.000000Z"))
              PlanMerge.Entry(entry.name, value(codec.stamped(entry, payload, Bundle.File.Lines(1))))
          }
          val expected = readFromString[QueueLine](Text.raw(incoming.head.payload)).rev.get
          val result = value(planner(home).plan(original.modify(_.entries).setTo(incoming))(using readGrant))
          assertEquals(result.rows.map(_.line.foreignRev), Vector(BundlePlan.Rev.lift.carried(expected)))
        }
      }
    }

    test(s"${twin.label}: carried deletion ancestry asks before removing a goal changed here") {
      withWorld(twin) { home =>
        withWorld(Twin.Memory, 1000L) { work =>
          val original = goal(home, Goal.Slug("shared"), Goal.Title("Shared goal"))
          value(home.goals.put(original, None)(using internal))
          val incoming = original.modify(_.mark.origin).setTo(work.site.origin)
          value(work.goals.put(incoming, None)(using internal))
          val raw = carried(home).find(_.name == Kind.Goal.entry).get
          val revision = readFromString[GoalLine](Text.raw(raw.payload)).rev.get
          val ledger = Map(
            original.mark.uid -> MergePlanner.LedgerEntry(
              original.mark.uid,
              BundlePlan.Ledger(BundlePlan.Rev.lift.carried(revision), Some(BundlePlan.Rev.lift.carried(revision)))
            )
          )
          val _ = home.moment.updateAndGet(_.plusSeconds(1L))
          val _ = work.moment.updateAndGet(_.plusSeconds(1L))
          value(
            home.goals.put(
              original.modify(_.notes).setTo(Some(StoredGoal.Notes("Changed here"))),
              Some(original.mark.updated)
            )(using internal)
          )
          value(work.shared.atomically(work.goals.delete(incoming.mark.uid, incoming.mark.updated)(using internal)))
          val before = carried(home) -> carried(work)
          val service = planner(home, ledger)
          val asked = request(work)
          val open = value(service.plan(asked)(using readGrant))
          assertEquals(open.rows.map(_.line.presence), Vector(BundlePlan.Presence.Deleted))
          assertEquals(open.rows.map(_.line.label), Vector(PlanRelabels.Label.lift.carried(original.goal.slug)))
          assertEquals(open.merge.entries.map(_.name), Vector(IdentityProtocol.tombstones.name))
          assertEquals(
            open.merge.entries.map(entry => readFromString[TombstoneLine](Text.raw(entry.payload)).uid),
            Vector(original.mark.uid)
          )
          val issue = open.issues.issues.head.issue
          assertEquals(issue.kind, PlanQuestions.Kind.DeletedThereChangedHere)
          Vector(PlanQuestions.Alternative.KeepLeft, PlanQuestions.Alternative.KeepRight).foreach { alternative =>
            val result = value(
              service.plan(
                asked
                  .modify(_.answers)
                  .setTo(
                    Vector(
                      PlanQuestions.Answer(issue.id, PlanQuestions.Choice(alternative, None), None)
                    )
                  )
              )(using readGrant)
            )
            assertEquals(
              result.rows.map(_.decision),
              Vector(
                if alternative == PlanQuestions.Alternative.KeepRight then BundlePlan.Decision.Delete
                else BundlePlan.Decision.Kept
              )
            )
          }
          assertEquals(value(service.plan(asked)(using readGrant)).hash, open.hash)
          assertEquals(carried(home) -> carried(work), before)
        }
      }
    }

    test(s"${twin.label}: a goal's links to work-list items its bundle brings point at those items once applied") {
      withWorld(twin) { home =>
        withWorld(Twin.Memory, 1000L) { work =>
          val held = add(home, QueueItem.List.Tasks, QueueItem.Text("already here"))
          val task = add(work, QueueItem.List.Tasks, QueueItem.Text("survey the citadel"))
          val log = add(work, QueueItem.List.Log, QueueItem.Text("surveyed the lower town"))
          val linked = goal(work, Goal.Slug("citadel"), Goal.Title("Map the citadel"))
            .modify(_.links)
            .setTo(
              Vector(task, log)
                .map(item => StoredGoal.Link(Goal.Link.Kind.QueueItem, Text.subject(item.id), None, item.createdAt))
            )
          value(work.goals.put(linked, None)(using internal))
          val result = value(planner(home).plan(request(work))(using readGrant))
          assertEquals(result.problems, Vector.empty)
          value(applied(home, result))
          val items = value(home.queue.snapshot)
          def landedId(item: QueueItem): QueueItem.Id =
            items.find(_.mark.uid == item.mark.uid).getOrElse(fail(s"${item.text.toString} not imported")).id
          val landed = value(home.goals.snapshot).goals.find(_.mark.uid == linked.mark.uid).getOrElse(fail("no goal"))
          assertEquals(landed.links.map(_.ref), Vector(task, log).map(item => Text.subject(landedId(item))))
          assert(!landed.links.map(_.ref).contains(Text.subject(held.id)))
          assertEquals(landed.links.map(_.kind).distinct, Vector(Goal.Link.Kind.QueueItem))
        }
      }
    }

    test(s"${twin.label}: planning worklist labels retain the master's sixty-character prefix") {
      withWorld(twin) { home =>
        withWorld(Twin.Memory, 1000L) { work =>
          val _ = add(
            work,
            QueueItem.List.Tasks,
            QueueItem.Text("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-more")
          )
          val result = value(planner(home).plan(request(work))(using readGrant))
          assertEquals(
            result.rows.map(_.line.label),
            Vector(PlanRelabels.Label("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ01234567"))
          )
          assertEquals(
            readFromString[QueueLine](Text.raw(result.rows.head.line.payload)).text,
            QueueItem.Text("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-more")
          )
        }
      }
    }

    test(s"${twin.label}: worklist assignment uses total UID ties independently of incoming entry order") {
      withWorld(twin) { home =>
        withWorld(Twin.Memory, 1000L) { work =>
          val left = Vector(
            add(home, QueueItem.List.Tasks, QueueItem.Text("same item")),
            add(home, QueueItem.List.Tasks, QueueItem.Text("SAME ITEM"))
          )
          val right = Vector(
            add(work, QueueItem.List.Tasks, QueueItem.Text(" Same  Item ")),
            add(work, QueueItem.List.Tasks, QueueItem.Text("same ITEM"))
          )
          val service = planner(home)
          val asked = request(work)
          val expected = right.zip(left).map((right, left) => right.mark.uid -> left.mark.uid).toSet
          val original = value(service.plan(asked)(using readGrant))
          assertEquals(original.merge.folds.map(fold => fold.from -> fold.to).toSet, expected)
          val random = Random(6006L)
          (0 until 40).foreach { _ =>
            val reordered = value(service.plan(asked.modify(_.entries).using(random.shuffle(_)))(using readGrant))
            assertEquals(reordered.hash, original.hash)
            assertEquals(reordered.merge.folds, original.merge.folds)
          }
        }
      }
    }

    test(s"${twin.label}: a known goal folds its concurrent changes and conflicting old slugs stay local") {
      withWorld(twin) { home =>
        withWorld(Twin.Memory, 1000L) { work =>
          val left = goal(home, Goal.Slug("walls"), Goal.Title("Walls"))
          val occupied = goal(home, Goal.Slug("former"), Goal.Title("Another goal"))
          value(home.goals.put(left, None)(using internal))
          value(home.goals.put(occupied, None)(using internal))
          val right = goal(work, Goal.Slug("walls"), Goal.Title("Walls"))
            .modify(_.mark.uid)
            .setTo(left.mark.uid)
            .modify(_.goal.status)
            .setTo(Goal.Status.Done)
          value(work.goals.put(right, None)(using internal))
          value(
            work.goals.alias(StoredGoal.Alias(Goal.Slug("former"), right.mark.uid, right.mark.updated))(using internal)
          )
          value(
            work.goals.alias(StoredGoal.Alias(Goal.Slug("travelling"), right.mark.uid, right.mark.updated))(using
              internal
            )
          )
          val result = value(planner(home).plan(request(work))(using readGrant))
          assertEquals(result.issues.issues, Vector.empty)
          assertEquals(result.merge.folds, Vector.empty)
          assertEquals(result.rows.map(_.decision), Vector(BundlePlan.Decision.FastForward))
          val aliases = result.merge.entries.map(row => readFromString[GoalLine.Alias](Text.raw(row.payload)))
          assertEquals(aliases.map(_.alias), Vector(Goal.Slug("travelling")))
          assertEquals(
            result.merge.notes,
            Vector(PlanQuestions.Text("old goal slug former: names another goal here — the bundle's is left out"))
          )
          assertEquals(
            value(home.goals.snapshot).goals.find(_.mark.uid == left.mark.uid).map(_.goal.status),
            Some(Goal.Status.Planned)
          )
        }
      }
    }

    test(s"${twin.label}: native planning folds goals and worklists, retargets links and leaves stores unchanged") {
      withWorld(twin) { home =>
        withWorld(Twin.Memory, 1000L) { work =>
          val localItem = add(home, QueueItem.List.Tasks, QueueItem.Text("inspect walls"))
          val rightItem = add(work, QueueItem.List.Tasks, QueueItem.Text("  inspect   WALLS  "))
          val _ = add(home, QueueItem.List.Log, QueueItem.Text("inspected walls"))
          val log = add(work, QueueItem.List.Log, QueueItem.Text("inspected walls"))
          def linked(world: World, item: QueueItem, notes: StoredGoal.Notes): StoredGoal =
            goal(world, Goal.Slug("walls"), Goal.Title("Study walls"))
              .modify(_.notes)
              .setTo(Some(notes))
              .modify(_.links)
              .setTo(
                Vector(
                  StoredGoal.Link(
                    Goal.Link.Kind.QueueItem,
                    Text.subject(item.id),
                    None,
                    item.createdAt
                  )
                )
              )
          val localGoal = linked(home, localItem, StoredGoal.Notes("local"))
          val rightGoal =
            linked(work, rightItem, StoredGoal.Notes("incoming")).modify(_.goal.status).setTo(Goal.Status.Done)
          value(home.goals.put(localGoal, None)(using internal))
          value(work.goals.put(rightGoal, None)(using internal))
          val before = carried(home) -> carried(work)
          val service = planner(home)
          val asked = request(work)
          val result = value(service.plan(asked)(using readGrant))
          assertEquals(result.problems, Vector.empty)
          assertEquals(result.issues.issues, Vector.empty)
          assertEquals(
            result.merge.folds.map(fold => fold.from -> fold.to).toSet,
            Set(rightGoal.mark.uid -> localGoal.mark.uid, rightItem.mark.uid -> localItem.mark.uid)
          )
          val row = result.rows.find(_.line.kind == Kind.Goal).getOrElse(fail("goal row"))
          assertEquals(row.decision, BundlePlan.Decision.FastForward)
          val found = readFromString[GoalLine](Text.raw(row.line.payload))
          assertEquals(found.uid, localGoal.mark.uid)
          assertEquals(found.status, Goal.Status.Done.wire)
          assertEquals(found.notes, Some(StoredGoal.Notes("local\n\n### From work\n\nincoming")))
          assertEquals(found.links.toVector.flatten.map(_.refUid), Vector(Some(localItem.mark.uid)))
          assertEquals(
            result.rows.find(_.line.foreign == log.mark.uid).map(_.decision),
            Some(BundlePlan.Decision.Insert)
          )
          assertEquals(value(service.plan(asked)(using readGrant)).hash, result.hash)
          assertEquals(carried(home) -> carried(work), before)
          val refused: Either[Problems, Unit] = Left(NonEmptyVector.one(DatabaseProblem.Quiescing))
          val rolledBack = home.shared.atomically {
            for
              _ <- home.goals.put(
                localGoal.modify(_.notes).setTo(Some(StoredGoal.Notes("staged"))),
                Some(localGoal.mark.updated)
              )(using internal)
              planned <- service.plan(asked)(using readGrant)
              _ = assert(Text.raw(planned.rows.find(_.line.kind == Kind.Goal).get.line.payload).contains("staged"))
              _ <- refused
            yield ()
          }
          assertEquals(rolledBack, refused)
          assertEquals(carried(home), before._1)
        }
      }
    }

    test(s"${twin.label}: competing approved goal plans remain a stable question and accept either side") {
      withWorld(twin) { home =>
        withWorld(Twin.Memory, 1000L) { work =>
          val leftPlan = OpenWork.Plan(
            Subject("walls"),
            OpenWork.Text("inspect local walls"),
            Vector.empty,
            Vector.empty,
            Vector.empty,
            Vector.empty
          )
          val rightPlan = leftPlan.modify(_.rationale).setTo(OpenWork.Text("inspect incoming walls"))
          val left = goal(home, Goal.Slug("walls"), Goal.Title("Walls")).modify(_.plan).setTo(Some(leftPlan))
          val right = goal(work, Goal.Slug("walls"), Goal.Title("Walls")).modify(_.plan).setTo(Some(rightPlan))
          value(home.goals.put(left, None)(using internal))
          value(work.goals.put(right, None)(using internal))
          val service = planner(home)
          val asked = request(work)
          val open = value(service.plan(asked)(using readGrant))
          val issue = open.issues.issues.head.issue
          assertEquals(issue.kind, PlanQuestions.Kind.GoalPlanDiffers)
          assertEquals(issue.options, Vector(PlanQuestions.Alternative.KeepLeft, PlanQuestions.Alternative.KeepRight))
          assertEquals(value(service.plan(asked)(using readGrant)).issues.issues.head.issue.id, issue.id)
          Vector(PlanQuestions.Alternative.KeepLeft -> leftPlan, PlanQuestions.Alternative.KeepRight -> rightPlan)
            .foreach { (alternative, expected) =>
              val answered = asked
                .modify(_.answers)
                .setTo(Vector(PlanQuestions.Answer(issue.id, PlanQuestions.Choice(alternative, None), None)))
              val result = value(service.plan(answered)(using readGrant))
              assertEquals(result.issues.errors, Vector.empty)
              val model = value(
                readFromString[GoalLine](Text.raw(result.rows.find(_.line.kind == Kind.Goal).get.line.payload))
                  .model(Bundle.File.Lines(1))
              )
              assertEquals(model.plan, Some(expected))
            }
        }
      }
    }

    test(s"${twin.label}: original data setup, deletion and task insertion match whole and since projections") {
      withWorld(twin) { world =>
        val kept = goal(world, Goal.Slug("zz_goal"), Goal.Title("Know the storm gods"))
        val gone = goal(world, Goal.Slug("zz_goal_gone"), Goal.Title("A goal deleted later"))
        value(world.goals.put(kept, None)(using internal))
        value(world.goals.put(gone, None)(using internal))
        val initial = Vector(
          add(world, QueueItem.List.Tasks, QueueItem.Text("check the storm god")),
          add(world, QueueItem.List.Log, QueueItem.Text("crafted the oracle")),
          add(world, QueueItem.List.Acquire, QueueItem.Text("Doe, The Lost Book (1900)"))
        )
        val cutoff = Bundle.Time.now(world.site.clock)
        val _ = world.moment.updateAndGet(_.plusSeconds(1L))
        value(world.shared.atomically(world.goals.delete(gone.mark.uid, gone.mark.updated)(using internal)))
        val added = add(world, QueueItem.List.Tasks, QueueItem.Text("a task work added"))
        val all = initial :+ added
        val names =
          all.map(row => row.mark.uid.toString -> s"queue:${row.list.wire.toString}:${row.text.toString}").toMap ++
            Map(
              kept.mark.uid.toString -> "goal:zz_goal",
              gone.mark.uid.toString -> "tombstone:goal",
              world.site.origin.toString -> "instance:work"
            )
        val exchange = world.exchange
        Vector(false, true).foreach { since =>
          val scope = Bundle.Scope(Option.when(since)(cutoff))
          exchange.entries.foreach { entry =>
            val actual = rows(exchange, entry.name, scope).map(row =>
              normalized(
                asMasterWroteIt(Text.raw(value(codec.stamped(entry, row.payload, Bundle.File.Lines(1))))),
                names
              )
            )
            assertEquals(actual, expected(entry.name, since).map(normalized(_, Map.empty)), entry.name.toString)
          }
          val tombstones =
            rows(IdentityContribution(world.identity, codec), Entry.Name("entities/tombstones.ndjson"), scope)
          val wanted = expected(Entry.Name("entities/tombstones.ndjson"), since).filter(_.contains("\"goal\""))
          assertEquals(
            tombstones.map(row => normalized(Text.raw(row.payload), names)),
            wanted.map(normalized(_, Map.empty))
          )
        }
        assertEquals(value(world.queue.snapshot).map(_.id), all.map(_.id))
        assertEquals(value(world.goals.snapshot).goals.map(_.goal), Vector(kept.goal))
        val imported = DataOracle
          .resource("data/import.txt")
          .linesIterator
          .toVector
          .dropWhile(!_.startsWith("## queue_items "))
          .drop(1)
          .takeWhile(!_.startsWith("## "))
          .map(DataOracle.json)
        assertEquals(imported.map(DataOracle.text(_, "text")), all.map(_.text.toString))
        assert(all.forall(_.actor.contains(QueueItem.Actor.Person)))
        assert(all.forall(_.mark.creator == rest))
      }
    }

    test(s"${twin.label}: aliases, provenance, independent clocks and cross-owner rollback retain prior rows") {
      withWorld(twin) { world =>
        val first = goal(world, Goal.Slug("first"), Goal.Title("First"))
        value(world.goals.put(first, None)(using internal))
        val cutoff = first.mark.updated
        val _ = world.moment.updateAndGet(_.plusSeconds(1L))
        val now = Bundle.Time.now(world.site.clock)
        value(world.goals.rename(first.mark.uid, Goal.Slug("second"), now)(using rest))
        assertEquals(value(world.goals.snapshot).aliases.map(_.alias), Vector(Goal.Slug("first")))
        assertEquals(value(world.goals.canonical(Goal.Slug("first"))), Goal.Slug("second"))
        assert(
          DataOracle.resource("alias-tables.txt").contains("goal\tslug\tgoals.slug\tgoal_aliases.alias -> goal_slug")
        )
        assertEquals(
          rows(world.exchange, Entry.Name("entities/goal-aliases.ndjson"), Bundle.Scope(Some(cutoff))).size,
          1
        )
        assertEquals(rows(world.exchange, Entry.Name("entities/goal-aliases.ndjson"), Bundle.Scope(Some(now))).size, 0)
        val current = value(world.goals.snapshot).goals.head
        assertEquals(current.mark.creator, internal)
        val before = value(world.goals.snapshot)
        val failed: Either[Problems, Unit] = Left(NonEmptyVector.one(GoalService.Refused.Concurrent))
        assertEquals(
          world.shared.atomically {
            for
              _ <- world.goals.delete(current.mark.uid, current.mark.updated)(using rest)
              _ <- world.queue.add(QueueItem.Add(QueueItem.List.Tasks, QueueItem.Text("rolled back"), None, None))(using
                rest
              )
              _ <- failed
            yield ()
          },
          failed
        )
        assertEquals(value(world.goals.snapshot), before)
        assertEquals(value(world.queue.snapshot), Vector.empty)
        assertEquals(value(world.identity.snapshot(None)).tombstones, Vector.empty)
        assertEquals(add(world, QueueItem.List.Tasks, QueueItem.Text("after rollback")).id, QueueItem.Id(2))
        assert(world.goals.put(current, Some(cutoff))(using rest).isLeft)
        assert(
          world.goals
            .put(current.modify(_.goal.slug).setTo(Goal.Slug("requires-rename")), Some(current.mark.updated))(using
              rest
            )
            .isLeft
        )
      }
    }

    test(s"${twin.label}: rich goal and queue folds preserve children, clocks, actor and creator") {
      withWorld(twin) { world =>
        val task = add(world, QueueItem.List.Tasks, QueueItem.Text("check"))
        val schedule =
          value(GoalWatch.read("{\"sweeps\":[\"currency\"],\"budgetUsd\":12.5}", StoredGoal.Cron("0 * * * *"))).head
        val first = goal(world, Goal.Slug("rich"), Goal.Title("Rich"))
          .modify(_.notes)
          .setTo(Some(StoredGoal.Notes("local")))
          .modify(_.period)
          .setTo(Some(value(Span.from(start = None, end = Some(Year(-1100L))))))
          .modify(_.links)
          .setTo(
            Vector(StoredGoal.Link(Goal.Link.Kind.QueueItem, Subject("1"), None, Bundle.Time.now(world.site.clock)))
          )
          .modify(_.schedules)
          .setTo(Vector(schedule))
          .modify(_.budgetUsd)
          .setTo(schedule.budgetUsd)
        value(world.goals.put(first, None)(using internal))
        val before = value(world.goals.snapshot).goals.head
        assertEquals(before, first)
        val line = GoalLine.of(
          before,
          before.links.map(link => GoalLine.Link(link.kind.wire, link.ref, None, link.note, link.createdAt))
        )
        assertEquals(value(readFromString[GoalLine](writeToString(line)).model(Bundle.File.Lines(1))), before)
        val _ = world.moment.updateAndGet(_.plusSeconds(1L))
        val incoming = first
          .modify(_.goal.status)
          .setTo(Goal.Status.Compiled)
          .modify(_.notes)
          .setTo(Some(StoredGoal.Notes("incoming")))
          .modify(_.links)
          .setTo(Vector.empty)
          .modify(_.schedules)
          .setTo(Vector.empty)
        val folded = StoredGoal
          .folded(local = before, incoming = incoming, Origin.Label("work"), StoredGoal.PlanChoice.Local)
          .modify(_.mark.updated)
          .setTo(Bundle.Time.now(world.site.clock))
        value(world.goals.put(folded, Some(before.mark.updated))(using rest))
        val after = value(world.goals.snapshot).goals.head
        assertEquals(after, folded)
        assertEquals(after.links, before.links)
        assertEquals(after.schedules, before.schedules)
        val incomingTask =
          task.modify(_.status).setTo(QueueItem.Status.Done).modify(_.doneAt).setTo(Some(folded.mark.updated))
        val queueFold =
          QueueItem.folded(local = task, incoming = incomingTask).modify(_.mark.updated).setTo(folded.mark.updated)
        value(world.queue.put(queueFold, Some(task.mark.updated))(using internal))
        assertEquals(value(world.queue.snapshot), Vector(queueFold))
        assertEquals(
          readFromString[QueueLine](writeToString(QueueLine.of(queueFold))).model.map(_.mark),
          Some(queueFold.mark)
        )
        val exported = rows(world.exchange, Kind.Goal.entry, Bundle.Scope(None))
        val exportedLine = readFromString[GoalLine](Text.raw(exported.head.payload))
        assertEquals(exportedLine.links.toVector.flatten.flatMap(_.refUid), Vector(task.mark.uid))
        assertEquals(exportedLine.links.toVector.flatten.map(_.ref.toString), Vector(task.mark.uid.toString))
      }
    }

    test(s"${twin.label}: merge follow-ups reproduce recorded review and log rows while retaining existing tasks") {
      withWorld(twin) { world =>
        val before = Vector(
          add(world, QueueItem.List.Tasks, QueueItem.Text("check the storm god")),
          add(world, QueueItem.List.Log, QueueItem.Text("crafted the oracle")),
          add(world, QueueItem.List.Acquire, QueueItem.Text("Doe, The Lost Book (1900)")),
          add(world, QueueItem.List.Tasks, QueueItem.Text("a task work added"))
        )
        val input = MergeFollowUps.Input(
          MergeFollowUps.Label("work"),
          Id.of[Bundle](UUID(0L, 1L)),
          Id.of[MergeFollowUps.Merge](UUID(0L, 2L)),
          sourcesMerged = MergeFollowUps.Count(0),
          sourcesNew = MergeFollowUps.Count(1),
          Vector(Subject("zz_kingdom"), Subject("zz_storm")),
          Backup.File("histmersion-20260102T030405Z.dump")
        )
        val recorded = value(MergeFollowUps(world.queue, world.shared).record(input)(using rest))
        val after = value(world.queue.snapshot)
        assertEquals(after.take(before.size), before)
        assertEquals(recorded.log, after.last.id)
        val expected = DataOracle
          .resource("data/merge.txt")
          .linesIterator
          .toVector
          .dropWhile(!_.startsWith("## queue_items "))
          .drop(1)
          .take(3)
          .map(DataOracle.json)
        val followUps = after.drop(before.size)
        val actual =
          followUps.map(row => row.text.toString.replace("00000000", "SHORT").replace("20260102T030405Z", "STAMP"))
        assertEquals(actual, expected.map(DataOracle.text(_, "text")))
        assertEquals(
          followUps.map(_.reason.map(_.toString)),
          expected.map(_.asObject.flatMap(_("reason")).flatMap(_.asString))
        )
        assert(followUps.forall(_.mark.creator == internal))
        assert(followUps.forall(_.actor.contains(QueueItem.Actor.Person)))
      }
    }
  }

  private object Text extends Newtype[String, Pure]:
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def subject(value: QueueItem.Id): Subject = Subject.lift.carried(carry(value.toString))
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))

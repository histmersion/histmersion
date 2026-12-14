package com.histmersion
package server

import domain.automation.data.{AutomationExchange, AutomationReferences}
import domain.automation.goals.{GoalService, PostgresGoalRepository, StoredGoal}
import domain.automation.stored.{GoalLine, GoalWatch, QueueLine}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.{MergeFollowUps, PostgresQueueRepository, QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import server.data.IdentityContribution
import util.data.backup.Backup
import util.data.exchange.{Bundle, BundleEncoding, Carried, Entry, Kind, ManifestEncoding, Span}
import util.database.{Instance, SharedMemory, SharedTransactor, TestDatabase}
import util.identity.{IdentityExchange, Origin, PostgresIdentityExchange, Record}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}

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
      moment: AtomicReference[Instant]
  ):
    def exchange: Carried = AutomationExchange(
      goals,
      queue,
      new AutomationReferences:
        def uid(kind: Goal.Link.Kind, ref: Subject): Either[Problems, Option[Id[Record]]] =
          kind match
            case Goal.Link.Kind.QueueItem =>
              queue.snapshot.map(
                _.find(row => QueueItem.Id.fromReference(QueueItem.Text.lift.carried(ref)).contains(row.id))
                  .map(_.mark.uid)
              )
            case Goal.Link.Kind.Source | Goal.Link.Kind.Article | Goal.Link.Kind.Query => Right(None)
      ,
      shared
    )

  private def withWorld[A](twin: Twin)(use: World => A): A =
    val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
    val clock = new Clock:
      def instant(): Instant = moment.get()
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    val sequence = AtomicLong(0L)
    val ids = new IdSource:
      def next[E](): Id[E] =
        Id.v7[E](clock.instant().plusMillis(sequence.incrementAndGet()), Id.Random(high = 1L, low = 2L))
    val site = Carried.Site(clock, ids, Id.of[Origin](UUID(1L, 1L)))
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
            moment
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
                moment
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

  Twin.values.foreach { twin =>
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
              normalized(Text.raw(value(codec.stamped(entry, row.payload, Bundle.File.Lines(1)))), names)
            )
            assertEquals(actual, expected(entry.name, since).map(normalized(_, Map.empty)), entry.name.toString)
          }
          val tombstones = rows(IdentityContribution(world.identity), Entry.Name("entities/tombstones.ndjson"), scope)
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
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))

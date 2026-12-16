package com.histmersion
package util.data.exchange

import domain.kernel.database.Transactor
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.registry.Contribution
import util.database.{DatabaseProblem, Instance, Schema, SharedMemory, SharedState, SharedTransactor, TestDatabase}
import util.database.Sql.{rows, written}
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.util.UUID

import scala.caps.SharedCapability

final class MergePlannerContractSuite extends FunSuite:
  private enum Twin:
    case Database, Memory

  private def readGrant: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
  private def refused: Problems = NonEmptyVector.one(DatabaseProblem.Quiescing)
  private def uid(index: Int): Id[Record] = Id.of[Record](new UUID(0L, index.toLong))
  private def instance(index: Long): Bundle.Instance = Bundle.Instance(Id.of[Origin](new UUID(0L, index)), None)
  private def settings: MergeSettings =
    val weight = MatchWeights.Weight(0d)
    val similarity = Fingerprint.Similarity(0d)
    MergeSettings(
      autoMerge = weight,
      newAtMost = weight,
      MinHash.Size(0),
      findingNearAtLeast = similarity,
      findingWithinKm = MergeSettings.Km(0d),
      MatchWeights(
        titleFingerprint = weight,
        titleMain = weight,
        titleSimilar = weight,
        titleSimilarAtLeast = similarity,
        titleTokens = weight,
        titleTokensAtLeast = similarity,
        titleDiffers = weight,
        authorsSame = weight,
        authorsFirst = weight,
        authorsOverlap = weight,
        authorsDisjoint = weight,
        yearEqual = weight,
        yearNear = weight,
        yearReprint = weight,
        yearFar = weight,
        venueEqual = weight,
        venueDiffers = weight,
        bodySame = weight,
        bodySameAtLeast = similarity,
        bodyEdition = weight,
        bodyEditionAtLeast = similarity,
        bodyDiffers = weight,
        bodyDiffersBelow = similarity,
        alias = weight
      ),
      placeWithinKm = MergeSettings.Km(0d),
      placeOverlapAtLeast = similarity,
      minhashSeed = MinHash.Seed(0x9e3779b9)
    )
  private def request: MergePlanner.Request = MergePlanner.Request(
    Bundle.Manifest(
      Bundle.Format.current,
      Bundle.Version.current,
      Schema.Version("116"),
      Id.of[Bundle](new UUID(0L, 77L)),
      instance(88L),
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
    Vector.empty,
    Vector.empty,
    None,
    settings
  )
  private def line(index: Int): BundlePlan.Line = BundlePlan.Line(
    Kind.Source,
    foreign = uid(index),
    uid = uid(index),
    Text.label(index),
    BundlePlan.Rev("revision"),
    BundlePlan.Rev("revision"),
    BundlePlan.Presence.Live,
    Some(uid(index)),
    Vector.empty,
    Bundle.Payload("{}")
  )

  private trait World extends SharedCapability:
    def scope: SharedTransactor
    def add(index: Int): Either[Problems, Unit]
    def snapshot: Either[Problems, Vector[Int]]
    def planner(snapshots: MergePlanner.Snapshots): MergePlanner

  final private class MemoryWorld(
      memory: SharedMemory,
      values: SharedState[Vector[Int]],
      plannerState: SharedState[Unit]
  ) extends World:
    def scope: SharedTransactor = memory
    def add(index: Int): Either[Problems, Unit] = values.joined {
      val _ = values.updateAndGet(value => (value :+ index).distinct.sorted)
      Right(())
    }
    def snapshot: Either[Problems, Vector[Int]] = Right(values.get())
    def planner(snapshots: MergePlanner.Snapshots): MergePlanner = MergePlanner.InMemory(plannerState, snapshots)

  final private class DatabaseWorld(transactor: Transactor & SharedTransactor) extends World:
    def scope: SharedTransactor = transactor
    def add(index: Int): Either[Problems, Unit] = transactor.write {
      val _ = sql"INSERT INTO planner_probe(n) VALUES ($index)".update.written
      Right(())
    }
    def snapshot: Either[Problems, Vector[Int]] = transactor.snapshot {
      sql"SELECT n FROM planner_probe ORDER BY n".query[Int].rows
    }
    def planner(snapshots: MergePlanner.Snapshots): MergePlanner = MergePlanner(transactor, snapshots)

  private def fixture(twin: Twin)(work: World => Unit): Unit = twin match
    case Twin.Memory =>
      val memory = SharedMemory()
      work(MemoryWorld(memory, memory.cell(Vector.empty), memory.cell(())))
    case Twin.Database =>
      TestDatabase.scratch("merge-planner") { settings =>
        TestDatabase.opened(settings, Instance.Holder("merge-planner")) { database =>
          val transactor = database.transactor
          assertEquals(
            transactor.write {
              val _ = sql"CREATE TABLE planner_probe(n integer PRIMARY KEY)".update.written
              Right(())
            },
            Right(())
          )
          work(DatabaseWorld(transactor))
        }
      }

  final private case class Captured(request: MergePlanner.Request, local: Vector[BundlePlan.Line])
      extends MergePlanner.Detached

  private def snapshots(world: World): MergePlanner.Snapshots = new MergePlanner.Snapshots:
    def detached(request: MergePlanner.Request): Either[Problems, MergePlanner.Detached] =
      world.snapshot.map(values => Captured(request, values.map(line)))
    def materialized(
        request: MergePlanner.Request,
        detached: MergePlanner.Detached
    ): Either[Problems, MergePlanner.Input] =
      detached match
        case captured: Captured =>
          Right(
            MergePlanner.Input(
              request.manifest,
              instance(99L),
              PlanRuns(Vector(Run(Vector(line(1), line(2)), captured.local))),
              Map.empty,
              Map.empty,
              Set.empty,
              captured.local.map(_.uid).toSet,
              Map.empty,
              Map.empty,
              Vector.empty
            )
          )
        case _ => Left(refused)

  final private case class Run(foreign: Vector[BundlePlan.Line], local: Vector[BundlePlan.Line]) extends PlanRun:
    def owner: Contribution.Owner = Contribution.Owner("probe")
    def labels: Map[Kind, Set[PlanRelabels.Label]] = Map(Kind.Source -> local.map(_.label).toSet)
    def bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty
    def matches(input: MergePlanner.Input): Vector[SourcePair] = Vector.empty
    def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
    def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
    def localized(
        mapped: Map[Id[Record], Id[Record]],
        labels: Map[Id[Record], PlanRelabels.Label]
    ): Either[Problems, PlanRun] = Right(this)
    def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
      Right(PlanRun.Changed(this, PlanMerge.empty))
    def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
      Right(PlanRun.Changed(this, PlanMerge.empty))
    def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] = Right(this)

  Twin.values.foreach { twin =>
    val name = twin match
      case Twin.Database => "database"
      case Twin.Memory   => "memory"
    test(s"$name: repeated planning leaves the owner state untouched") {
      fixture(twin) { world =>
        assertEquals(world.add(1), Right(()))
        val planner = world.planner(snapshots(world))
        val before = world.snapshot
        val first = planner.plan(request)(using readGrant).fold(problems => fail(problems.toString), identity)
        val second = planner.plan(request)(using readGrant).fold(problems => fail(problems.toString), identity)
        assertEquals(first.hash, second.hash)
        assertEquals(first.rows, second.rows)
        assertEquals(first.rows.map(_.decision), Vector(BundlePlan.Decision.Unchanged, BundlePlan.Decision.Insert))
        assertEquals(world.snapshot, before)
      }
    }

    test(s"$name: snapshot capture sees ambient writes and the outer refusal rolls them back") {
      fixture(twin) { world =>
        val planner = world.planner(snapshots(world))
        val result = world.scope.atomically {
          for
            _ <- world.add(1)
            planned <- planner.plan(request)(using readGrant)
            _ = assertEquals(
              planned.rows.map(_.decision),
              Vector(BundlePlan.Decision.Unchanged, BundlePlan.Decision.Insert)
            )
            rejected <- Left(refused)
          yield rejected
        }
        assertEquals(result, Left(refused))
        assertEquals(world.snapshot, Right(Vector.empty))
      }
    }

    test(s"$name: an owner cannot upgrade planning capture to a write") {
      fixture(twin) { world =>
        val source = snapshots(world)
        val writing = new MergePlanner.Snapshots:
          def detached(request: MergePlanner.Request): Either[Problems, MergePlanner.Detached] =
            world.add(3).flatMap(_ => source.detached(request))
          def materialized(
              request: MergePlanner.Request,
              detached: MergePlanner.Detached
          ): Either[Problems, MergePlanner.Input] =
            source.materialized(request, detached)
        val _ = intercept[IllegalStateException](world.planner(writing).plan(request)(using readGrant))
        assertEquals(world.snapshot, Right(Vector.empty))
      }
    }

    test(s"$name: a materialization refusal has no row effects") {
      fixture(twin) { world =>
        val source = snapshots(world)
        val refusing = new MergePlanner.Snapshots:
          def detached(request: MergePlanner.Request): Either[Problems, MergePlanner.Detached] =
            source.detached(request)
          def materialized(
              request: MergePlanner.Request,
              detached: MergePlanner.Detached
          ): Either[Problems, MergePlanner.Input] = Left(refused)
        assertEquals(world.planner(refusing).plan(request)(using readGrant), Left(refused))
        assertEquals(world.snapshot, Right(Vector.empty))
      }
    }
  }

  private object Text extends Newtype[String, Pure]:
    def label(index: Int): PlanRelabels.Label = PlanRelabels.Label.lift.carried(carry(index.toString))

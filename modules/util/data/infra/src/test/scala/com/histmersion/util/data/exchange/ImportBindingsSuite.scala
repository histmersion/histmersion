package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.data.registry.Contribution
import util.database.{Schema, SharedMemory, SharedState}
import util.identity.Origin
import util.nonempty.NonEmptyVector
import util.storage.{Content, Files, Key, Location}

import munit.FunSuite

import java.util.UUID

final class ImportBindingsSuite extends FunSuite:
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  final private case class Rows(payload: Bundle.Payload) extends ImportBindings.Batch:
    def owner: Contribution.Owner = Contribution.Owner("probe")
    def originals: Vector[ImportBindings.Original] = Vector.empty

  final private class Preparation(files: Files) extends ImportBindings.Preparation:
    def prepare(plan: MergePlanner.Result, creator: Creator): Either[Problems, ImportBindings.Batch] =
      val _ = (plan, creator)
      files.read(Key("body")).map(content => Rows(Bundle.Payload.read(content.text)))

  final private class Writer(state: SharedState[Vector[Bundle.Payload]]) extends ImportBindings.Writer:
    def owner: Contribution.Owner = Contribution.Owner("probe")
    def write(batch: ImportBindings.Batch, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      val _ = creator
      batch match
        case rows: Rows =>
          state.joined {
            state.set(state.get() :+ rows.payload)
            Right(())
          }
        case _ => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))

  private def plan: MergePlanner.Result =
    val instance = Bundle.Instance(Id.of[Origin](UUID(0L, 1L)), None)
    val manifest = Bundle.Manifest(
      Bundle.Format.current,
      Bundle.Version.current,
      Schema.Version("116"),
      Id.of[Bundle](UUID(0L, 7L)),
      instance,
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
    )
    value(
      MergePlanner.decide(
        MergePlanner.Input(
          manifest,
          instance,
          PlanRuns(Vector.empty),
          Map.empty,
          Map.empty,
          Set.empty,
          Set.empty,
          Map.empty,
          Map.empty,
          Vector.empty
        ),
        Vector.empty,
        None
      )
    )

  test("preparation file access stays outside the database-only dispatch and shared rollback"):
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    val files = Files.inMemory(Location.Scratch)
    value(files.write(Key("body"), Content.utf8("prepared body")))
    val memory = SharedMemory()
    val rows = memory.cell(Vector.empty[Bundle.Payload])
    val staging = StoredImports(Vector(Preparation(files)), files)
    val writers = Vector(Writer(rows))
    val preparedPlan = plan
    val creator = Creator.unrecorded
    val refused = NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot)
    val result = staging.staged(preparedPlan, creator) { prepared =>
      memory.atomically {
        given WriteTx = new WriteTx {}
        prepared.write(writers, creator).flatMap(_ => Left(refused))
      }
    }
    assertEquals(result, Left(refused))
    assertEquals(rows.get(), Vector.empty)
    assertEquals(
      staging.staged(preparedPlan, creator) { prepared =>
        memory.atomically {
          given WriteTx = new WriteTx {}
          prepared.write(writers, creator)
        }
      },
      Right(())
    )
    assertEquals(rows.get(), Vector(Bundle.Payload("prepared body")))

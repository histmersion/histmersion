package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.Event
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems

import munit.FunSuite

abstract class AttestationSourceReferencesContract extends FunSuite:
  final case class World(
      service: AttestationService,
      references: Attestation.SourceReferences,
      read: [A] => (ReadTx ?=> Either[Problems, A]) => Either[Problems, A],
      write: [A] => (WriteTx ?=> Either[Problems, A]) => Either[Problems, A]
  )

  protected def withWorld[A](use: World => A): A

  private val ash = Event.Citekey.lifted("zzvolc2004_ash")
  private val hill = Event.Citekey.lifted("zzhill1990_battle")
  private val ashes = Event.Citekey.lifted("zzvolc2004_ashes")
  private val web: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))

  private def pointingAt(world: World)(using Granted.CatalogueWrite): Unit =
    given Creator = web
    Vector(
      Attestation.TargetType.Finding -> "zzvolc2004_ash#2",
      Attestation.TargetType.Finding -> "zzvolc2004_ashx#2",
      Attestation.TargetType.EventDating -> "zz_war|zzvolc2004_ash",
      Attestation.TargetType.Edge -> "zzvolc2004_ash|zzhill1990_battle|cites",
      Attestation.TargetType.Edge -> "zzhill1990_battle|zzvolc2004_ash|cites"
    ).foreach((targetType, target) =>
      world.service
        .add(Attestation.Add(citekey = hill, targetType = targetType, targetId = Attestation.TargetId.lifted(target)))
        .fold(problems => fail(problems.toString), _ => ())
    )

  private def targets(world: World)(using Granted.CatalogueRead): Vector[String] =
    world.service
      .list(None, None, None, AttestationService.Limit.lifted(50), AttestationService.Offset.counted(0))
      .fold(
        problems => fail(problems.toString),
        _.attestations.map(found => Attestation.TargetId.rawOf(found.targetId))
      )

  test("the references count the source's own attestations and those pointing at it, on both twins"):
    withWorld { world =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      pointingAt(world)
      val counted = world.read(world.references.counted(ash)).fold(problems => fail(problems.toString), identity)
      assertEquals(counted.own, Attestation.SourceReferences.Rows.counted(1))
      assertEquals(counted.pointing, Attestation.SourceReferences.Rows.counted(3))
    }

  test("a rename retargets the finding, the dating token and the outgoing edge, and nothing else"):
    withWorld { world =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      pointingAt(world)
      val renamed =
        world
          .write(world.references.renamed(from = ash, to = ashes))
          .fold(problems => fail(problems.toString), identity)
      assertEquals(
        renamed,
        Attestation.SourceReferences.Renamed(
          findings = Attestation.SourceReferences.Rows.counted(1),
          embedded = Attestation.SourceReferences.Rows.counted(3)
        )
      )
      assertEquals(
        targets(world),
        Vector(
          "zz_battle",
          "zz_hill",
          "zzvolc2004_ashes#2",
          "zzvolc2004_ashx#2",
          "zz_war|zzvolc2004_ashes",
          "zzvolc2004_ashes|zzhill1990_battle|cites",
          "zzhill1990_battle|zzvolc2004_ashes|cites"
        )
      )
    }

  test("deleting removes the attestations pointing at the source and leaves the others"):
    withWorld { world =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      pointingAt(world)
      val _ = world.write(world.references.deleting(ash)).fold(problems => fail(problems.toString), identity)
      val counted = world.read(world.references.counted(ash)).fold(problems => fail(problems.toString), identity)
      assertEquals(counted.pointing, Attestation.SourceReferences.Rows.counted(0))
      assert(targets(world).contains("zzvolc2004_ashx#2"))
      assert(targets(world).contains("zzhill1990_battle|zzvolc2004_ash|cites"))
    }

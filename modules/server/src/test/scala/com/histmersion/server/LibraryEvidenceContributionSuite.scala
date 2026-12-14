package com.histmersion
package server

import domain.catalogue.events.Event
import domain.catalogue.evidence.{
  Attestation,
  AttestationService,
  PostgresAttestationRepository,
  PostgresAttestationSourceReferences
}
import domain.catalogue.places.CatalogueState
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.sources.{
  AttestationSourceReferrer,
  Body,
  Deletion,
  PostgresPassageSource,
  PostgresSourceRepository,
  Put,
  Samples,
  Source,
  SourceService
}
import util.database.{Instance, TestDatabase}

import hearth.kindlings.optics.syntax.*
import io.scalaland.chimney.dsl.*
import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class LibraryEvidenceContributionSuite extends FunSuite:
  private enum Twin(val label: String):
    case Memory extends Twin("memory")
    case Postgres extends Twin("postgres")

  private def fixture[A](twin: Twin)(use: (SourceService, AttestationService) => A): A =
    val site = Samples.site.modify(_.fullText).setTo(Body.Length(60000))
    twin match
      case Twin.Memory =>
        val library = AtomicReference(LibraryState.empty)
        val catalogue = AtomicReference(CatalogueState.empty)
        val references = Attestation.SourceReferences.InMemory(catalogue)
        val sources = SourceService.InMemory(
          library,
          site,
          Source.Referrer.Holding(Vector(AttestationSourceReferrer.Held(references)))
        )
        val lookup = new AttestationService.Sources:
          def canonical(key: Event.Citekey): Either[Problems, Option[Event.Citekey]] =
            Citekey.lift.parsed(key).toOption match
              case None        => Right(None)
              case Some(label) => sources.current(label).map(_.map(Event.Citekey.lift.carried(_)))
        val evidence = AttestationService.InMemory(catalogue, Some(lookup))
        use(sources, evidence)
      case Twin.Postgres =>
        TestDatabase.scratch("m8_library_evidence") { settings =>
          TestDatabase.opened(settings, Instance.Holder("library-evidence-contribution")) { database =>
            val _ = database.migrate().fold(problems => fail(problems.toString), identity)
            val repository = PostgresSourceRepository()
            val sources = SourceService(
              database.transactor,
              repository,
              site,
              Source.Referrer.Registry(Vector(AttestationSourceReferrer(PostgresAttestationSourceReferences())))
            )
            val evidence = AttestationService(
              database.transactor,
              PostgresAttestationRepository(),
              PostgresPassageSource(repository, site.clock)
            )
            use(sources, evidence)
          }
        }

  private def written: Put = Samples.bare
    .into[Put]
    .withFieldComputed(_.status, value => Some(value.status))
    .withFieldConst(_.body, Some(Body.Text("the south gate faced the sea")))
    .withFieldConst(_.findings, Vector.empty)
    .withFieldConst(_.edges, Vector.empty)
    .transform

  private def right[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  Twin.values.foreach { twin =>
    test(s"${twin.label}: real source writes re-anchor evidence and rename/delete every owned reference"):
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      fixture(twin) { (sources, evidence) =>
        val old = Citekey("anchor2000_old")
        val other = Citekey("anchor2001_other")
        val next = Citekey("anchor2000_new")
        val _ = right(sources.put(old, written, summon[Creator]))
        val _ = right(sources.put(other, written, summon[Creator]))
        def add(key: Citekey, kind: Attestation.TargetType, target: Attestation.TargetId): Attestation = right(
          evidence.add(
            Attestation.Add(
              citekey = Event.Citekey.lift.carried(key),
              targetType = kind,
              targetId = target,
              quote = Some(Attestation.Quote("gate faced")),
              charStart = Some(Attestation.CharStart(99))
            )
          )
        )
        val own = add(old, Attestation.TargetType.Event, Attestation.TargetId("event"))
        val pointing = add(other, Attestation.TargetType.Finding, Attestation.TargetId("anchor2000_old#3"))
        val embedded = add(other, Attestation.TargetType.EventDating, Attestation.TargetId("event|anchor2000_old"))
        val kept = add(other, Attestation.TargetType.Finding, Attestation.TargetId("anchor2000_oldx#3"))
        val anchored = right(sources.scan(old)).get.reanchored(own, Body.Length(30)).get
        assertEquals(anchored.charStart, Some(Attestation.CharStart(10)))
        val updated = right(
          evidence.patch(
            own.id,
            Attestation.Patch(charStart = anchored.charStart, charEnd = anchored.charEnd, chunkOrd = anchored.chunkOrd)
          )
        )
        assertEquals(updated.charEnd, Some(Attestation.CharEnd(20)))
        val _ = right(sources.rename(citekey = old, to = next, creator = summon[Creator]))
        assertEquals(right(evidence.get(own.id)).citekey, Event.Citekey.lift.carried(next))
        assertEquals(right(evidence.get(pointing.id)).targetId, Attestation.TargetId("anchor2000_new#3"))
        assertEquals(right(evidence.get(embedded.id)).targetId, Attestation.TargetId("event|anchor2000_new"))
        assertEquals(right(evidence.get(kept.id)), kept)
        val _ = right(sources.delete(next, Deletion.Mode.Apply, summon[Creator]))
        assert(evidence.get(own.id).isLeft)
        assert(evidence.get(pointing.id).isLeft)
        assert(evidence.get(embedded.id).isLeft)
        assertEquals(right(evidence.get(kept.id)), kept)
      }
  }

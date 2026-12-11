package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.Event
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal

import munit.FunSuite

abstract class AttestationServiceContract extends FunSuite:
  protected def withSeeded[A](use: AttestationService => A): A

  protected val web: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))

  private def limitOf(raw: Int): AttestationService.Limit = AttestationService.Limit.lifted(raw)
  private def offsetOf(raw: Int): AttestationService.Offset = AttestationService.Offset.counted(raw)

  test("list filters by citekey, target type and target id, and pages with next"):
    withSeeded { service =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val all = service.list(None, None, None, limitOf(10), offsetOf(0)).getOrElse(fail("list all"))
      assertEquals(
        all.attestations.map(_.id),
        Vector(EvidenceSamples.ashAttestation.id, EvidenceSamples.hillAttestation.id)
      )
      assertEquals(Attestation.Page.Total.rawOf(all.total), 2)
      assertEquals(all.next, None)

      val byCitekey = service
        .list(Some(Event.Citekey.lifted("zzhill1990_battle")), None, None, limitOf(10), offsetOf(0))
        .getOrElse(fail("list by citekey"))
      assertEquals(byCitekey.attestations.map(_.id), Vector(EvidenceSamples.hillAttestation.id))

      val byType = service
        .list(None, Some(Attestation.TargetType.Place), None, limitOf(10), offsetOf(0))
        .getOrElse(fail("list by type"))
      assertEquals(byType.attestations.map(_.id), Vector(EvidenceSamples.hillAttestation.id))

      val byTarget = service
        .list(
          None,
          Some(Attestation.TargetType.Event),
          Some(Attestation.TargetId.lifted("zz_battle")),
          limitOf(10),
          offsetOf(0)
        )
        .getOrElse(fail("list by target"))
      assertEquals(byTarget.attestations.map(_.id), Vector(EvidenceSamples.ashAttestation.id))

      val byTargetAlias = service
        .list(
          None,
          Some(Attestation.TargetType.Place),
          Some(Attestation.TargetId.lifted("zz_old_hill")),
          limitOf(10),
          offsetOf(0)
        )
        .getOrElse(fail("list by target alias"))
      assertEquals(byTargetAlias.attestations.map(_.id), Vector(EvidenceSamples.hillAttestation.id))

      val firstPage = service.list(None, None, None, limitOf(1), offsetOf(0)).getOrElse(fail("first page"))
      assertEquals(firstPage.attestations.map(_.id), Vector(EvidenceSamples.ashAttestation.id))
      assertEquals(firstPage.next.map(Attestation.Page.Offset.rawOf), Some(1))
      val secondPage = service.list(None, None, None, limitOf(1), offsetOf(1)).getOrElse(fail("second page"))
      assertEquals(secondPage.attestations.map(_.id), Vector(EvidenceSamples.hillAttestation.id))
      assertEquals(secondPage.next, None)
    }

  test("get returns the stored attestation, and refuses a missing id"):
    withSeeded { service =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val found = service.get(EvidenceSamples.ashAttestation.id).getOrElse(fail("get"))
      assertEquals(found, EvidenceSamples.ashAttestation)
      service.get(Attestation.Id.lifted(999L)) match
        case Left(problems) =>
          assertEquals(problems.length, 1)
          assertEquals(problems.head, Attestation.Problem.Missing(Attestation.Id.lifted(999L)))
        case Right(_) => fail("expected Missing")
    }

  test("add canonicalizes the source and resolves place and event aliases, and refuses a missing source"):
    withSeeded { service =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val added = service
        .add(
          Attestation.Add(
            citekey = Event.Citekey.lifted("zzold_ash"),
            targetType = Attestation.TargetType.Place,
            targetId = Attestation.TargetId.lifted("zz_old_hill"),
            quote = Some(Attestation.Quote.lifted("Zzport"))
          )
        )
        .getOrElse(fail("add place"))
      assertEquals(added.id, Attestation.Id.lifted(3L))
      assertEquals(Event.Citekey.rawOf(added.citekey), "zzvolc2004_ash")
      assertEquals(Attestation.TargetId.rawOf(added.targetId), "zz_hill")
      assertEquals(Attestation.TargetType.wireOf(added.targetType), "place")

      val eventAdded = service
        .add(
          Attestation.Add(
            citekey = Event.Citekey.lifted("zzhill1990_battle"),
            targetType = Attestation.TargetType.Event,
            targetId = Attestation.TargetId.lifted("zz_ash"),
            page = Some(Attestation.PageLabel.lifted("12"))
          )
        )
        .getOrElse(fail("add event"))
      assertEquals(Attestation.TargetId.rawOf(eventAdded.targetId), "gvp_13879")
      assertEquals(eventAdded.page.map(Attestation.PageLabel.rawOf), Some("12"))

      service
        .add(
          Attestation.Add(
            citekey = Event.Citekey.lifted("zznone1900_x"),
            targetType = Attestation.TargetType.Place,
            targetId = Attestation.TargetId.lifted("zz_hill")
          )
        ) match
        case Left(problems) =>
          assertEquals(problems.length, 1)
          assertEquals(problems.head, Attestation.Problem.MissingSource(Event.Citekey.lifted("zznone1900_x")))
        case Right(_) => fail("expected MissingSource")
    }

  test("patch updates only the given fields and refuses a missing id"):
    withSeeded { service =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val patched = service
        .patch(EvidenceSamples.ashAttestation.id, Attestation.Patch(note = Some(Attestation.Note.lifted("patched"))))
        .getOrElse(fail("patch"))
      assertEquals(patched.note.map(Attestation.Note.rawOf), Some("patched"))
      assertEquals(patched.quote.map(Attestation.Quote.rawOf), Some("fought below the walls"))
      assert(
        service
          .patch(Attestation.Id.lifted(999L), Attestation.Patch(note = Some(Attestation.Note.lifted("x"))))
          .isLeft
      )
    }

  test("remove returns the removed row, then refuses the same id again"):
    withSeeded { service =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val removed = service.remove(EvidenceSamples.hillAttestation.id).getOrElse(fail("remove"))
      assertEquals(removed.id, EvidenceSamples.hillAttestation.id)
      assert(service.get(EvidenceSamples.hillAttestation.id).isLeft)
      assert(service.remove(EvidenceSamples.hillAttestation.id).isLeft)
      val rest = service.list(None, None, None, limitOf(10), offsetOf(0)).getOrElse(fail("list after remove"))
      assertEquals(rest.attestations.map(_.id), Vector(EvidenceSamples.ashAttestation.id))
    }

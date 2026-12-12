package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.evidence.passages.Passage
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.written

final class PostgresAttestationServiceSuite extends AttestationServiceContract:
  private def application: Instance.Holder = Instance.Holder("attestation-service-suite")

  private def passageSource: Passage.Source = TestPassageSource.postgres

  private def service(database: Database): AttestationService =
    AttestationService(
      transactor = database.transactor,
      repository = PostgresAttestationRepository(),
      sources = passageSource
    )

  protected def withSeeded[A](use: AttestationService => A): A =
    TestDatabase.scratch("catalogue_attestations") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val inserted = database.transactor.write(Right(EvidenceSamples.seed.map(_.update.written).sum))
        assertEquals(inserted, Right(14))
        use(service(database))
      }
    }

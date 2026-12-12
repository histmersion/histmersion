package com.histmersion
package domain.catalogue.evidence

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import util.database.{Instance, TestDatabase}
import util.database.Sql.written

final class PostgresAttestationSourceReferencesSuite extends AttestationSourceReferencesContract:
  private def application: Instance.Holder = Instance.Holder("attestation-source-references-suite")

  protected def withWorld[A](use: World => A): A =
    TestDatabase.scratch("catalogue_attestation_references") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val inserted = database.transactor.write(Right(EvidenceSamples.seed.map(_.update.written).sum))
        assertEquals(inserted, Right(14))
        use(
          World(
            service = AttestationService(
              transactor = database.transactor,
              repository = PostgresAttestationRepository(),
              sources = TestPassageSource.postgres
            ),
            references = PostgresAttestationSourceReferences(),
            read = [B] => (work: ReadTx ?=> Either[Problems, B]) => database.transactor.read(work),
            write = [B] => (work: WriteTx ?=> Either[Problems, B]) => database.transactor.write(work)
          )
        )
      }
    }

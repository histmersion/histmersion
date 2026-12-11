package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.evidence.passages.Passage
import domain.catalogue.events.Event
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

final class PostgresAttestationServiceSuite extends AttestationServiceContract:
  private def application: Instance.Holder = Instance.Holder("attestation-service-suite")

  private def passageSource: Passage.Source = new Passage.Source:
    def canonical(citekey: Event.Citekey)(using ReadTx): Either[Problems, Option[Event.Citekey]] =
      sql"""SELECT s.citekey, s.citekey, 0 FROM sources s WHERE s.citekey = $citekey
            UNION ALL
            SELECT a.alias, a.citekey, 1 FROM source_aliases a WHERE a.alias = $citekey"""
        .query[(Event.Citekey, Event.Citekey, Int)]
        .rows
        .map(_.minByOption(_._3).map(_._2))
    def naming(name: Passage.Source.Name, limit: Passage.Source.Limit)(using
        ReadTx
    ): Either[Problems, Vector[Event.Citekey]] = Right(Vector.empty)
    def find(citekey: Event.Citekey, search: Passage.Source.Search)(using
        ReadTx
    ): Either[Problems, Vector[Passage]] = Right(Vector.empty)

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

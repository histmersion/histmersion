package com.histmersion
package server

import domain.catalogue.evidence.PostgresAttestationSourceReferences
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.library.Citekey
import domain.library.sources.{
  ArticleMentions,
  AttestationSourceReferrer,
  Body,
  Deletion,
  PostgresSourceRepository,
  Rename,
  Source,
  SourceService
}
import kernel.boundary.db.NewtypeDb.given
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.identity.{Ids, OriginService, PostgresOriginRepository}

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.util.Random

final class PostgresAttestationSourceReferrerSuite extends FunSuite:
  private def application: Instance.Holder = Instance.Holder("attestation_source_referrer_suite")

  private val old = Citekey("zqatt2000_old")
  private val other = Citekey("zqatt2001_other")
  private val next = Citekey("zqatt2002_new")
  private val moved = Citekey("zqatt2003_moved")

  private def manual: Creator = Creator.Manual(Creator.Part.Unrecorded)

  private def referrer: AttestationSourceReferrer =
    AttestationSourceReferrer(PostgresAttestationSourceReferences())

  private def seeded(database: Database): Unit =
    val creator = StoredCreator.written(manual)
    val inserted = database.transactor.write(
      Right(
        sql"""INSERT INTO sources (citekey, title, creator) VALUES
              ($old, 'The Old', $creator::jsonb),
              ($other, 'The Other', $creator::jsonb),
              ($next, 'The New', $creator::jsonb)""".update.written +
          sql"""INSERT INTO attestations (citekey, target_type, target_id, creator) VALUES
              ($old, 'event', 'zqev2010_war', $creator::jsonb),
              ($other, 'finding', 'zqatt2000_old#3', $creator::jsonb),
              ($other, 'finding', 'zqatt2000_oldx#3', $creator::jsonb),
              ($other, 'edge', 'zqatt2000_old|zqatt2001_other|challenges', $creator::jsonb),
              ($other, 'event_dating', 'fall_of_troy|zqatt2000_old', $creator::jsonb),
              ($other, 'event_dating', 'fall_of_troy|zqatt2000_old_v2', $creator::jsonb),
              ($other, 'event', 'zqev2010_war', $creator::jsonb)""".update.written
      )
    )
    assertEquals(inserted, Right(10))

  private def targets(database: Database): Vector[(String, String)] =
    database.transactor
      .read(sql"SELECT target_type, target_id FROM attestations ORDER BY id".query[(String, String)].rows)
      .getOrElse(fail("attestations"))

  private def sourceOf(database: Database, citekey: Citekey): Source =
    database.transactor.read(PostgresSourceRepository().find(citekey)).getOrElse(fail("source")) match
      case Some(found) => found
      case None        => fail("the source vanished")

  test("a rename rewrites the pointing attestations and leaves nothing dangling behind the old citekey"):
    TestDatabase.scratch("attestation_referrer_rename") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seeded(database)
        val rename = Rename.of(from = old, to = next).getOrElse(fail("rename"))
        val renamed =
          database.transactor
            .write(referrer.renamed(rename, rename.shortForms.toSet, manual))
            .getOrElse(fail("renamed"))
        assertEquals(
          renamed.columns.map(c => (c.table, c.rows)),
          Vector(
            (Source.Referrer.Table("attestations.target_id (finding)"), Rename.Count(1)),
            (Source.Referrer.Table("attestations.target_id (edge, event_dating)"), Rename.Count(2))
          )
        )
        assertEquals(
          targets(database),
          Vector(
            ("event", "zqev2010_war"),
            ("finding", "zqatt2002_new#3"),
            ("finding", "zqatt2000_oldx#3"),
            ("edge", "zqatt2002_new|zqatt2001_other|challenges"),
            ("event_dating", "fall_of_troy|zqatt2002_new"),
            ("event_dating", "fall_of_troy|zqatt2000_old_v2"),
            ("event", "zqev2010_war")
          )
        )
        val report = database.transactor
          .read(referrer.report(sourceOf(database, old), Vector(old), Set.empty))
          .getOrElse(fail("report"))
        assertEquals(report.counts.map(c => (c.part, c.rows)), Vector((Deletion.Part.Attestations, Deletion.Rows(1))))
      }
    }

  test("a deletion reports and removes the pointing attestations, keeping the rest"):
    TestDatabase.scratch("attestation_referrer_delete") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seeded(database)
        val source = sourceOf(database, old)
        val report =
          database.transactor.read(referrer.report(source, Vector(old), Set.empty)).getOrElse(fail("report"))
        assertEquals(
          report.counts.map(c => (c.part, c.rows)),
          Vector((Deletion.Part.Attestations, Deletion.Rows(1)), (Deletion.Part.AttestationsOf, Deletion.Rows(3)))
        )
        val _ = database.transactor.write(referrer.deleting(source, Vector(old))).getOrElse(fail("deleting"))
        assertEquals(
          targets(database),
          Vector(
            ("event", "zqev2010_war"),
            ("finding", "zqatt2000_oldx#3"),
            ("event_dating", "fall_of_troy|zqatt2000_old_v2"),
            ("event", "zqev2010_war")
          )
        )
        val after =
          database.transactor.read(referrer.report(source, Vector(old), Set.empty)).getOrElse(fail("report after"))
        assertEquals(after.counts.map(c => (c.part, c.rows)), Vector((Deletion.Part.Attestations, Deletion.Rows(1))))
      }
    }

  test("a rename and a delete through the source service leave no attestation dangling (G102)"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    TestDatabase.scratch("attestation_referrer_service") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seeded(database)
        val here = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        val library = SourceService(
          transactor = database.transactor,
          repository = PostgresSourceRepository(),
          site = SourceService.Site(
            clock = TestComposition.clock,
            passages = TestComposition.passages,
            fullText = Body.Length(60000),
            chunk = Body.Length(4000),
            mentions = ArticleMentions.none,
            ids = Ids(TestComposition.clock, Random(71)),
            origin = here
          ),
          referrers = Source.Referrer.Registry(Vector(referrer))
        )
        val _ = library.rename(citekey = old, to = moved, creator = manual).getOrElse(fail("rename"))
        assertEquals(
          targets(database).filter(_._1 == "finding"),
          Vector(("finding", "zqatt2003_moved#3"), ("finding", "zqatt2000_oldx#3"))
        )
        val _ = library.delete(citekey = moved, mode = Deletion.Mode.Apply, creator = manual).getOrElse(fail("delete"))
        assertEquals(
          targets(database),
          Vector(
            ("finding", "zqatt2000_oldx#3"),
            ("event_dating", "fall_of_troy|zqatt2000_old_v2"),
            ("event", "zqev2010_war")
          )
        )
      }
    }

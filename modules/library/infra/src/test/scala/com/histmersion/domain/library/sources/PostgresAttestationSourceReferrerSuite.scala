package com.histmersion
package domain.library.sources

import domain.catalogue.evidence.Attestation
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.library.Citekey
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.database.{Database, Instance, TestDatabase}

import com.augustnagro.magnum.sql

import munit.FunSuite

final class PostgresAttestationSourceReferrerSuite extends FunSuite:
  private def application: Instance.Holder = Instance.Holder("attestation_source_referrer_suite")

  private val old = Citekey("zqatt2000_old")
  private val other = Citekey("zqatt2001_other")
  private val next = Citekey("zqatt2002_new")
  private val moved = Citekey("zqatt2003_moved")

  private def manual: Creator = Creator.Manual(Creator.Part.Unrecorded)

  private def referrer: PostgresAttestationSourceReferrer = PostgresAttestationSourceReferrer()

  test("goes: the source's findings, outgoing edges and embedded tokens go; the rest stays"):
    val ck = Citekey.rawOf(old)
    val them = Citekey.rawOf(other)
    assert(
      PostgresAttestationSourceReferrer.goes(
        targetType = Attestation.TargetType.Finding,
        targetId = s"$ck#3",
        citekey = ck
      )
    )
    assert(
      !PostgresAttestationSourceReferrer.goes(
        targetType = Attestation.TargetType.Finding,
        targetId = s"${ck}x#3",
        citekey = ck
      )
    )
    assert(
      PostgresAttestationSourceReferrer.goes(
        targetType = Attestation.TargetType.Edge,
        targetId = s"$ck|$them|challenges",
        citekey = ck
      )
    )
    assert(
      !PostgresAttestationSourceReferrer.goes(
        targetType = Attestation.TargetType.Edge,
        targetId = s"$them|$ck|challenges",
        citekey = ck
      )
    )
    assert(
      PostgresAttestationSourceReferrer.goes(
        targetType = Attestation.TargetType.EventDating,
        targetId = s"fall_of_troy|$ck",
        citekey = ck
      )
    )
    assert(
      !PostgresAttestationSourceReferrer.goes(
        targetType = Attestation.TargetType.EventDating,
        targetId = s"fall_of_troy|${ck}_v2",
        citekey = ck
      )
    )
    assert(
      !PostgresAttestationSourceReferrer.goes(targetType = Attestation.TargetType.Event, targetId = ck, citekey = ck)
    )
    assert(
      !PostgresAttestationSourceReferrer.goes(targetType = Attestation.TargetType.Place, targetId = ck, citekey = ck)
    )

  test("replaceToken rewrites only whole citekey tokens"):
    val ck = Citekey.rawOf(old)
    val to = Citekey.rawOf(next)
    assertEquals(PostgresAttestationSourceReferrer.replaceToken(text = s"a|$ck|b", from = ck, to = to), s"a|$to|b")
    assertEquals(PostgresAttestationSourceReferrer.replaceToken(text = s"${ck}_v2", from = ck, to = to), s"${ck}_v2")
    assertEquals(PostgresAttestationSourceReferrer.replaceToken(text = s"x$ck", from = ck, to = to), s"x$ck")
    assertEquals(PostgresAttestationSourceReferrer.replaceToken(text = s"$ck-$ck", from = ck, to = to), s"$ck-$ck")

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
              ($other, 'finding', ${Citekey.rawOf(old) + "#3"}, $creator::jsonb),
              ($other, 'finding', ${Citekey.rawOf(old) + "x#3"}, $creator::jsonb),
              ($other, 'edge', ${Citekey.rawOf(old) + "|" + Citekey.rawOf(other) + "|challenges"}, $creator::jsonb),
              ($other, 'event_dating', ${"fall_of_troy|" + Citekey.rawOf(old)}, $creator::jsonb),
              ($other, 'event_dating', ${"fall_of_troy|" + Citekey.rawOf(old) + "_v2"}, $creator::jsonb),
              ($other, 'event', 'zqev2010_war', $creator::jsonb)""".update.written
      )
    )
    assertEquals(inserted, Right(10))

  private def targets(database: Database): Vector[(String, String)] =
    database.transactor
      .read(
        sql"SELECT target_type, target_id FROM attestations ORDER BY id".query[(String, String)].rows
      )
      .getOrElse(fail("attestations"))

  test("a rename rewrites the pointing attestations and leaves nothing dangling behind the old citekey"):
    TestDatabase.scratch("attestation_referrer_rename") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seeded(database)
        val rename = Rename.of(old, next).getOrElse(fail("rename"))
        val written = database.transactor.write(referrer.renamed(rename, rename.shortForms.toSet, manual))
        val renamed = written.getOrElse(fail("renamed"))
        assertEquals(
          renamed.columns.map(c => (c.table, c.rows)),
          Vector(
            (Source.Referrer.Table("attestations.target_id (finding)"), Rename.Count.of(1)),
            (Source.Referrer.Table("attestations.target_id (edge, event_dating)"), Rename.Count.of(2))
          )
        )
        val ck = Citekey.rawOf(old)
        val to = Citekey.rawOf(next)
        assertEquals(
          targets(database),
          Vector(
            ("event", "zqev2010_war"),
            ("finding", s"$to#3"),
            ("finding", s"${ck}x#3"),
            ("edge", s"$to|${Citekey.rawOf(other)}|challenges"),
            ("event_dating", s"fall_of_troy|$to"),
            ("event_dating", s"fall_of_troy|${ck}_v2"),
            ("event", "zqev2010_war")
          )
        )
        val source = database.transactor
          .read(PostgresSourceRepository().find(old))
          .getOrElse(fail("source")) match
          case Some(found) => found
          case None        => fail("the old source vanished")
        val report = database.transactor
          .read(referrer.report(source, Vector(old), Set.empty))
          .getOrElse(fail("report"))
        assertEquals(
          report.counts.map(c => (c.part, c.rows)),
          Vector((Deletion.Part.Attestations, Deletion.Rows.of(1)))
        )
      }
    }

  test("a deletion reports and removes the pointing attestations, keeping the rest"):
    TestDatabase.scratch("attestation_referrer_delete") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seeded(database)
        val source = database.transactor
          .read(PostgresSourceRepository().find(old))
          .getOrElse(fail("source")) match
          case Some(found) => found
          case None        => fail("the old source vanished")
        val report = database.transactor
          .read(referrer.report(source, Vector(old), Set.empty))
          .getOrElse(fail("report"))
        assertEquals(
          report.counts.map(c => (c.part, c.rows)),
          Vector((Deletion.Part.Attestations, Deletion.Rows.of(1)), (Deletion.Part.AttestationsOf, Deletion.Rows.of(3)))
        )
        val _ = database.transactor.write(referrer.deleting(source, Vector(old))).getOrElse(fail("deleting"))
        val ck = Citekey.rawOf(old)
        assertEquals(
          targets(database),
          Vector(
            ("event", "zqev2010_war"),
            ("finding", s"${ck}x#3"),
            ("event_dating", s"fall_of_troy|${ck}_v2"),
            ("event", "zqev2010_war")
          )
        )
        val after = database.transactor
          .read(referrer.report(source, Vector(old), Set.empty))
          .getOrElse(fail("report after"))
        assertEquals(after.counts.map(c => (c.part, c.rows)), Vector((Deletion.Part.Attestations, Deletion.Rows.of(1))))
      }
    }

  test("a rename and a delete through the source service leave no attestation dangling (G102)"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    TestDatabase.scratch("attestation_referrer_service") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seeded(database)
        val library = SourceService(
          transactor = database.transactor,
          repository = PostgresSourceRepository(),
          site = Samples.site,
          referrers = Source.Referrer.Registry(Vector(referrer))
        )
        val _ = library.rename(citekey = old, to = moved, creator = manual).getOrElse(fail("rename"))
        val ck = Citekey.rawOf(old)
        val to = Citekey.rawOf(moved)
        assertEquals(
          targets(database).filter(_._1 == "finding"),
          Vector(("finding", s"$to#3"), ("finding", s"${ck}x#3"))
        )
        val _ = library.delete(citekey = moved, mode = Deletion.Mode.Apply, creator = manual).getOrElse(fail("delete"))
        assertEquals(
          targets(database),
          Vector(
            ("finding", s"${ck}x#3"),
            ("event_dating", s"fall_of_troy|${ck}_v2"),
            ("event", "zqev2010_war")
          )
        )
      }
    }

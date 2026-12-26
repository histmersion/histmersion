package com.histmersion
package domain.library.acquisition

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import util.database.{Instance, TestDatabase}
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

import java.time.{Clock, Instant, ZoneOffset}

final class PostgresCandidateServiceSuite extends CandidateServiceContract:
  protected def withService[A](clock: Clock)(use: CandidateService => Granted.LibraryWrite ?=> A): A =
    TestDatabase.scratch("a4_candidates", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("a4-candidate-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val _ = database.transactor
          .write {
            val _ = sql"""INSERT INTO goals (slug, title, creator) VALUES
            (${"a4-goal"}, ${"Synthetic goal"}, ${"{\"kind\":\"unknown\"}"}::jsonb),
            (${"a4-other"}, ${"Other synthetic goal"}, ${"{\"kind\":\"unknown\"}"}::jsonb)""".update.written
            Right(())
          }
          .getOrElse(fail("goals fixture"))
        use(CandidateService(database.transactor, PostgresCandidateRepository(), clock))(using
          Granted.LibraryWrite(Principal.Local)
        )
      }
    }

  test("master's stored last_error shapes read back whole and survive a watch written again unchanged"):
    val stored = Vector(
      "europepmc" ->
        """[{"group":"Stored","case":"Unrecognised","data":{"text":"europepmc search failed: unexpected end of input"},"text":"europepmc search failed: unexpected end of input"}]""",
      "core" ->
        """[{"group":"Upstream","case":"Http","data":{"upstream":"core","url":"https://api.core.ac.uk/v3/search/works","status":429,"body":"{\"message\":\"rate limited\"}","at":[]},"text":"core answered HTTP 429 at https://api.core.ac.uk/v3/search/works — {\"message\":\"rate limited\"}"}]""",
      "crossref" ->
        """[{"group":"Upstream","case":"Unasked","data":{"why":{"group":"Stored","case":"Unrecognised","data":{"text":"CORE asked to wait until 2025-11-10T00:00:00Z"},"text":"CORE asked to wait until 2025-11-10T00:00:00Z"}},"text":"not asked this sweep — CORE asked to wait until 2025-11-10T00:00:00Z"}]""",
      "openalex" ->
        """[{"group":"Upstream","case":"Unreachable","data":{"upstream":"core","url":"https://api.core.ac.uk/v3/search/works","reported":"java.io.IOException: connection reset","at":[]},"text":"cannot reach core at https://api.core.ac.uk/v3/search/works — java.io.IOException: connection reset"},{"group":"Stored","case":"Unrecognised","data":{"text":"second entry"},"text":"second entry"}]"""
    )
    val clock = Clock.fixed(Instant.parse("2026-12-23T15:20:00Z"), ZoneOffset.UTC)
    TestDatabase.scratch("m9_watch_errors", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("m9-watch-errors")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val _ = database.transactor
          .write {
            val _ = sql"""INSERT INTO goals (slug, title, creator) VALUES
              (${"zq-walls"}, ${"Walls"}, ${"{\"kind\":\"unknown\"}"}::jsonb)""".update.written
            stored.foreach { (index, error) =>
              val _ = sql"""INSERT INTO candidate_watches
                (goal, kind, subject, index_name, watermark, last_run, last_error, last_found, creator)
                VALUES (${"zq-walls"}, ${"query"}, ${"walls of jericho"}, $index, NULL,
                  TIMESTAMPTZ '2026-12-22 03:00:00+00', $error::jsonb, 0, ${"{\"kind\":\"unknown\"}"}::jsonb)""".update.written
            }
            Right(())
          }
          .getOrElse(fail("watch rows"))
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        val service = CandidateService(database.transactor, PostgresCandidateRepository(), clock)
        val read = service.watches(Worklist.Goal("zq-walls")).fold(problems => fail(problems.toString), identity)
        assertEquals(
          read.map(_.key.index),
          Vector(
            Candidate.Index("core"),
            Candidate.Index("crossref"),
            Candidate.Index("europepmc"),
            Candidate.Index("openalex")
          )
        )
        assertEquals(read.map(_.watermark), Vector.fill(4)(None))
        assertEquals(
          read.map(_.lastError.fold(Vector.empty)(_.toVector.map(issue => (issue.group, issue.kind)))),
          Vector(
            Vector(AcquisitionIssue.Group("Upstream") -> AcquisitionIssue.Kind("Http")),
            Vector(AcquisitionIssue.Group("Upstream") -> AcquisitionIssue.Kind("Unasked")),
            Vector(AcquisitionIssue.Group("Stored") -> AcquisitionIssue.Kind("Unrecognised")),
            Vector(
              AcquisitionIssue.Group("Upstream") -> AcquisitionIssue.Kind("Unreachable"),
              AcquisitionIssue.Group("Stored") -> AcquisitionIssue.Kind("Unrecognised")
            )
          )
        )
        read.foreach(watch => service.record(watch).fold(problems => fail(problems.toString), _ => ()))
        val kept = database.transactor.read(stored.map { (index, error) =>
          sql"""SELECT last_error = $error::jsonb FROM candidate_watches
            WHERE goal = ${"zq-walls"} AND index_name = $index"""
            .query[Boolean]
            .rows
            .fold(problems => fail(problems.toString), identity)
        })
        assertEquals(kept, Vector.fill(4)(Vector(true)))
      }
    }

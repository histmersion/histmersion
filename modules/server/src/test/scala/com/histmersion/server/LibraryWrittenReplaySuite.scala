package com.histmersion.server

import com.augustnagro.magnum.sql
import com.histmersion.domain.library.oracle.LibraryOracle
import com.histmersion.util.database.{Database, Instance, TestDatabase}
import com.histmersion.util.database.Sql.rows
import munit.FunSuite
import scala.concurrent.duration.Duration
import sttp.client4.{basicRequest, SyncBackend}
import sttp.model.{Method, Uri}

final class LibraryWrittenReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  private def blocks: Vector[OracleAnswer.Block] = OracleAnswer.blocks(LibraryOracle.resource("written.txt"))

  private def named(database: Database): Map[String, String] =
    database.transactor
      .read(
        sql"""SELECT uid::text, 'source:' || citekey FROM sources
              UNION ALL SELECT uid::text, 'finding:' || id FROM findings
              UNION ALL SELECT DISTINCT origin::text, 'origin-of:zqeps1999_cited' FROM sources"""
          .query[(String, String)]
          .rows
      )
      .fold(problems => fail(problems.toString), _.toMap)

  private def sent(backend: SyncBackend, port: Int, request: LibraryWrittenSteps.Request): (Int, String) =
    val answer = basicRequest
      .method(Method(request.method), Uri.unsafeParse(s"http://127.0.0.1:$port${request.path}"))
      .header("Content-Type", "application/json")
      .body(request.body)
      .send(backend)
    (answer.code.code, answer.body.merge)

  private def linked(database: Database): (Set[(String, String, String)], Set[(String, String, String)]) =
    database.transactor
      .read(
        for
          stored <- sql"SELECT src, dst, kind FROM edges".query[(String, String, String)].rows
          parked <- sql"SELECT src, dst, kind FROM unresolved_edges".query[(String, String, String)].rows
        yield (stored.toSet, parked.toSet)
      )
      .fold(problems => fail(problems.toString), identity)

  private def replayed: (Vector[String], (Set[(String, String, String)], Set[(String, String, String)])) =
    TestDatabase.scratch("writtenreplay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("library-written-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        LibraryOracleServer.served(database) { (client, port) =>
          val mismatches = blocks.flatMap { block =>
            LibraryWrittenSteps.request(block.name).flatMap { request =>
              val (status, body) = sent(client, port, request)
              val actual = OracleAnswer(named(database)).of(status, body)
              LibraryWrittenReplay.expected(block.name) match
                case LibraryWrittenReplay.Expected.Same if actual != block.answer =>
                  Some(s"${block.name}\n--- master\n${block.answer}\n--- next\n$actual")
                case LibraryWrittenReplay.Expected.Without(fields, _) =>
                  val trimmed = LibraryWrittenReplay.trimmed(block.answer, fields)
                  val ours = LibraryWrittenReplay.trimmed(actual, fields)
                  Option.when(ours != trimmed)(s"${block.name}\n--- master, trimmed\n$trimmed\n--- next\n$ours")
                case LibraryWrittenReplay.Expected.SameStatus(_) if actual.take(4) != block.answer.take(4) =>
                  Some(s"${block.name}: master answered ${block.answer.take(3)}, next ${actual.take(3)}")
                case LibraryWrittenReplay.Expected.Same | LibraryWrittenReplay.Expected.SameStatus(_) |
                    LibraryWrittenReplay.Expected.NotYet(_) =>
                  None
            }
          }
          (mismatches, linked(database))
        }
      }
    }

  test("master's writes in written.txt are answered by next as master answered them, over HTTP"):
    val (mismatches, (stored, parked)) = replayed
    assertEquals(mismatches.mkString("\n\n"), "")
    assertEquals(
      stored,
      Set(
        ("zqalpha1990_tell", "zqbeta2001_cove", "references"),
        ("zqbeta2001_cove", "zqalpha1990_tell", "refutes"),
        ("zqgamma1975_kings", "zqalpha1990_tell", "superseded_by"),
        ("zqdelta2010_gone", "zqalpha1990_tell", "cites")
      )
    )
    assertEquals(
      parked,
      Set(
        ("zqalpha1990_tell", "zq_article", "references"),
        ("zqalpha1990_tell", "zqgamma1975", "challenges")
      )
    )

  test("every step of written.txt is written alike, with master's status for a recorded reason, or not yet"):
    val counted = blocks
      .map(block => LibraryWrittenReplay.expected(block.name))
      .groupMapReduce {
        case LibraryWrittenReplay.Expected.Same          => "same"
        case LibraryWrittenReplay.Expected.Without(_, _) => "without"
        case LibraryWrittenReplay.Expected.SameStatus(_) => "status"
        case LibraryWrittenReplay.Expected.NotYet(_)     => "not yet"
      }(_ => 1)(_ + _)
    assertEquals(counted, LibraryWrittenReplay.counted)
    assertEquals(
      blocks.filter(block => LibraryWrittenSteps.request(block.name).isDefined).map(_.name),
      blocks
        .filter(block =>
          LibraryWrittenReplay.expected(block.name) match
            case LibraryWrittenReplay.Expected.NotYet(_) => false
            case LibraryWrittenReplay.Expected.Same | LibraryWrittenReplay.Expected.Without(_, _) |
                LibraryWrittenReplay.Expected.SameStatus(_) =>
              true
        )
        .map(_.name)
    )

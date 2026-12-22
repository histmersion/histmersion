package com.histmersion
package util.jobs.stored

import domain.kernel.entity.Id
import domain.kernel.principal.{Principal, SystemRole, User}
import kernel.Newtype
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.util.UUID

final class StoredStarterSuite extends FunSuite:
  import StoredStarterSuite.Written

  private def continuation: RunJobs.Continuation = RunJobs.Continuation(
    RunJobs.Continuation.Seq(3),
    RunJobs.Continuation.Name("ingest"),
    RunJobs.Document("{\"completed\":1}"),
    Vector(RunJobs.Document("{\"doi\":\"10.5555/zq.first\"}"))
  )

  test("the stored starter round trips every principal without involving attribution"):
    val person = Principal.Person(Id.of[User](UUID.fromString("00000000-0000-7000-8000-000000000001")))
    (Vector(Principal.Local, Principal.Anonymous, person) ++ SystemRole.values.map(Principal.System(_))).foreach {
      principal =>
        assertEquals(StoredStarter.Document.read(StoredStarter.Document.of(principal)), Some(principal))
    }

  test("a system starter whose role is no longer known is refused, never read as another principal"):
    val written = StoredStarter.Document.of(Principal.System(SystemRole.Autopilot))
    val renamed = StoredStarter.Document.lift.carried(
      Written.of(Written.text(written).replace("\"autopilot\"", "\"retired-role\""))
    )
    assertNotEquals(renamed, written)
    assertEquals(StoredStarter.Document.read(renamed), None)

  test("a missing or incompatible stored identity is refused without a principal fallback"):
    Vector(
      StoredStarter.Document("{}"),
      StoredStarter.Document("{\"principal\":null}"),
      StoredStarter.Document("{\"principal\":{\"type\":\"Unknown\"}}"),
      StoredStarter.Document("not JSON")
    ).foreach(document => assertEquals(StoredStarter.Document.read(document), None))

  test("a private continuation round trips beside the starter and clearing it retains the legacy identity shape"):
    val document = StoredStarter.Document.detail(Some(Principal.Local), Some(continuation)).getOrElse(fail("detail"))
    assertEquals(StoredStarter.Document.read(document), Some(Principal.Local))
    assertEquals(
      StoredStarter.Document.decoded(document),
      Some(StoredStarter.Decoded(Some(Principal.Local), Some(continuation)))
    )
    assertEquals(
      StoredStarter.Document.detail(Some(Principal.Local), None),
      Some(StoredStarter.Document.of(Principal.Local))
    )

  test("a continuation can retain a run with no starter while a completely absent detail remains absent"):
    val document = StoredStarter.Document.detail(None, Some(continuation)).getOrElse(fail("detail"))
    assertEquals(StoredStarter.Document.read(document), None)
    assertEquals(StoredStarter.Document.decoded(document), Some(StoredStarter.Decoded(None, Some(continuation))))
    assertEquals(StoredStarter.Document.detail(None, None), None)

  test("malformed continuation state or write JSON refuses the entire detail without a principal fallback"):
    Vector(
      continuation.modify(_.output).setTo(RunJobs.Document("not JSON")),
      continuation.modify(_.writes).setTo(Vector(RunJobs.Document("not JSON")))
    ).foreach(frame =>
      val document = StoredStarter.Document.detail(Some(Principal.Local), Some(frame)).getOrElse(fail("detail"))
      assertEquals(StoredStarter.Document.decoded(document), None)
      assertEquals(StoredStarter.Document.read(document), None)
    )

  test("an incomplete or null continuation refuses decoding instead of inventing cursor fields"):
    Vector(
      StoredStarter.Document("{\"continuation\":{}}"),
      StoredStarter.Document(
        "{\"continuation\":{\"seq\":3,\"name\":\"ingest\",\"output\":null,\"writes\":[],\"offset\":0}}"
      ),
      StoredStarter.Document(
        "{\"continuation\":{\"seq\":3,\"name\":\"ingest\",\"output\":\"{}\",\"writes\":[null],\"offset\":0}}"
      ),
      StoredStarter.Document(
        "{\"continuation\":{\"seq\":3,\"name\":\"ingest\",\"output\":\"{}\",\"writes\":[],\"offset\":-1}}"
      ),
      StoredStarter.Document("null")
    ).foreach(document => assertEquals(StoredStarter.Document.decoded(document), None))

  test("continuation offsets are bounded by their inputs and cannot overflow when advanced"):
    val start = RunJobs.Continuation.Offset.start
    assertEquals(RunJobs.Continuation.Offset.next(start), Some(RunJobs.Continuation.Offset(1)))
    assertEquals(RunJobs.Continuation.Offset.next(RunJobs.Continuation.Offset(Int.MaxValue)), None)
    assertEquals(RunJobs.Continuation.Offset.remaining(start, Vector("a", "b")), Some(Vector("a", "b")))
    assertEquals(
      RunJobs.Continuation.Offset.remaining(RunJobs.Continuation.Offset(1), Vector("a", "b")),
      Some(Vector("b"))
    )
    assertEquals(RunJobs.Continuation.Offset.remaining(RunJobs.Continuation.Offset(3), Vector("a", "b")), None)

object StoredStarterSuite:
  private[stored] object Written extends Newtype[String, Pure]:
    def text(document: StoredStarter.Document): String = unwrap(lift.carried(document))
    def of(raw: String): T = carry(raw)

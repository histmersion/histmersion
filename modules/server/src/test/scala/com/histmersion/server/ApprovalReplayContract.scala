package com.histmersion
package server

import domain.automation.approvals.{ApprovalService, DecisionPolicy}
import domain.automation.subjects.{Approval, OpenWork, Subject}
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.Source
import kernel.Newtype
import kernel.boundary.text.Show
import kernel.boundary.text.Show.shown
import util.database.stored.StoredCreator

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import munit.{Assertions, FunSuite}

abstract class ApprovalReplayContract extends FunSuite:
  import ApprovalReplayContract.actual
  protected def withWorld[A](use: ApprovalEffectsContract.World => A): A
  private given Creator = ApprovalServiceContract.creator
  private inline given granted: Granted[Permission.ResearchWrite] = Granted.ResearchWrite(Principal.Local)
  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)
  private def key: Citekey = Citekey("zzagent2019_tin")
  private def kind: Approval.Kind = Approval.Kind("status-change")
  private def fields = Vector(
    "id",
    "job_id",
    "seq",
    "kind",
    "subject",
    "proposal",
    "state",
    "creator",
    "created_at",
    "decided_at",
    "note",
    "result",
    "citekey",
    "status",
    "current_status",
    "edge_kind",
    "target"
  )
  private def expected(heading: String): Vector[Map[String, Json]] =
    AutomationLedger
      .blocks(DataOracle.resource("m9/frozen/automation/runs/AgentEngineSuite.txt"))
      .find(_._1 == heading)
      .getOrElse(fail("missing approval capture"))
      ._2
      .linesIterator
      .filter(_.startsWith("approvals "))
      .map { line =>
        val row = DataOracle.json(line.drop(10))
        fields.map(field => field -> ApprovalReplayContract.canonical(DataOracle.field(row, field))).toMap
      }
      .toVector
  private object Document extends Newtype[String, Pure]:
    def payload(json: Json): ApprovalService.Payload = ApprovalService.Payload.lift.carried(carry(writeToString(json)))
  private def proposal(status: OpenWork.Text, current: OpenWork.Text): ApprovalService.Proposed =
    ApprovalService.Proposed(
      kind,
      Subject("zzagent2019_tin"),
      None,
      None,
      Document.payload(
        Json.obj(
          "citekey" -> Json.fromString(key.shown),
          "edgeKind" -> Json.Null,
          "evidence" -> Json.fromString("e"),
          "kind" -> Json.fromString(kind.shown),
          "quote" -> Json.Null,
          "status" -> Json.fromString(status.shown),
          "target" -> Json.Null
        )
      ),
      ApprovalService.Details(
        citekey = Some(Subject("zzagent2019_tin")),
        status = Some(status),
        current = Some(current),
        edgeKind = None,
        target = None
      )
    )

  test("frozen approval rows: approve once, conflict on repetition, then reject without changing the owner"):
    withWorld { world =>
      val _ = value(
        world.sources.put(key, ApprovalEffectsContract.source, summon[Creator])(using
          Granted.LibraryWrite(Principal.Local)
        )
      )
      val effects = ApprovalEffectsContract.effects(world, libraryWrite = true)
      val opened = value(world.approvals.open(proposal(OpenWork.Text("contested"), OpenWork.Text("unassessed"))))
      val approved = value(
        world.approvals.decide(
          opened.id,
          ApprovalService.Decision.Approve,
          Some(ApprovalService.Note("checked the rebuttal"))
        )(effects)
      )
      assert(world.approvals.decide(opened.id, ApprovalService.Decision.Reject, None)(effects).isLeft)
      assertEquals(world.approvals.found(opened.id), Right(approved))
      val next = value(world.approvals.open(proposal(OpenWork.Text("debunked"), OpenWork.Text("contested"))))
      val _ = value(world.approvals.decide(next.id, ApprovalService.Decision.Reject, None)(effects))
      assertEquals(
        value(world.approvals.snapshot).map(actual),
        expected(
          "approvals: approving applies the change once, a second decision is a conflict, rejecting changes nothing"
        )
      )
      ApprovalReplayContract.assertCurrent(
        "approvals: approving applies the change once, a second decision is a conflict, rejecting changes nothing",
        value(world.approvals.snapshot)
      )
      assertEquals(world.sources.get(key).map(_.status), Right(Source.Status.Contested))
    }

  test("frozen approval rows: a configured automatic proposal records the applied owner effect"):
    withWorld { world =>
      val _ = value(
        world.sources.put(key, ApprovalEffectsContract.source, summon[Creator])(using
          Granted.LibraryWrite(Principal.Local)
        )
      )
      val policy = DecisionPolicy(automatic = Set(kind), Set.empty, authority = Set(kind), None)
      val _ = value(
        world.approvals.propose(proposal(OpenWork.Text("debunked"), OpenWork.Text("unassessed")), policy)(
          ApprovalEffectsContract.effects(world, libraryWrite = true)
        )
      )
      assertEquals(
        value(world.approvals.snapshot).map(actual),
        expected("approvals configured auto are applied at once and recorded already approved")
      )
      ApprovalReplayContract.assertCurrent(
        "approvals configured auto are applied at once and recorded already approved",
        value(world.approvals.snapshot)
      )
      assertEquals(world.sources.get(key).map(_.status), Right(Source.Status.Debunked))
    }

object ApprovalReplayContract:
  def assertCurrent(heading: String, rows: Vector[ApprovalService.Record]): Unit =
    val block = AutomationLedger
      .blocks(DataOracle.resource("m9/reference/approval-records.txt"))
      .find(_._1 == heading)
      .getOrElse(throw IllegalArgumentException("missing current-master approval capture"))
      ._2
    val expected = block.linesIterator
      .filter(_.startsWith("approvals "))
      .map { line =>
        val record = DataOracle.json(line.drop(10))
        actual(rows.head).keysIterator
          .filterNot(_ == "creator")
          .map(field => field -> canonical(DataOracle.field(record, field)))
          .toMap
      }
      .toVector
    Assertions.assertEquals(rows.map(row => actual(row).removed("creator")), expected)
  def canonical(json: Json): Json = json match
    case Json.Obj(fields) => Json.obj(fields.fields.sortBy(_._1).map((key, value) => key -> canonical(value))*)
    case Json.Arr(values) => Json.Arr(values.map(canonical))
    case Json.Null | Json.Bool(_) | Json.Num(_) | Json.Str(_) => json
  private def optional[A: Show](value: Option[A]): Json =
    value.fold[Json](Json.Null)(entry => Json.fromString(entry.shown))
  def actual(row: ApprovalService.Record): Map[String, Json] =
    val details = row.proposed.details
    Map(
      "id" -> Json.fromString("ID"),
      "job_id" -> row.proposed.run.fold[Json](Json.Null)(_ => Json.fromString("UUID")),
      "seq" -> row.proposed.seq.fold[Json](Json.Null)(seq => DataOracle.json(seq.shown)),
      "kind" -> Json.fromString(row.proposed.kind.shown),
      "subject" -> (if details.citekey.nonEmpty then Json.Null else Json.fromString(row.proposed.subject.shown)),
      "proposal" -> DataOracle.json(row.proposed.payload.shown),
      "state" -> Json.fromString(row.state.wire.shown),
      "creator" -> Json.obj(
        DataOracle
          .json(StoredCreator.written(row.creator).shown)
          .asObject
          .toVector
          .flatMap(_.fields)
          .filterNot(_._2.isNull)*
      ),
      "created_at" -> Json.fromString("TS"),
      "decided_at" -> row.decided.fold[Json](Json.Null)(_ => Json.fromString("TS")),
      "note" -> optional(row.note),
      "result" -> optional(row.result),
      "citekey" -> optional(details.citekey),
      "status" -> optional(details.status),
      "current_status" -> optional(details.current),
      "edge_kind" -> optional(details.edgeKind),
      "target" -> optional(details.target)
    ).map((key, value) => key -> canonical(value))

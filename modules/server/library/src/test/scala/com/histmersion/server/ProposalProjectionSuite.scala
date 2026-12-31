package com.histmersion
package server

import api.library.acquisition.Research
import domain.automation.stored.{AdditionalProposal, WorkProposal}
import domain.automation.subjects.{Approval, OpenWork, OpenWorkService}
import domain.library.acquisition.OpenWorkControllers
import domain.library.acquisition.Worklist
import kernel.Newtype
import util.database.SharedState
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class ProposalProjectionSuite extends FunSuite:
  private def selection: String =
    """{"query":null,"topics":["zq"],"tags":[],"status":[],"places":[],"authors":[],"from":null,"to":null,"extraQueries":[]}"""
  private def proposals: Vector[(String, String, String)] = Vector(
    (
      "article-filter",
      "filter",
      s"""{"slug":"zqa_article","filter":$selection,"rationale":"Zq evidence","total":3,"cited":1,"citedIn":1,"missed":[],"sample":[]}"""
    ),
    (
      "article-plan",
      "articles",
      s"""{"goal":"zqa-goal","rationale":"Zq evidence","articles":[{"slug":"zqa_article","title":"Synthetic article","kind":"article","filter":$selection,"why":"Synthetic reason","hits":3,"overlap":0.25,"overlapWith":null}],"dropped":[]}"""
    ),
    (
      "article-publish",
      "article",
      """{"slug":"zqa_article","mode":"create","title":"Synthetic article","kind":"article","text":"Synthetic body","summary":"Zq evidence","section":null,"cited":["zqa_source"],"notUsed":[],"problems":[],"filter":"Synthetic filter","reasons":[{"citekey":"zqa_unused","reason":"Synthetic reason"}]}"""
    ),
    (
      "hint-effect",
      "hintEffect",
      """{"managerId":"synthetic-manager","hint":1,"text":"Zq evidence","effect":{"action":"pause","targets":[],"tag":null,"topic":null,"goal":null,"until":null,"untilSource":null,"priority":null,"config":null},"by":"person","why":""}"""
    )
  )

  private def field(json: Json, name: String): Json = json.asObject.flatMap(_(name)).getOrElse(fail(name))
  private def approval(kind: String, document: String): Research.Approval =
    val named = Approval.Kind.lift.carried(Text.of(kind))
    val payload = AdditionalProposal.read(named, document).getOrElse(fail("stored proposal"))
    val decision = OpenWorkServiceContract
      .decision(OpenWork.ApprovalId(1), OpenWorkServiceContract.before, None)
      .modify(_.kind)
      .setTo(named)
      .modify(_.payload)
      .setTo(Some(payload))
      .modify(_.evidence)
      .setTo(payload.evidence)
    val state = OpenWork.Snapshot(Vector(decision), Vector.empty, Vector.empty)
    val controllers = OpenWorkControllers(OpenWorkService.InMemory(SharedState(state)), Live.fixed(Set.empty))
    controllers
      .read(Worklist.Time.lift.carried(OpenWorkServiceContract.now), None, None)
      .fold(_ => fail("read"), identity) match
      case Vector((Research.Item.Decision(approval, _), _)) => approval
      case _                                                => fail("decision")

  test("every structured approval proposal survives its stored and wire shapes without losing fields"):
    proposals.foreach { (kind, key, document) =>
      val rendered = readFromString[Json](writeToString(approval(kind = kind, document = document)))
      assertEquals(field(rendered, key), readFromString[Json](document), kind)
      assertEquals(field(rendered, "evidence"), Json.fromString("Zq evidence"), kind)
      assertEquals(field(rendered, "createdAt"), Json.fromString("2026-12-12T10:00:00Z"), kind)
    }

  test("hint configuration retains automatic approval, role models and its complete nullable shape"):
    val (_, _, document) = proposals.lastOption.getOrElse(fail("hint"))
    val configured = document.replace(
      "\"config\":null",
      "\"config\":{\"autoApprove\":true,\"models\":[{\"role\":\"planner\",\"model\":\"synthetic:model\"}]}"
    )
    val rendered = readFromString[Json](writeToString(approval(kind = "hint-effect", document = configured)))
    val config = field(field(field(rendered, "hintEffect"), "effect"), "config")
    assertEquals(field(config, "autoApprove"), Json.True)
    assertEquals(field(config, "models"), readFromString[Json]("""[{"role":"planner","model":"synthetic:model"}]"""))
    assertEquals(config.asObject.map(_.fields.size), Some(24))

  test("malformed structured proposals and unknown kinds refuse decoding"):
    proposals.foreach { (kind, _, _) =>
      assertEquals(AdditionalProposal.read(Approval.Kind.lift.carried(Text.of(kind)), "{}"), None)
    }
    assertEquals(AdditionalProposal.read(Approval.Kind("unknown"), "{}"), None)

  test("paused run responsibility follows the structured quota cause"):
    val quota = """[{"group":"Run","case":"Halted","text":"Synthetic stop","data":{"cause":"plan-quota"}}]"""
    val ordinary = """[{"group":"Run","case":"Halted","text":"plan-quota mentioned in prose","data":null}]"""
    assertEquals(WorkProposal.issues(quota).map(_.map(_.actor)), Some(Vector(OpenWork.Actor.Agents)))
    assertEquals(WorkProposal.issues(ordinary).map(_.map(_.actor)), Some(Vector(OpenWork.Actor.Owner)))
    assertEquals(WorkProposal.issues("[{}]"), None)

  test("manager overrides take precedence over automatic approval modes"):
    val base = OpenWorkServiceContract.decision(OpenWork.ApprovalId(1), OpenWorkServiceContract.before, None)
    val decisions = Vector(
      base.modify(_.kind).setTo(Approval.Kind("goal-plan")),
      base
        .modify(_.kind)
        .setTo(Approval.Kind("goal-plan"))
        .modify(_.checked)
        .setTo(Some(OpenWork.Flag(literal = false))),
      base
        .modify(_.kind)
        .setTo(Approval.Kind("article-plan"))
        .modify(_.checked)
        .setTo(Some(OpenWork.Flag(literal = true))),
      base
    )
    val controllers = OpenWorkControllers(
      OpenWorkService.InMemory(SharedState(OpenWork.Snapshot(decisions, Vector.empty, Vector.empty))),
      Live.fixed(Set(Approval.Kind("goal-plan"), Approval.Kind("edge")))
    )
    assertEquals(
      controllers.read(Worklist.Time.lift.carried(OpenWorkServiceContract.now), None, None).map(_.map(_._2)),
      Right(Vector(Worklist.Actor.Agents, Worklist.Actor.Person, Worklist.Actor.Agents, Worklist.Actor.Person))
    )

  private object Text extends Newtype[String, Pure]:
    def of(value: String): T = carry(value)

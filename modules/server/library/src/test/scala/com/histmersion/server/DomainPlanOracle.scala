package com.histmersion
package server

import api.data.exchange.Merge
import util.data.exchange.{MergePlanner, PlanQuestions}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.Assertions.*

final case class DomainPlanOracle(names: Map[String, String], titleInIds: Boolean = false):
  def answer(value: MergePlanner.Result, resolutions: Vector[PlanQuestions.Answer]): String =
    formatted(MergeOracleView.plan(value, resolutions))

  def wire(value: Merge.Plan, shape: Json): String =
    val actual = DataOracle.json(writeToString(value))
    val fields = actual.asObject.getOrElse(fail("wire plan object"))
    assert(fields("template").flatMap(_.asString).exists(_.contains("resolve:")))
    assertEquals(fields("ok").flatMap(_.asBoolean), Some(value.problems.isEmpty && value.resolutionErrors.isEmpty))
    val projected = Json.Obj(JsonObject(fields.fields.filterNot((name, _) => Set("template", "ok")(name))))
    formatted(DomainPlanOracle.optionals(actual = projected, expected = shape))

  private def formatted(plan: Json): String =
    val masked: Json = Json.Obj(JsonObject(plan.asObject.get.fields.map {
      case ("planHash", _) => "planHash" -> Json.fromString("DIGEST")
      case other           => other
    }))
    val encoded = normal(plan, Map.empty).of(200, writeToString(masked))
    "200 " + OracleAnswer.laidOut(OracleAnswer.sorted(ordered(DataOracle.json(encoded.drop(4)))))

  def template(plan: Merge.Plan): String =
    val rendered = normal(DataOracle.json(writeToString(plan)), Map.empty)
      .tool(plan.template.toString)
      .replace(s"— plan ${plan.planHash.toString}", "— plan PLAN")
    val lines = rendered.linesIterator.toVector
    val start = lines.indexOf("resolve:") + 1
    if start == 0 then rendered else (lines.take(start) ++ lines.drop(start).sorted).mkString("", "\n", "\n")

  def readback(plan: Merge.Plan, value: Merge.Resolution, shape: Json): String =
    val complete = DomainPlanOracle.optionals(actual = DataOracle.json(writeToString(value)), expected = shape)
    val normalized = normal(DataOracle.json(writeToString(plan)), Map.empty).of(200, writeToString(complete)).drop(4)
    OracleAnswer.laidOut(OracleAnswer.sorted(ordered(DataOracle.json(normalized))))

  private def normal(plan: Json, more: Map[String, String]): OracleAnswer =
    val metadata = DataOracle.array(plan, "issues").map { issue =>
      val id = DataOracle.text(issue, "id")
      val label = Vector("right", "left")
        .flatMap(side => issue.asObject.flatMap(_(side)).flatMap(_.asObject).flatMap(_("label")).flatMap(_.asString))
        .headOption
        .getOrElse("?")
      val title = DataOracle.text(issue, "title")
      val suffix = if titleInIds then s":${title.take(40)}" else ""
      (id, s"${id.take(1)}-issue:${DataOracle.text(issue, "kind")}:$label$suffix", title)
    }
    val issues = metadata
      .groupBy(_._2)
      .toVector
      .flatMap { group =>
        if group._2.size == 1 then group._2.map(value => value._1 -> group._1)
        else group._2.sortBy(_._3).zipWithIndex.map((value, index) => value._1 -> s"${group._1}#${index + 1}")
      }
      .toMap
    OracleAnswer(names ++ issues ++ more)

  private def ordered(value: Json): Json = value match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.map { (name, value) =>
        val nested = ordered(value)
        val selected =
          if Set("issues", "resolve", "resolutions", "resolutionErrors", "problems", "decisions", "remembered")(name)
          then
            nested.asArray.fold(nested)(values =>
              Json.fromValues(values.sortBy(value => OracleAnswer.laidOut(OracleAnswer.sorted(value))))
            )
          else nested
        name -> selected
      }))
    case Json.Arr(values) => Json.fromValues(values.map(ordered))
    case other            => other

object DomainPlanOracle:
  def optionals(actual: Json, expected: Json): Json = (actual, expected) match
    case (Json.Obj(found), Json.Obj(wanted)) =>
      assertEquals(found.fields.map(_._1).toSet -- wanted.fields.map(_._1).toSet, Set.empty)
      Json.Obj(JsonObject(wanted.fields.map { (name, value) =>
        name -> found(name).fold {
          assertEquals(value, Json.Null, name)
          Json.Null
        }(present => optionals(actual = present, expected = value))
      }))
    case (Json.Arr(found), Json.Arr(wanted)) =>
      assertEquals(found.size, wanted.size)
      Json.fromValues(found.zip(wanted).map((found, wanted) => optionals(actual = found, expected = wanted)))
    case _ => actual

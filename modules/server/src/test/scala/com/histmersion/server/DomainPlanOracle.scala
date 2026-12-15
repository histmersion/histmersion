package com.histmersion
package server

import util.data.exchange.{MergePlanner, PlanQuestions}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

final case class DomainPlanOracle(names: Map[String, String], titleInIds: Boolean = false):
  def answer(value: MergePlanner.Result, resolutions: Vector[PlanQuestions.Answer]): String =
    val plan = MergeOracleView.plan(value, resolutions)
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
      .flatMap { (name, same) =>
        if same.size == 1 then same.map(value => value._1 -> name)
        else same.sortBy(_._3).zipWithIndex.map((value, index) => value._1 -> s"$name#${index + 1}")
      }
      .toMap
    val masked: Json = Json.Obj(JsonObject(plan.asObject.get.fields.map {
      case ("planHash", _) => "planHash" -> Json.fromString("DIGEST")
      case other           => other
    }))
    val encoded = OracleAnswer(names ++ issues).of(200, writeToString(masked))
    "200 " + OracleAnswer.laidOut(OracleAnswer.sorted(ordered(DataOracle.json(encoded.drop(4)))))

  private def ordered(value: Json): Json = value match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.map { (name, value) =>
        val nested = ordered(value)
        val selected = if Set("issues", "problems", "resolutionErrors")(name) then
          nested.asArray.fold(nested)(values =>
            Json.fromValues(values.sortBy(value => OracleAnswer.laidOut(OracleAnswer.sorted(value))))
          )
        else nested
        name -> selected
      }))
    case Json.Arr(values) => Json.fromValues(values.map(ordered))
    case other            => other

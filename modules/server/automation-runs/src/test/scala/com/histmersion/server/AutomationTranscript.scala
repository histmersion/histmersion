package com.histmersion
package server

import domain.automation.agents.{StepAttempt, StepState}
import domain.automation.models.Price
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{writeToString, JsonValueCodec}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

import scala.util.Try

object AutomationTranscript:
  final case class Row(table: String, value: Json)

  private def encoded[A: JsonValueCodec](value: A): Json = DataOracle.json(writeToString(value))
  private def nullable[A: JsonValueCodec](value: Option[A]): Json = value.fold[Json](Json.Null)(encoded(_))
  private def document(value: String): Json = DataOracle.json(value)
  private def optionalDocument(value: Option[String]): Json = value.fold[Json](Json.Null)(document)
  private def objectOf(fields: (String, Json)*): Json = Json.fromJsonObject(JsonObject.fromIterable(fields))
  private def usd(value: Price.Usd): Json =
    val amount = encoded(value).asNumber
      .flatMap(_.toBigDecimal)
      .getOrElse(throw IllegalArgumentException("a stored cost is numeric"))
    Json.fromBigDecimal(amount.setScale(6, BigDecimal.RoundingMode.HALF_UP))

  def models(attempts: Vector[StepAttempt]): Vector[Row] = attempts.flatMap { attempt =>
    val step = Row(
      "agent_steps",
      objectOf(
        "job_id" -> encoded(attempt.run),
        "seq" -> encoded(attempt.checkpoint.seq),
        "attempt" -> encoded(attempt.attempt),
        "name" -> encoded(attempt.checkpoint.name),
        "kind" -> encoded(attempt.kind.wire),
        "status" -> nullable(StepState.wire(attempt.checkpoint.state)),
        "output" -> document(attempt.checkpoint.output.shown),
        "model" -> nullable(attempt.model),
        "actual_model" -> nullable(attempt.actualModel),
        "tokens_in" -> encoded(attempt.usage.input),
        "tokens_out" -> encoded(attempt.usage.output),
        "tokens_cache_read" -> encoded(attempt.usage.cacheRead),
        "tokens_cache_write" -> encoded(attempt.usage.cacheWrite),
        "cost_usd" -> usd(attempt.cost),
        "error" -> optionalDocument(attempt.errorEntries.map(_.shown)),
        "started_at" -> Json.fromString("TS"),
        "finished_at" -> Json.fromString("TS"),
        "would_write" -> optionalDocument(attempt.wouldWrite.map(_.shown)),
        "first_call_tokens" -> nullable(attempt.firstCallTokens),
        "turns" -> nullable(attempt.turns),
        "prompt_hash" -> nullable(attempt.promptHash)
      )
    )
    val messages = attempt.trace.map { message =>
      Row(
        "agent_messages",
        objectOf(
          "job_id" -> encoded(attempt.run),
          "seq" -> encoded(attempt.checkpoint.seq),
          "attempt" -> encoded(attempt.attempt),
          "n" -> encoded(message.n),
          "role" -> encoded(message.role),
          "content" -> nullable(message.content),
          "tool_name" -> nullable(message.tool),
          "tool_input" -> nullable(message.input),
          "tool_result" -> nullable(message.result),
          "latency_ms" -> nullable(message.latency),
          "created_at" -> Json.fromString("TS")
        )
      )
    }
    step +: messages
  }

  def rendered(rows: Vector[Row]): String = rows
    .map(row => row.table + " " + writeToString(masked(row.value, "")))
    .sorted
    .mkString("", "\n", if rows.isEmpty then "" else "\n")

  private def serial(key: String): Boolean =
    key == "id" || key == "ref" || key.endsWith("_id") || key.endsWith("_item") ||
      Set("approval", "item", "hint", "task", "previousVersion", "version", "versionId").contains(key)

  private def masked(value: Json, key: String): Json = value.asObject match
    case Some(fields) =>
      val digest = fields("scheme").flatMap(_.asString).contains("sha256")
      Json.fromJsonObject(JsonObject.fromIterable(fields.fields.sortBy(_._1).map { (name, entry) =>
        name -> masked(entry, if digest && name == "value" then "sha256" else name)
      }))
    case None =>
      value.asArray match
        case Some(values) => Json.fromValues(values.map(entry => masked(entry, key)))
        case None         =>
          value.asString match
            case Some(text) =>
              if key == "sha256" then Json.fromString("SHA")
              else if serial(key) && text.nonEmpty && text.forall(_.isDigit) then Json.fromString("ID")
              else
                val inner = Option
                  .when(text.startsWith("{") || text.startsWith("["))(text)
                  .flatMap(text => Try(DataOracle.json(text)).toOption)
                  .filter(json => json.asObject.isDefined || json.asArray.isDefined)
                Json.fromString(inner.fold(maskedText(text))(json => writeToString(masked(json, key))))
            case None =>
              if value.asNumber.isDefined && Set("latency_ms", "duration_ms", "elapsed_ms", "pid").contains(key) then
                Json.fromString("MS")
              else if value.asNumber.isDefined && serial(key) then Json.fromString("ID")
              else value

  private def maskedText(value: String): String =
    val identified = value
      .replaceAll("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}", "UUID")
      .replaceAll("\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?(Z|[+-]\\d{2}(:?\\d{2})?)?", "TS")
      .replaceAll("\\b\\d{4}-\\d{2}-\\d{2}\\b", "DAY")
      .replaceAll("\\b[0-9a-f]{8}\\b", "RUN")
      .replaceAll("#(\\d+)", "#ID")
      .replaceAll("\\b(approvals?|items?|hints?|tasks?|versions?) (\\d+)\\b", "$1 ID")
      .replaceAll("\\b\\d+ min\\b", "N min")
    if identified.length <= 160 then identified else s"<${DataOracle.digest(identified).take(12)}:${identified.length}>"

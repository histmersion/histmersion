package com.histmersion
package server

import domain.kernel.problem.Problem
import domain.library.LibraryPlan
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Diff3,
  Entry,
  MatchWeights,
  MergePlanner,
  PlanMatches,
  PlanMerge,
  PlanQuestions
}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Instant, ZoneOffset}
import java.time.format.DateTimeFormatter
import java.util.Locale

import scala.util.Try

object MergeOracleView:
  def rows(value: MergePlanner.Result): Vector[String] = value.rows.map { row =>
    val line = row.line
    s"Row(${line.kind.toString},${line.foreign.toString},${line.uid.toString},${Text.raw(line.label)},${Text.raw(line.foreignRev)},${Text.raw(line.rev)},${row.localRev.map(Text.raw(_)).toString},${row.decision.toString},${line.presence == BundlePlan.Presence.Deleted})"
  }

  def render(name: String, value: MergePlanner.Result, answers: Vector[PlanQuestions.Answer]): String =
    val sections = effects(value) ++ Map(
      "plan" -> Vector(pretty(plan(value, answers), 0)),
      "rows" -> rows(value),
      "apply: tally" -> Vector(writeToString(tally(value))),
      "final lines" -> lines(value).map((name, json) => s"$name ${writeToString(payload(json))}")
    )
    val order = Vector(
      "plan",
      "rows",
      "needs apply",
      "old citekeys left out",
      "notes",
      "apply: folds",
      "apply: renames",
      "apply: snapshots",
      "apply: versions",
      "apply: copies",
      "apply: attestations",
      "apply: tombstones",
      "apply: body renames",
      "apply: reviews",
      "apply: remember",
      "apply: touch",
      "apply: tally",
      "final lines"
    )
    s"=== $name\n${wanted(value).mkString("\n")}\n" + order
      .map(name => s"-- $name\n" + sections(name).map(_ + "\n").mkString)
      .mkString + "\n"

  private def pretty(value: Json, depth: Int): String =
    def pad(level: Int): String = " " * (level * 2)
    value.asObject match
      case Some(fields) =>
        val entries = fields.fields.map((name, child) =>
          pad(depth + 1) + writeToString(Json.fromString(name)) + " : " + pretty(child, depth + 1)
        )
        "{\n" + (if entries.isEmpty then pad(depth + 1) else entries.mkString(",\n")) + "\n" + pad(depth) + "}"
      case None =>
        value.asArray match
          case Some(values) =>
            "[\n" + values.map(child => pad(depth + 1) + pretty(child, depth + 1)).mkString(",\n") + (if values.isEmpty
                                                                                                      then ""
                                                                                                      else "\n") + pad(
              depth
            ) + "]"
          case None => writeToString(value)

  private def payload(value: Json): Json = value.asObject match
    case Some(fields) =>
      Json.obj(fields.fields.map { (name, child) =>
        name -> (if Set("updatedAt", "createdAt", "deletedAt")(name) then Moment.legacy(child) else payload(child))
      }*)
    case None => value.asArray.fold(value)(children => Json.fromValues(children.map(payload)))

  def effects(value: MergePlanner.Result): Map[String, Vector[String]] =
    val effects = value.merge.effects
    val kinds = value.rows.map(row => row.line.foreign -> row.line.kind).toMap
    Map(
      "needs apply" -> value.needsApply.map(Text.raw(_)),
      "notes" -> value.merge.notes.map(Text.raw(_)),
      "old citekeys left out" -> value.skippedAliases.toVector.map(Text.raw(_)).sorted,
      "apply: folds" -> value.merge.folds
        .sortBy(fold => (kinds(fold.from).ordinal, fold.from.toString))
        .map(fold => s"Fold(${kinds(fold.from).toString},${fold.from.toString},${fold.to.toString})"),
      "apply: renames" -> value.merge.renames
        .filter(_.side == PlanMerge.Side.Local)
        .map(rename => s"(${rename.uid.toString},${Text.raw(rename.from)},${Text.raw(rename.to)})"),
      "apply: snapshots" -> effects.snapshots.toVector.map(_.toString).sorted,
      "apply: versions" -> effects.versions.map(version =>
        s"ExtraVersion(${version.article.toString},${Text.raw(version.body)},${version.summary.map(Text.raw(_)).toString},${Moment.written(version.versionOf)})"
      ),
      "apply: copies" -> effects.copies.map(line => Text.raw(line.payload)),
      "apply: attestations" -> effects.anchors.map { anchor =>
        val location = anchor.anchor.fold("None")(at => s"Some(Anchor(${at.start.toString},${at.end.toString}))")
        s"AttestationFix(${anchor.uid.toString},$location,${anchor.chunk.toString},${anchor.action == PlanMerge.AnchorAction.Drop})"
      },
      "apply: tombstones" -> effects.tombstones.map(_.toString),
      "apply: body renames" -> effects.bodyRenames.toVector.map { renamed =>
        s"(${renamed._1.toString},${renamed._2.map(rename => s"(${Text.raw(rename.from)},${Text.raw(rename.to)})").mkString("List(", ", ", ")")})"
      }.sorted,
      "apply: reviews" -> effects.reviews.map(Text.raw(_)),
      "apply: remember" -> value.issues.remember.map((id, choice) => s"${Text.raw(id)} = ${Text.raw(choice.wire)}"),
      "apply: touch" -> effects.touch.toVector.map(_.toString).sorted
    )

  def tally(value: MergePlanner.Result): Json = Json.obj(PlanMerge.Count.values.toVector.map { count =>
    val name = count.toString
    (name.take(1).toLowerCase(Locale.ROOT) + name.drop(1)) -> Json.fromInt(value.merge.effects.tally.count(_ == count))
  }*)

  def wanted(value: MergePlanner.Result): Vector[String] = Vector(
    "sketches wanted: " + value.wanted.sketches.toVector.map(Text.raw(_)).sorted.mkString(", "),
    "bodies wanted: " + value.wanted.bodies.toVector.map(Text.raw(_)).sorted.mkString(", ")
  )

  def lines(value: MergePlanner.Result): Vector[(String, Json)] =
    val records = value.preview
    records.zipWithIndex.sortBy((entry, index) => (Entry.bundleOrder.indexOf(entry.name), index)).map { (entry, _) =>
      Text.raw(entry.name) -> DataOracle.json(Text.raw(entry.payload))
    }

  def plan(value: MergePlanner.Result, answers: Vector[PlanQuestions.Answer]): Json = Json.obj(
    "bundleId" -> Json.fromString(value.manifest.bundleId.toString),
    "from" -> instance(value.manifest.instance),
    "into" -> instance(value.here),
    "formatVersion" -> Number.json(value.manifest.formatVersion),
    "schemaVersion" -> Text.json(value.manifest.schemaVersion),
    "asOf" -> optional(value.manifest.asOf)(Moment.json),
    "planHash" -> Text.json(value.hash),
    "matches" -> counts(value.matches.counts),
    "sources" -> Json.fromValues(value.matches.sources.map(source)),
    "issues" -> Json.fromValues(value.issues.issues.map(issue)),
    "info" -> Json.fromValues((value.merge.information ++ value.merge.notes).map(Text.json(_))),
    "problems" -> Json.fromValues(value.problems.flatMap(_.toVector).map(problem => Json.fromString(problem.toString))),
    "resolutionErrors" -> Json.fromValues(value.issues.errors.flatMap(_.toVector).map(problem(_, value, answers))),
    "resolved" -> Json.fromInt(value.issues.used.size),
    "changes" -> Number.json(value.changes)
  )

  private def problem(value: Problem, result: MergePlanner.Result, answers: Vector[PlanQuestions.Answer]): Json =
    def argument(id: PlanQuestions.Id): String =
      answers.find(_.issue == id).flatMap(_.choice.argument).map(Text.raw(_)).get
    def rendered(group: String, kind: String, data: Json, sentence: String): Json = Json.obj(
      "group" -> Json.fromString(group),
      "case" -> Json.fromString(kind),
      "data" -> data,
      "text" -> Json.fromString(sentence)
    )
    def held(id: PlanQuestions.Id, kind: String, fields: Json, sentence: String): Json = rendered(
      group = "Conflict",
      kind = "Held",
      Json.obj("subject" -> Text.json(id), "hold" -> Json.obj(kind -> fields)),
      sentence = sentence
    )
    value match
      case LibraryPlan.Refused.Citekey(id) =>
        val raw = argument(id)
        rendered(
          group = "Invalid",
          kind = "Unreadable",
          Json.obj(
            "typeName" -> Json.fromString("Citekey"),
            "raw" -> Json.fromString(raw),
            "examples" -> Json.fromValues(Vector("anthony2007", "guterbock1997_hittite").map(Json.fromString)),
            "at" -> Json.arr(Text.json(id))
          ),
          sentence = s"${Text.raw(id)}: '$raw' is not a citekey (e.g. anthony2007, guterbock1997_hittite)"
        )
      case LibraryPlan.Refused.Mapping(id) =>
        val raw = argument(id)
        val issue = result.issues.issues.find(_.issue.id == id).get.issue
        val known = Vector(issue.left, issue.right).flatten.map(_.label)
        rendered(
          group = "Invalid",
          kind = "Unknown",
          Json.obj(
            "typeName" -> Json.fromString("Citekey"),
            "raw" -> Json.fromString(raw),
            "known" -> Json.fromValues(known.map(Text.json(_))),
            "at" -> Json.arr(Text.json(id))
          ),
          sentence = s"${Text.raw(id)}: unknown citekey '$raw' (one of: ${known.map(Text.raw(_)).mkString(", ")})"
        )
      case LibraryPlan.Refused.Taken(id) =>
        val raw = argument(id)
        held(
          id,
          kind = "CitekeyTaken",
          Json.obj("citekey" -> Json.fromString(raw)),
          sentence = s"${Text.raw(id)}: '$raw' is already a citekey (or an old one) here or in the bundle"
        )
      case PlanQuestions.Refused.Stale(id) =>
        held(
          id,
          kind = "Stale",
          Json.obj(),
          sentence =
            s"${Text.raw(id)}: not an issue of this plan — stale (the records changed since it was decided) or never one"
        )
      case _ => Json.fromString(value.toString)

  private def optional[A](value: Option[A])(encoded: A => Json): Json = value.fold[Json](Json.Null)(encoded)
  private def instance(value: Bundle.Instance): Json =
    Json.obj("id" -> Json.fromString(value.id.toString), "label" -> optional(value.label)(Text.json(_)))
  private def counts(value: PlanMatches.Counts): Json = Json.obj(
    "sources" -> Number.json(value.sources),
    "byUid" -> Number.json(value.byUid),
    "byLedger" -> Number.json(value.byLedger),
    "byStrongKey" -> Number.json(value.byStrongKey),
    "byScore" -> Number.json(value.byScore),
    "undecided" -> Number.json(value.undecided),
    "unmatched" -> Number.json(value.unmatched),
    "deletedHere" -> Number.json(value.deletedHere)
  )
  private def source(value: PlanMatches.Source): Json = Json.obj(
    "rightUid" -> Json.fromString(value.right.uid.toString),
    "rightCitekey" -> Text.json(value.right.label),
    "leftUid" -> optional(value.left)(side => Json.fromString(side.uid.toString)),
    "leftCitekey" -> optional(value.left)(side => Text.json(side.label)),
    "method" -> Text.json(value.method.wire),
    "outcome" -> Text.json(value.outcome.wire),
    "score" -> optional(value.score)(Weight.json),
    "why" -> Json.fromValues(value.rationale.map(Text.json(_))),
    "issue" -> optional(value.issue)(Text.json(_))
  )
  private def side(value: PlanQuestions.Side): Json = Json.obj(
    "label" -> Text.json(value.label),
    "uid" -> Json.fromString(value.uid.toString),
    "lines" -> Json.fromValues(value.lines.map(Text.json(_)))
  )
  private def issue(value: PlanQuestions.Resolved): Json =
    val row = value.issue
    Json.obj(
      "id" -> Text.json(row.id),
      "kind" -> Text.json(row.kind.wire),
      "severity" -> Json.fromString(row.severity.toString.toLowerCase(Locale.ROOT)),
      "entity" -> Text.json(row.entity.record),
      "title" -> Text.json(row.title),
      "left" -> optional(row.left)(side),
      "right" -> optional(row.right)(side),
      "why" -> Json.fromValues(row.rationale.map(Text.json(_))),
      "options" -> Json.fromValues(row.options.map(alternative => Text.json(alternative.wire))),
      "suggested" -> optional(row.suggested)(choice => Text.json(choice.wire)),
      "condition" -> optional(value.condition)(condition =>
        Json.obj("issue" -> Text.json(condition.issue), "when" -> Text.json(condition.when.wire))
      ),
      "decision" -> optional(value.decision)(decision => Text.json(decision.choice.wire)),
      "decidedBy" -> optional(value.decision)(decision =>
        Json.fromString(decision.by.toString.toLowerCase(Locale.ROOT))
      ),
      "detail" -> optional(row.detail)(detail)
    )
  private def detail(value: PlanQuestions.Detail): Json = Json.obj(
    "fields" -> Json.fromValues(
      value.fields.map(field =>
        Json.obj(
          "field" -> Text.json(field.name),
          "left" -> optional(field.left)(Text.json(_)),
          "right" -> optional(field.right)(Text.json(_))
        )
      )
    ),
    "text" -> optional(value.text)(comparison =>
      Json.obj(
        "base" -> optional(comparison.base)(Text.json(_)),
        "left" -> Text.json(comparison.left),
        "right" -> Text.json(comparison.right),
        "hunks" -> Json.fromValues(comparison.result.hunks.map(hunk))
      )
    ),
    "place" -> optional(value.place)(place =>
      Json.obj(
        "leftGeometry" -> optional(place.leftGeometry)(Text.json(_)),
        "rightGeometry" -> optional(place.rightGeometry)(Text.json(_)),
        "leftSpan" -> optional(place.leftSpan)(span),
        "rightSpan" -> optional(place.rightSpan)(span)
      )
    )
  )
  private def span(value: PlanQuestions.Range): Json =
    Json.obj("start" -> optional(value.start)(Year.json), "end" -> optional(value.end)(Year.json))

  private def hunk(value: Diff3.Hunk): Json = value match
    case Diff3.Hunk.Agreed(lines) =>
      Json.obj(
        "conflict" -> Json.fromBoolean(false),
        "base" -> Json.arr(),
        "left" -> Json.fromValues(lines.map(Text.json(_))),
        "right" -> Json.arr()
      )
    case Diff3.Hunk.Conflict(base, left, right) =>
      Json.obj(
        "conflict" -> Json.fromBoolean(true),
        "base" -> Json.fromValues(base.map(Text.json(_))),
        "left" -> Json.fromValues(left.map(Text.json(_))),
        "right" -> Json.fromValues(right.map(Text.json(_)))
      )

  private object Text extends Newtype[String, Pure]:
    def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
    def json[A, C](value: A)(using Newtype.Lift[A, String, C]): Json = Json.fromString(unwrap(lift.carried(value)))
  private object Number extends Newtype[Int, Pure]:
    def json[A, C](value: A)(using Newtype.Lift[A, Int, C]): Json = Json.fromInt(unwrap(lift.carried(value)))
  private object Year extends Newtype[Long, Pure]:
    def json[A, C](value: A)(using Newtype.Lift[A, Long, C]): Json = Json.fromLong(unwrap(lift.carried(value)))
  private object Weight extends Newtype[Double, Pure]:
    def json(value: MatchWeights.Weight): Json = Json.fromDouble(unwrap(lift.carried(value))).get
  private object Moment extends Newtype[Instant, Pure]:
    def legacy(value: Json): Json = value.asString
      .flatMap(text => Try(Instant.parse(text)).toOption)
      .map(instant => json(Bundle.Time.lift.carried(carry(instant))))
      .getOrElse(value)
    def json(value: Bundle.Time): Json = Json.fromString(written(value))
    def written(value: Bundle.Time): String =
      DateTimeFormatter
        .ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS'Z'", Locale.ROOT)
        .withZone(ZoneOffset.UTC)
        .format(unwrap(lift.carried(value)))

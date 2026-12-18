package com.histmersion
package server

import api.data.exchange.Merge
import kernel.boundary.text.Show.shown
import util.database.{DatabaseSettings, TestDatabase}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.Assertions.*

import java.sql.DriverManager

object BundleImportRows:
  def referenceRows(settings: DatabaseSettings): Vector[String] =
    query(settings, "SELECT to_jsonb(t)::text FROM spatial_ref_sys t ORDER BY srid")

  def spatialRows(settings: DatabaseSettings, rows: Map[String, Vector[String]]): Map[String, Vector[String]] =
    rows ++ Map(
      "findings" -> query(
        settings,
        """SELECT (to_jsonb(t) || jsonb_build_object('geom', ST_AsGeoJSON(geom, 17, 2)::jsonb))::text FROM findings t ORDER BY uid"""
      ),
      "places" -> query(
        settings,
        """SELECT (to_jsonb(t) || jsonb_build_object('geom', ST_AsGeoJSON(geom, 17, 2)::jsonb))::text FROM places t ORDER BY uid"""
      ),
      "events" -> query(
        settings,
        """SELECT (to_jsonb(t) || jsonb_build_object('geom', ST_AsGeoJSON(geom, 17, 2)::jsonb))::text FROM events t ORDER BY uid"""
      ),
      "assets" -> query(
        settings,
        """SELECT (to_jsonb(t) || jsonb_build_object('geom', ST_AsGeoJSON(geom, 17, 2)::jsonb))::text FROM assets t ORDER BY uid"""
      ),
      "place_footprints" -> query(
        settings,
        """SELECT (to_jsonb(t) || jsonb_build_object('geom', ST_AsGeoJSON(geom, 17, 2)::jsonb))::text FROM place_footprints t ORDER BY id"""
      )
    )
  def check(settings: DatabaseSettings, result: Merge.Imported, rows: Map[String, Vector[String]]): Unit =
    val projected = spatialRows(settings, rows)
    val labelled = Vector(
      ("sources", "citekey", "source:"),
      ("findings", "id", "finding:"),
      ("articles", "slug", "article:"),
      ("events", "id", "event:"),
      ("places", "id", "place:"),
      ("periods", "id", "period:"),
      ("goals", "slug", "goal:")
    ).flatMap { (table, column, prefix) =>
      rows
        .getOrElse(table, Vector.empty)
        .map(DataOracle.json)
        .map(row => DataOracle.text(row, "uid") -> (prefix + DataOracle.text(row, column)))
    }.toMap ++ rows
      .getOrElse("assets", Vector.empty)
      .map(DataOracle.json)
      .map(row =>
        DataOracle.text(row, "uid") -> s"asset:${DataOracle.text(row, "citekey")}/${DataOracle.text(row, "name")}"
      ) ++ rows
      .getOrElse("attestations", Vector.empty)
      .map(DataOracle.json)
      .map(row =>
        DataOracle
          .text(row, "uid") -> s"attestation:${DataOracle.text(row, "citekey")}:${DataOracle.text(row, "target_id")}"
      ) ++ rows
      .getOrElse("queue_items", Vector.empty)
      .map(DataOracle.json)
      .map(row =>
        DataOracle.text(row, "uid") -> s"queue:${DataOracle.text(row, "list")}:${DataOracle.text(row, "text")}"
      ) ++ rows
      .getOrElse("tombstones", Vector.empty)
      .map(DataOracle.json)
      .map(row => DataOracle.text(row, "uid") -> s"tombstone:${DataOracle.text(row, "kind")}") ++ Map(
      result.from.id.shown -> "instance:work",
      DataOracle.text(DataOracle.json(rows("instance").head), "id") -> "instance:copy"
    )
    val normalization = OracleAnswer(labelled)
    val steps = DataOracle.steps.filter(_.answer == "data/import.txt")
    val mismatches = tables.flatMap { table =>
      val index = steps.indexWhere(_.heading.startsWith(s"## $table "))
      if index < 0 then Vector(s"$table: no frozen rows")
      else
        val expected = DataOracle.block(steps(index), steps.lift(index + 1))
        val actual = projected
          .getOrElse(table, fail(s"missing table $table"))
          .map(row => DataOracle.json(normalization.of(200, row).drop(4)))
          .map(value => compact(OracleAnswer.sorted(value)))
          .sorted
        val section =
          s"## $table ${actual.size} rows\n" + actual.mkString("", "\n", if actual.isEmpty then "" else "\n")
        assertEquals(DataOracle.digest(section), steps(index).sha256, table)
        Option.when(section != expected)(s"$table\nexpected: $expected\nactual: $section").toVector
    }
    assert(mismatches.isEmpty, mismatches.mkString("\n\n"))

  def section(table: String, rows: Vector[String], names: Map[String, String]): String =
    val normalization = OracleAnswer(names)
    val actual = rows
      .map(row =>
        DataOracle.json(normalization.of(200, writeToString(BundleListing.masked(DataOracle.json(row)))).drop(4))
      )
      .map(value => tokens(compact(OracleAnswer.sorted(value))))
      .sorted
    if table == "flyway_schema_history" then s"## $table ${actual.size.toString} rows\n"
    else if actual.size > 200 then
      s"## $table ${actual.size.toString} rows, ${DataOracle.digest(actual.mkString("\n")).take(16)}\n"
    else s"## $table ${actual.size.toString} rows\n" + actual.mkString("", "\n", if actual.isEmpty then "" else "\n")

  def tables: Vector[String] = (Composition.dataRegistry.carried.flatMap(_._2.table).map(_.shown) ++ Vector(
    "alias_tombstones",
    "article_aliases",
    "article_links",
    "assessments",
    "asset_links",
    "edges",
    "event_aliases",
    "event_catalogue",
    "event_datings",
    "event_edges",
    "event_participants",
    "finding_places",
    "goal_aliases",
    "place_aliases",
    "place_footprints",
    "place_links",
    "place_names",
    "place_relations",
    "place_types",
    "source_aliases",
    "source_chunks",
    "source_identifiers",
    "tombstones",
    "uid_aliases",
    "unresolved_edges"
  )).distinct.sorted
  def tokens(row: String): String =
    val stamped = "\\d{8}T\\d{6}Z(?:-\\d+)?".r.replaceAllIn(row, "STAMP")
    val planned = "plan [0-9a-f]{8}\\b".r.replaceAllIn(stamped, "plan PLAN")
    "(?<![-\\w])[0-9a-f]{8}(?![-\\w])".r.replaceAllIn(planned, "SHORT")

  def compact(value: Json): String = value match
    case Json.Obj(fields) =>
      fields.fields
        .map((key, value) => s"${writeToString(Json.fromString(key))} : ${compact(value)}")
        .mkString("{ ", ", ", " }")
    case Json.Arr(values) if values.isEmpty => "[ ]"
    case Json.Arr(values)                   => values.map(compact).mkString("[ ", ", ", " ]")
    case other                              => writeToString(other)

  def query(settings: DatabaseSettings, sql: String): Vector[String] =
    TestDatabase.checkedTarget(settings.url.shown)
    val connection = DriverManager.getConnection(settings.url.shown, settings.login.shown, "")
    try
      val statement = connection.createStatement()
      try
        val result = statement.executeQuery(sql)
        try
          val rows = Vector.newBuilder[String]
          while result.next() do
            val _ = rows.addOne(result.getString(1))
          rows.result()
        finally result.close()
      finally statement.close()
    finally connection.close()

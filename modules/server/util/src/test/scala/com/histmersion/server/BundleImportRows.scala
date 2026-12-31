package com.histmersion
package server

import kernel.boundary.text.Show.shown
import util.database.{DatabaseSettings, TestDatabase}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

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

package com.histmersion
package server

import kernel.boundary.text.Show.shown
import util.database.DatabaseSettings

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.Assertions.*

import java.sql.DriverManager

import scala.io.Source

object ImportRows:
  def own(settings: DatabaseSettings): Unit =
    val providers =
      query(settings, "SELECT DISTINCT provider COLLATE \"C\" FROM assets ORDER BY provider COLLATE \"C\"")
    assert(providers.nonEmpty)
    assert(providers.forall(Set("zq-own", "zq-search")))
    check(settings, assets = providers.toSet, checks = providers.toSet)

  def builtins(settings: DatabaseSettings): Unit =
    check(
      settings,
      assets = Set(
        "wikimedia-commons",
        "met-museum",
        "cleveland-museum",
        "art-institute-chicago",
        "library-of-congress",
        "pleiades",
        "open-context",
        "smithsonian",
        "europeana"
      ),
      checks = Set(
        "wikimedia-commons",
        "wikimedia-commons-depicts",
        "met-museum",
        "cleveland-museum",
        "art-institute-chicago",
        "library-of-congress",
        "pleiades",
        "open-context",
        "smithsonian",
        "europeana"
      )
    )

  def ofProviders(settings: DatabaseSettings, oracle: ImportRows.Oracle, kept: Set[String]): Unit =
    compare(
      settings,
      oracle,
      assets = kept,
      checks = kept,
      actual = ImportRows.Kept(
        row => kept(field(row, "provider")),
        row => kept.exists(provider => field(row, "asset_uid").startsWith(s"asset:$provider:"))
      )
    )

  private def check(settings: DatabaseSettings, assets: Set[String], checks: Set[String]): Unit =
    compare(settings, ImportRows.Oracle.Imports, assets = assets, checks = checks, ImportRows.Kept.every)
    assertEquals(query(settings, "SELECT count(*)::text FROM asset_links"), Vector("0"))

  private def compare(
      settings: DatabaseSettings,
      oracle: ImportRows.Oracle,
      assets: Set[String],
      checks: Set[String],
      actual: ImportRows.Kept
  ): Unit =
    val actualAssets = query(
      settings,
      """SELECT (to_jsonb(a) || jsonb_build_object(
        'uid', 'asset:' || provider || ':' || provider_key, 'origin', 'instance:imp',
        'created_at', 'TS', 'updated_at', 'TS', 'retrieved_at', 'TS',
        'bytes', octet_length(bytes), 'thumb', octet_length(thumb),
        'thumbSha', encode(sha256(coalesce(thumb,''::bytea)),'hex'),
        'geom', ST_AsText(geom), 'period', period::text))::text
        FROM assets a ORDER BY provider COLLATE "C", provider_key COLLATE "C", name COLLATE "C", uid"""
    ).map(parsed)
    val actualLinks = query(
      settings,
      """SELECT (to_jsonb(l) || jsonb_build_object(
        'asset_uid', 'asset:' || a.provider || ':' || a.provider_key, 'created_at', 'TS'))::text
        FROM media_links l JOIN assets a ON a.uid = l.asset_uid
        ORDER BY a.provider COLLATE "C", a.provider_key COLLATE "C", l.target_type COLLATE "C",
          l.target_id COLLATE "C", l.role COLLATE "C", l.asset_uid"""
    ).map(parsed)
    val actualChecks = query(
      settings,
      """SELECT (to_jsonb(c) || jsonb_build_object('checked_at', 'TS'))::text
        FROM media_checks c ORDER BY provider COLLATE "C", target_type COLLATE "C", target_id COLLATE "C"
        """
    ).map(parsed)
    val expectedAssets = rows(oracle, "assets").filter(row => assets(field(row, "provider")))
    val expectedLinks = rows(oracle, "media_links").filter(row =>
      assets.exists(provider => field(row, "asset_uid").startsWith(s"asset:$provider:"))
    )
    val expectedChecks = rows(oracle, "media_checks").filter(row => checks(field(row, "provider")))
    assert(expectedAssets.nonEmpty && expectedLinks.nonEmpty, "the original rows name these providers")
    assertEquals(
      canonical(actualAssets.filter(actual.stored)),
      canonical(expectedAssets),
      "every stored asset column"
    )
    assertEquals(
      canonical(actualLinks.filter(actual.linked)),
      canonical(expectedLinks),
      "every stored display-link column"
    )
    assertEquals(
      canonical(actualChecks.filter(actual.stored)),
      canonical(expectedChecks),
      "every stored checkpoint column"
    )
    assertEquals(
      query(settings, "SELECT count(*)::text FROM assets WHERE encode(sha256(bytes),'hex') <> sha256"),
      Vector("0")
    )

  final case class Kept(stored: Json => Boolean, linked: Json => Boolean)

  object Kept:
    val every: Kept = Kept(_ => true, _ => true)

  enum Oracle(val resource: String) derives CanEqual:
    case Imports extends Oracle("oracle/media/imports.txt")
    case Covers extends Oracle("oracle/media/covers.txt")

  private def rows(oracle: Oracle, table: String): Vector[Json] =
    val source = Source.fromResource(oracle.resource)
    val text = try source.mkString
    finally source.close()
    text
      .split("(?m)^## ")
      .toVector
      .drop(1)
      .find(_.startsWith(table + " "))
      .getOrElse(fail(s"no original $table"))
      .linesIterator
      .filter(_.startsWith("{ "))
      .map(parsed)
      .toVector

  private def field(value: Json, name: String): String =
    value.asObject.flatMap(_(name)).flatMap(_.asString).getOrElse(fail(s"no $name"))

  private def parsed(text: String): Json = readFromString(text)

  private def canonical(rows: Vector[Json]): Vector[String] = rows
    .map(value => writeToString(OracleAnswer.sorted(value)))
    .map(text => "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}".r.replaceAllIn(text, "UUID"))
    .map(text => "\"origin\":\"instance:[^\"]*\"".r.replaceAllIn(text, "\"origin\":\"instance\""))
    .sorted

  private def query(settings: DatabaseSettings, sql: String): Vector[String] =
    val connection = DriverManager.getConnection(settings.url.shown, settings.login.shown, "")
    try
      val statement = connection.createStatement()
      try
        val result = statement.executeQuery(sql)
        try
          val rows = Vector.newBuilder[String]
          while result.next() do rows += result.getString(1)
          rows.result()
        finally result.close()
      finally statement.close()
    finally connection.close()

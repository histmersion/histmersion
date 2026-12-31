package com.histmersion
package server

import kernel.boundary.text.Show.shown
import util.database.DatabaseSettings

import munit.Assertions.*

import java.sql.DriverManager

object ImportRows:
  def intact(settings: DatabaseSettings): Unit =
    assert(query(settings, "SELECT count(*)::text FROM assets") != Vector("0"))
    assertEquals(
      query(settings, "SELECT count(*)::text FROM assets WHERE encode(sha256(bytes),'hex') <> sha256"),
      Vector("0")
    )
    assertEquals(
      query(
        settings,
        "SELECT count(*)::text FROM media_links l LEFT JOIN assets a ON a.uid = l.asset_uid WHERE a.uid IS NULL"
      ),
      Vector("0")
    )
    assertEquals(query(settings, "SELECT count(*)::text FROM asset_links"), Vector("0"))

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

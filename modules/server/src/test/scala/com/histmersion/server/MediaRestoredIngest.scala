package com.histmersion
package server

import config.database.DatabaseConfig
import config.settings.Layers
import util.database.{Database, Instance}
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import scribe.Logger

@main def mediaRestoredIngest(arguments: String*): Unit =
  val (name, selected) = arguments.toVector match
    case Vector(name, scenario) if name.length <= 63 && name.matches("[a-z][a-z0-9_]*_test") =>
      val selected = scenario match
        case "pictures" => IngestProof.Case.Pictures
        case "refusal"  => IngestProof.Case.Refusal
        case _          => throw IllegalArgumentException("select pictures or refusal")
      name -> selected
    case _ => throw IllegalArgumentException("supply one lowercase test database name and an ingest case")
  val settings = Layers
    .of(
      LibraryOracleServer.bundled,
      Layers.UserFile.none,
      Map(
        "HISTMERSION_DB_URL" -> s"jdbc:postgresql://127.0.0.1:55473/$name",
        "HISTMERSION_DB_USER" -> "histmersion",
        "HISTMERSION_DB_PASS" -> ""
      )
    )
    .left
    .map(_.toString)
    .flatMap(layers => DatabaseConfig.settings(layers.resolved).left.map(_.toString))
    .fold(problem => throw IllegalStateException(problem), identity)
  Database
    .open(settings, Instance.Holder("media-restored-ingest")) { database =>
      val absent = database.transactor
        .read(
          sql"""SELECT EXISTS(SELECT 1 FROM sources WHERE citekey='zqfig2001_tell')
            OR EXISTS(SELECT 1 FROM source_aliases WHERE alias='zqfig2001_tell')
            OR EXISTS(SELECT 1 FROM assets WHERE provider='open-library' AND provider_key='isbn:9781234567890')"""
            .query[Boolean]
            .rows
        )
        .fold(problems => throw IllegalStateException(problems.toString), identity)
      require(absent == Vector(false), "the restored ingest source, alias or cover already exists; nothing was changed")
      val suite = new PostgresAssetServiceSuite:
        override protected def withDatabase[A](use: Database => A): A = use(database)
      selected match
        case IngestProof.Case.Pictures =>
          suite.verifyPostIngestPictures()
          Logger.root.info("M7_RESTORED_INGEST passed: pictures")
        case IngestProof.Case.Refusal =>
          suite.verifyPostIngestRefusal()
          Logger.root.info("M7_RESTORED_INGEST passed: refusal")
    }
    .fold(problems => throw IllegalStateException(problems.toString), identity)

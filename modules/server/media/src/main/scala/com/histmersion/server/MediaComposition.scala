package com.histmersion
package server

import config.media.{
  CardConfig,
  CoverConfig,
  IiifConfig,
  IllustrationConfig,
  ImportConfig,
  LicenceConfig,
  OpenLibraryConfig
}
import config.settings.Layers
import domain.kernel.problem.Problems
import domain.media.assets.Iiif
import domain.media.figures.FigurePick
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting

object MediaComposition:
  def cardSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[CardConfig]] =
    graph
      .node[CardConfig](
        Plan.Name("media.cards"),
        Vector.empty,
        Vector(Plan.Key("histmersion.media.same-site-km"), Plan.Key("histmersion.media.card-pictures"))
      )(building =>
        CardConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.card-pictures"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def mediaImportSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[ImportConfig]] =
    graph
      .node[ImportConfig](
        Plan.Name("media.imports"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.media.request-interval-ms"),
          Plan.Key("histmersion.media.timeout-seconds"),
          Plan.Key("histmersion.media.max-retries"),
          Plan.Key("histmersion.media.max-retry-after-seconds"),
          Plan.Key("histmersion.media.max-redirects"),
          Plan.Key("histmersion.media.default-limit"),
          Plan.Key("histmersion.media.max-limit"),
          Plan.Key("histmersion.media.import-batch"),
          Plan.Key("histmersion.media.samples"),
          Plan.Key("histmersion.media.max-bytes")
        )
      )(building =>
        ImportConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def mediaLicenceSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[LicenceConfig]] =
    graph
      .node[LicenceConfig](
        Plan.Name("media.licences"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.media.commons"),
          Plan.Key("histmersion.media.depicts"),
          Plan.Key("histmersion.media.met"),
          Plan.Key("histmersion.media.cleveland"),
          Plan.Key("histmersion.media.aic"),
          Plan.Key("histmersion.media.loc"),
          Plan.Key("histmersion.media.pleiades"),
          Plan.Key("histmersion.media.open-context"),
          Plan.Key("histmersion.media.smithsonian"),
          Plan.Key("histmersion.media.europeana"),
          Plan.Key("histmersion.media.collections")
        )
      )(building =>
        LicenceConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def openLibrarySettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[OpenLibraryConfig]] =
    graph
      .node[OpenLibraryConfig](
        Plan.Name("media.open-library"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.media.covers"),
          Plan.Key("histmersion.media.max-bytes"),
          Plan.Key("histmersion.media.timeout-seconds"),
          Plan.Key("histmersion.media.max-retries"),
          Plan.Key("histmersion.media.max-retry-after-seconds"),
          Plan.Key("histmersion.media.max-redirects")
        )
      )(building =>
        OpenLibraryConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.covers"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def illustrationSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[FigurePick.Rules]] =
    graph
      .node[FigurePick.Rules](
        Plan.Name("media.illustrations"),
        Vector.empty,
        Vector(Plan.Key("histmersion.media.illustrations"))
      )(building =>
        IllustrationConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.illustrations"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def coverSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[CoverConfig]] =
    graph
      .node[CoverConfig](
        Plan.Name("media.cover-upload"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.media.max-bytes"),
          Plan.Key("histmersion.media.thumb-px"),
          Plan.Key("histmersion.media.thumbnail-timeout-seconds")
        )
      )(building =>
        CoverConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def imageSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Iiif.Settings]] =
    graph
      .node[Iiif.Settings](
        Plan.Name("media.image"),
        Vector.empty,
        Vector(Plan.Key("histmersion.media.image"), Plan.Key("histmersion.server.public-url"))
      )(building =>
        IiifConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.image"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

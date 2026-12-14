package com.histmersion
package server

import config.data.BundlesConfig
import config.settings.Layers
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, BundleService, Entry, LiveBundles, ManifestEncoding}
import util.data.maintenance.Permit
import util.data.registry.{Contribution, Registry}
import util.database.Schema
import util.http.Http
import util.identity.OriginService
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting

import java.time.Clock

import scala.caps.SharedCapability

final class BundleWiring(
    val service: BundleService,
    val origins: OriginService,
    val settings: Live[Bundle.Settings],
    val permit: Permit
) extends SharedCapability

object BundleWiring:
  def nodes(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Bundle.Settings]] =
    graph
      .node[Bundle.Settings](Plan.Name("bundle.settings"), Vector.empty, Vector(Plan.Key("histmersion.bundles")))(
        building =>
          BundlesConfig
            .read(building.config.resolved)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.bundles"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def live(
      settings: Live[Bundle.Settings],
      source: Bundle.Source,
      origins: OriginService,
      server: Schema.Version,
      permit: Permit,
      clock: Clock
  ): BundleWiring^ =
    BundleWiring(
      BundleService(LiveBundles(settings, source, server, ManifestEncoding(), clock), permit),
      origins,
      settings,
      permit
    )

  def unbound(registry: Registry): Bundle.Source = new Bundle.Source:
    def entries: Vector[(Contribution.Owner, Entry)] = registry.carried
    private def unavailable[A]: Either[Problems, A] =
      registry.carried.headOption match
        case Some((owner, entry)) => Left(NonEmptyVector.one(Bundle.Refused.MissingBinding(owner, entry.name)))
        case None                 => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
    def metadata(scope: Bundle.Scope): Either[Problems, Bundle.Metadata] =
      val _ = scope
      unavailable
    def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
      val _ = (entry, payload, line)
      unavailable
    def page(
        entry: Entry.Name,
        scope: Bundle.Scope,
        after: Option[Bundle.Cursor],
        size: Bundle.PageSize
    ): Either[Problems, Bundle.Page] =
      val _ = (entry, scope, after, size)
      unavailable
    def consistent(scope: Bundle.Scope, metadata: Bundle.Metadata, files: Vector[Bundle.File]): Either[Problems, Unit] =
      val _ = (scope, metadata, files)
      unavailable
    def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
      val _ = (blob, work)
      unavailable

package com.histmersion
package domain.library.ingest

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.Citekey
import domain.library.sources.{Source, SourceService}
import domain.media.assets.{Asset, AssetService}
import util.database.SharedTransactor

trait ConversionService:
  def publish(citekey: Citekey, document: Converter.Document, sha256: Source.Sha256, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Unit]

object ConversionService:
  enum Problem extends KernelProblem derives CanEqual:
    case Unconfigured
    def outcome: Outcome = Outcome.Fault

  def apply(transactions: SharedTransactor, sources: SourceService, assets: AssetService): ConversionService =
    Implementation(transactions, sources, assets)

  final class InMemory(transactions: SharedTransactor, sources: SourceService, assets: AssetService)
      extends ConversionService:
    private val service = Implementation(transactions, sources, assets)
    def publish(citekey: Citekey, document: Converter.Document, sha256: Source.Sha256, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Unit] = service.publish(citekey, document, sha256, creator)

  final private class Implementation(transactions: SharedTransactor, sources: SourceService, assets: AssetService)
      extends ConversionService:
    def publish(citekey: Citekey, document: Converter.Document, sha256: Source.Sha256, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Unit] = transactions.atomically {
      for
        current <- sources.converted(citekey, document.body, sha256, creator)
        _ <- assets.converted(Asset.Source.lift.carried(current.citekey), document.figures, creator)
      yield ()
    }

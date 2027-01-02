package com.histmersion
package server

import domain.catalogue.events.GeometryCodec
import domain.catalogue.maptiles.{MapTileService, MvtWriter}
import domain.catalogue.places.PictureEquivalentsService
import domain.catalogue.places.stored.SiteTypeDecoder
import domain.library.LibraryState
import domain.library.sources.{Samples, Source, SourceService}
import domain.media.assets.{
  AssetService,
  CardService,
  DisplayService,
  MediaMapLayer,
  PictureMapProjection,
  PictureService,
  TargetFacts
}
import util.database.SharedMemory
import util.identity.Ids
import util.runtime.Live

import java.util.Random

final class InMemoryCardServiceSuite extends CardServiceContract:
  protected def fixture[A](use: CardServiceContract.World => A): A =
    val transactions = SharedMemory()
    val state = transactions.cell(LibraryState.empty)
    val catalogue = transactions.cell(CardServiceContract.catalogue)
    val memory = Source.Media()
    val site = AssetService.Site(TestLibraryDefaults.clock, Ids(TestLibraryDefaults.clock, Random(19)), Samples.origin)
    val targets = TargetFacts.Known[LibraryState](CardServiceContract.locations)
    val layer = MediaMapLayer.InMemory(state, memory, PictureMapProjection())
    use(
      CardServiceContract.World(
        CardService
          .InMemory(transactions, state, memory, PictureEquivalentsService.InMemory(catalogue, GeometryCodec())),
        SourceService.InMemory(state, Samples.site),
        AssetService.InMemory(state, memory, site),
        PictureService.InMemory(state, memory, targets, site),
        DisplayService.InMemory(state, memory, targets),
        transactions,
        layer,
        MapTileService.InMemory(
          catalogue,
          MvtWriter(),
          Live.fixed(TestLibraryDefaults.tileSettings),
          TestLibraryDefaults.events(catalogue),
          GeometryCodec(),
          SiteTypeDecoder(),
          media = Some(layer)
        )
      )
    )

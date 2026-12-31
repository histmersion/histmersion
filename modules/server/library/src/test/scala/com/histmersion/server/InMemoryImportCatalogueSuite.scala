package com.histmersion
package server

import domain.catalogue.events.GeometryCodec
import domain.catalogue.places.PictureCatalogueService
import domain.library.findings.FindingService
import domain.library.sources.{Samples, SourceService}
import util.database.SharedMemory

final class InMemoryImportCatalogueSuite extends ImportCatalogueContract:
  protected def fixture[A](use: ImportCatalogue => A): A =
    val transactions = SharedMemory()
    val library = transactions.cell(ImportCatalogueContract.library)
    val catalogue = transactions.cell(ImportCatalogueContract.catalogue)
    val sources = SourceService.InMemory(library, Samples.site)
    use(
      ImportCatalogue(
        transactions,
        PictureCatalogueService.InMemory(catalogue, GeometryCodec()),
        FindingService.InMemory(library, sources)
      )
    )

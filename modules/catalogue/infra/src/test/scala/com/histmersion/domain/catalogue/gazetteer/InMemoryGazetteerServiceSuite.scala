package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.places.{CatalogueState, Place}
import util.database.SharedState

import hearth.kindlings.optics.syntax.*

final class InMemoryGazetteerServiceSuite extends GazetteerServiceContract:
  protected def withService[A](use: (GazetteerService, Gazetteer.Files) => A): A =
    val state = SharedState(
      CatalogueState.empty.modify(_.placements).using(_ + ("zzf1" -> Place.Id.lifted("zz_rebuild_point")))
    )
    use(GazetteerService.InMemory(state, site), gazetteerFiles(manifest = """{"extracts":[]}""", answerBody = ""))

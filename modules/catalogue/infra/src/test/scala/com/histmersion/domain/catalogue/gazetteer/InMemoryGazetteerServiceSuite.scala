package com.histmersion.domain.catalogue.gazetteer

import com.histmersion.domain.catalogue.places.{CatalogueState, Place}
import hearth.kindlings.optics.syntax.*
import java.util.concurrent.atomic.AtomicReference

final class InMemoryGazetteerServiceSuite extends GazetteerServiceContract:
  protected def withService[A](use: (GazetteerService, Gazetteer.Files) => A): A =
    val state = AtomicReference(
      CatalogueState.empty.modify(_.placements).using(_ + ("zzf1" -> Place.Id.lifted("zz_rebuild_point")))
    )
    use(GazetteerService.InMemory(state, site), gazetteerFiles())

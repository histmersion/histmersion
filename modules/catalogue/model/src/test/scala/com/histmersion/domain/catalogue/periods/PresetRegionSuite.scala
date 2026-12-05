package com.histmersion.domain.catalogue.periods

import munit.FunSuite

final class PresetRegionSuite extends FunSuite:
  test("every preset region reads back from its wire value, and no other value names one"):
    PresetRegion.values.foreach { region =>
      assertEquals(PresetRegion.fromWire(region.wire), Some(region))
    }
    assertEquals(PresetRegion.fromWire(PresetRegion.Wire("nowhere")), None)

  test("every dataset reads back from its wire value, and no other value names one"):
    Dataset.values.foreach { dataset =>
      assertEquals(Dataset.fromWire(Dataset.wire(dataset)), Some(dataset))
    }
    assertEquals(Dataset.fromWire(Dataset.Wire("curated")), None)

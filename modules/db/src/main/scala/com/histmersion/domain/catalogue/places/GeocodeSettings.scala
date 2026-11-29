package com.histmersion
package domain.catalogue.places

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.config.PlacesConfig

final case class GeocodeSettings(
    placeholderMin: GeocodeSettings.PlaceholderMin,
    repairKm: GeocodeSettings.RepairKm,
    toleranceKm: GeocodeSettings.ToleranceKm
)

object GeocodeSettings:
  export PlacesConfig.GeocodePlaceholderMin as PlaceholderMin
  export PlacesConfig.GeocodeRepairKm as RepairKm
  export PlacesConfig.PointToleranceKm as ToleranceKm

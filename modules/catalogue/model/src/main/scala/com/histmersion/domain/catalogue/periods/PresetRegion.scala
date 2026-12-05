package com.histmersion.domain.catalogue.periods

import com.histmersion.domain.kernel.geo.{Latitude, Longitude}
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

enum PresetRegion(val wire: PresetRegion.Wire, val label: PresetRegion.Label, val box: Option[PresetRegion.Box])
    derives CanEqual:
  case Aegean
      extends PresetRegion(
        PresetRegion.Wire("aegean"),
        PresetRegion.Label("Aegean"),
        Some(PresetRegion.Box(Longitude(19.5), Latitude(34.5), Longitude(29.5), Latitude(41.5)))
      )
  case Anatolia
      extends PresetRegion(
        PresetRegion.Wire("anatolia"),
        PresetRegion.Label("Anatolia"),
        Some(PresetRegion.Box(Longitude(26.0), Latitude(35.8), Longitude(45.0), Latitude(42.2)))
      )
  case BritainIreland
      extends PresetRegion(
        PresetRegion.Wire("britain-ireland"),
        PresetRegion.Label("Britain and Ireland"),
        Some(PresetRegion.Box(Longitude(-10.7), Latitude(49.8), Longitude(1.8), Latitude(60.9)))
      )
  case CentralAsia
      extends PresetRegion(
        PresetRegion.Wire("central-asia"),
        PresetRegion.Label("Central Asia"),
        Some(PresetRegion.Box(Longitude(52.0), Latitude(35.0), Longitude(80.0), Latitude(48.0)))
      )
  case CentralEurope
      extends PresetRegion(
        PresetRegion.Wire("central-europe"),
        PresetRegion.Label("Central Europe"),
        Some(PresetRegion.Box(Longitude(5.9), Latitude(45.7), Longitude(24.2), Latitude(55.1)))
      )
  case China
      extends PresetRegion(
        PresetRegion.Wire("china"),
        PresetRegion.Label("China"),
        Some(PresetRegion.Box(Longitude(73.5), Latitude(18.0), Longitude(134.8), Latitude(53.6)))
      )
  case Cyprus
      extends PresetRegion(
        PresetRegion.Wire("cyprus"),
        PresetRegion.Label("Cyprus"),
        Some(PresetRegion.Box(Longitude(32.2), Latitude(34.5), Longitude(34.7), Latitude(35.8)))
      )
  case EasternEurope
      extends PresetRegion(
        PresetRegion.Wire("eastern-europe"),
        PresetRegion.Label("Eastern Europe"),
        Some(PresetRegion.Box(Longitude(22.1), Latitude(44.3), Longitude(40.3), Latitude(52.4)))
      )
  case Egypt
      extends PresetRegion(
        PresetRegion.Wire("egypt"),
        PresetRegion.Label("Egypt"),
        Some(PresetRegion.Box(Longitude(24.7), Latitude(22.0), Longitude(35.8), Latitude(31.7)))
      )
  case Iberia
      extends PresetRegion(
        PresetRegion.Wire("iberia"),
        PresetRegion.Label("Iberia"),
        Some(PresetRegion.Box(Longitude(-9.6), Latitude(36.0), Longitude(3.4), Latitude(43.8)))
      )
  case Iran
      extends PresetRegion(
        PresetRegion.Wire("iran"),
        PresetRegion.Label("Iran"),
        Some(PresetRegion.Box(Longitude(44.0), Latitude(25.0), Longitude(63.4), Latitude(39.8)))
      )
  case Italy
      extends PresetRegion(
        PresetRegion.Wire("italy"),
        PresetRegion.Label("Italy"),
        Some(PresetRegion.Box(Longitude(6.6), Latitude(36.6), Longitude(18.6), Latitude(47.1)))
      )
  case LevantMesopotamia
      extends PresetRegion(
        PresetRegion.Wire("levant-mesopotamia"),
        PresetRegion.Label("Levant and Mesopotamia"),
        Some(PresetRegion.Box(Longitude(34.0), Latitude(29.0), Longitude(48.6), Latitude(37.5)))
      )
  case Scandinavia
      extends PresetRegion(
        PresetRegion.Wire("scandinavia"),
        PresetRegion.Label("Scandinavia"),
        Some(PresetRegion.Box(Longitude(4.5), Latitude(54.5), Longitude(31.1), Latitude(71.2)))
      )
  case SouthAsia
      extends PresetRegion(
        PresetRegion.Wire("south-asia"),
        PresetRegion.Label("South Asia"),
        Some(PresetRegion.Box(Longitude(60.8), Latitude(5.9), Longitude(97.4), Latitude(37.1)))
      )
  case SoutheastEurope
      extends PresetRegion(
        PresetRegion.Wire("southeast-europe"),
        PresetRegion.Label("Southeast Europe"),
        Some(PresetRegion.Box(Longitude(18.8), Latitude(41.2), Longitude(29.8), Latitude(48.3)))
      )
  case Broad extends PresetRegion(PresetRegion.Wire("broad"), PresetRegion.Label("Continent-wide definitions"), None)

object PresetRegion:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]:
    private[periods] def lifted(raw: String): Wire = carry(raw)

  type Label = Label.T
  object Label extends Newtype[String, Pure]

  final case class Box(minLon: Longitude, minLat: Latitude, maxLon: Longitude, maxLat: Latitude)

  def fromWire(stored: Wire): Option[PresetRegion] = values.find(_.wire == stored)

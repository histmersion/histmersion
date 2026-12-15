package com.histmersion
package api.catalogue.periods

import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

enum PresetRegion derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
  @named("aegean") case Aegean
  @named("anatolia") case Anatolia
  @named("britain-ireland") case BritainIreland
  @named("central-asia") case CentralAsia
  @named("central-europe") case CentralEurope
  @named("china") case China
  @named("cyprus") case Cyprus
  @named("eastern-europe") case EasternEurope
  @named("egypt") case Egypt
  @named("iberia") case Iberia
  @named("iran") case Iran
  @named("italy") case Italy
  @named("levant-mesopotamia") case LevantMesopotamia
  @named("scandinavia") case Scandinavia
  @named("south-asia") case SouthAsia
  @named("southeast-europe") case SoutheastEurope
  @named("broad") case Broad

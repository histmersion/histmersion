package com.histmersion
package util.basemap

object BathymetryCredit:
  def attribution(
      extract: Option[Basemap.Text],
      etopo1: Basemap.Text,
      onDemand: BasemapService.Demand.Enabled
  ): Basemap.Text =
    extract.filter(value => Basemap.Text.rawOf(value).trim.nonEmpty) match
      case Some(credit) if credit != etopo1 && onDemand == BasemapService.Demand.Enabled.Enabled =>
        Basemap.Text.lifted(s"${Basemap.Text.rawOf(credit)}; outside it, ${Basemap.Text.rawOf(etopo1)}")
      case Some(credit) => credit
      case None         => etopo1

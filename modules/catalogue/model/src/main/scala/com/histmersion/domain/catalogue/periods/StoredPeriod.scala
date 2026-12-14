package com.histmersion
package domain.catalogue.periods

import util.data.exchange.Carried

import hearth.kindlings.optics.syntax.*

final case class StoredPeriod(period: HistoricalPeriod, dataset: Dataset, mark: Option[Carried.Mark] = None):
  def folded(right: StoredPeriod, choice: StoredPeriod.Choice): StoredPeriod = choice match
    case StoredPeriod.Choice.Left  => this
    case StoredPeriod.Choice.Right =>
      right.modify(_.period.id).setTo(period.id).modify(_.mark).setTo(mark)

object StoredPeriod:
  enum Choice derives CanEqual:
    case Left, Right

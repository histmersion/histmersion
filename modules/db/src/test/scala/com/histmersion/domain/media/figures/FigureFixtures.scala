package com.histmersion
package domain.media.figures

import com.histmersion.api.media.FigureLicenceFill

import com.augustnagro.magnum.*
import javax.sql.DataSource

object FigureFixtures:
  def fillLicences(ds: DataSource, apply: FigureLicenceFill.Applied): FigureLicenceFill =
    transact(ds)(FigureRepo.fillLicences(apply))

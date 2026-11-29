package com.histmersion
package domain.media.figures

import com.histmersion.api.media.FigureLicenceFill
import com.histmersion.util.data.maintenance.WriteGate
import com.histmersion.api.Api

final class FiguresControllers(figures: FigureService, maintenance: WriteGate):
  def fillLicences(apply: FigureService.Apply): Either[Api.Error, FigureLicenceFill] =
    if apply.applies then
      maintenance.guard(WriteGate.OperationName("media_fill_licences"))(
        Right(figures.fillLicences(apply = FigureService.Apply.Apply))
      )
    else Right(figures.countLicences())

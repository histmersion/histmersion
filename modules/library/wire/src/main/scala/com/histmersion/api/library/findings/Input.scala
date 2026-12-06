package com.histmersion.api.library.findings

import com.histmersion.api.kernel.WireConfig.Strict.given
import com.histmersion.api.kernel.time.Year
import com.histmersion.api.library.findings.Finding.*
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Input(
    claim: Claim,
    region: Option[Region],
    lon: Option[Degrees],
    lat: Option[Degrees],
    periodStart: Option[Year],
    periodEnd: Option[Year],
    periodName: Option[PeriodName],
    tags: Option[Vector[Tag]],
    confidence: Option[Confidence],
    significance: Option[Significance]
) derives KindlingsJsonValueCodec,
      KindlingsSchema
